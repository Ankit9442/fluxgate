package com.fluxgate.gateway.idempotency;

import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import com.fluxgate.gateway.config.GatewayProperties;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;

/**
 * Records the target's answer before passing it on, so the record does not depend on the client
 * still being there. Answers over the size limit are streamed and marked as not replayable.
 */
class RecordingResponse extends ServerHttpResponseDecorator {

    /** These say "try again", or depend on credentials that may change. So does any 5xx. */
    private static final Set<Integer> RETRYABLE = Set.of(401, 403, 408, 409, 425, 429);

    private static final Set<String> NOT_STORED = Set.of("set-cookie", "date", "content-length", "connection",
            "keep-alive", "proxy-authenticate", "proxy-authorization", "te", "trailer", "transfer-encoding",
            "upgrade");

    private final IdempotencyStore store;
    private final IdempotencyStore.Claim claim;
    private final GatewayProperties properties;
    private final JsonMapper json;
    private final Runnable storeFailed;

    RecordingResponse(ServerHttpResponse delegate, IdempotencyStore store, IdempotencyStore.Claim claim,
            GatewayProperties properties, JsonMapper json, Runnable storeFailed) {
        super(delegate);
        this.store = store;
        this.claim = claim;
        this.properties = properties;
        this.json = json;
        this.storeFailed = storeFailed;
    }

    @Override
    public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
        return writeWith(Flux.from(body).concatMap(part -> part));
    }

    @Override
    public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
        var status = getStatusCode();
        int code = status == null ? 200 : status.value();
        if (code >= 500 || RETRYABLE.contains(code)) {
            return record(store.release(claim)).then(super.writeWith(body));
        }
        long limit = properties.maxStoredResponse().toBytes();
        var size = new AtomicLong();
        // One list holding the whole body, or the first part that exceeds the limit followed by the rest
        return Flux.from(body)
                .map(RecordingResponse::bytes)
                .timeout(properties.idempotencyBodyTimeout())
                .bufferUntil(chunk -> size.addAndGet(chunk.length) > limit)
                .switchOnFirst((first, parts) -> {
                    if (first.isOnError()) {
                        return parts.then();
                    }
                    if (size.get() > limit) {
                        return record(store.complete(claim, IdempotencyStore.NOT_REPLAYABLE))
                                .then(super.writeWith(parts.concatMapIterable(part -> part)
                                        .map(chunk -> bufferFactory().wrap(chunk))));
                    }
                    return parts.concatMapIterable(part -> part)
                            .reduce(new ByteArrayOutputStream(), (all, chunk) -> {
                                all.writeBytes(chunk);
                                return all;
                            })
                            .flatMap(all -> {
                                byte[] complete = all.toByteArray();
                                return record(store.complete(claim, encode(code, complete)))
                                        .then(super.writeWith(Mono.just(bufferFactory().wrap(complete))));
                            });
                })
                .then();
    }

    private String encode(int status, byte[] body) {
        var headers = new LinkedHashMap<String, List<String>>();
        getHeaders().forEach((name, values) -> {
            if (!NOT_STORED.contains(name.toLowerCase(Locale.ROOT))) {
                headers.put(name, List.copyOf(values));
            }
        });
        return json.writeValueAsString(new StoredResponse(status, headers, body));
    }

    /** A failed write to Redis must not fail a request the target has already handled. */
    private Mono<Void> record(Mono<Long> write) {
        return write.then().onErrorResume(ex -> {
            storeFailed.run();
            return Mono.empty();
        });
    }

    private static byte[] bytes(DataBuffer buffer) {
        var bytes = new byte[buffer.readableByteCount()];
        buffer.read(bytes);
        DataBufferUtils.release(buffer);
        return bytes;
    }
}
