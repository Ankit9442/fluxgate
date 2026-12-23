package com.fluxgate.gateway.idempotency;

import java.util.List;

import com.fluxgate.gateway.cache.RedisAccess;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.filter.Gate;
import com.fluxgate.gateway.filter.Hashes;
import com.fluxgate.gateway.web.Failures;
import com.fluxgate.gateway.web.GateException;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/**
 * Idempotency-Key, scoped per organization. Once claimed, a request runs to the end even if the
 * client disconnects. The claim is released when the target cannot have acted or asks for a retry,
 * and left to expire when the outcome is unknown.
 */
@Component
class IdempotencyFilter implements GlobalFilter, Ordered {

    static final String HEADER = "Idempotency-Key";
    static final String REPLAYED = "Idempotency-Replayed";

    private static final String STORE_METRIC = "fluxgate.idempotency.store.failures";

    private final IdempotencyStore store;
    private final RedisAccess redis;
    private final GatewayProperties properties;
    private final JsonMapper json;

    IdempotencyFilter(IdempotencyStore store, RedisAccess redis, GatewayProperties properties, JsonMapper json) {
        this.store = store;
        this.redis = redis;
        this.properties = properties;
        this.json = json;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        List<String> keys = exchange.getRequest().getHeaders().getOrEmpty(HEADER);
        if (keys.isEmpty()) {
            return chain.filter(exchange);
        }
        if (keys.size() != 1 || keys.getFirst().isBlank() || keys.getFirst().length() > 255) {
            return Mono.error(new GateException(HttpStatus.BAD_REQUEST,
                    HEADER + " must be one value of 1 to 255 characters"));
        }
        String key = IdempotencyStore.key(Gate.caller(exchange).orgId(), keys.getFirst());
        Mono<Void> work = body(exchange)
                .flatMap(body -> {
                    String fingerprint = fingerprint(exchange, body);
                    return store.claim(key, fingerprint)
                            .onErrorMap(ex -> {
                                redis.unavailable("fluxgate.idempotency.unavailable", ex);
                                return new GateException(HttpStatus.SERVICE_UNAVAILABLE,
                                        "Idempotent requests cannot be accepted right now");
                            })
                            .flatMap(outcome -> outcome.claim() != null
                                    ? execute(exchange, chain, outcome.claim(), body)
                                    : answer(exchange, outcome, fingerprint));
                })
                .cache();
        // This subscription is not cancelled when the client goes away
        work.subscribe(null, error -> { });
        return work;
    }

    private Mono<Void> execute(ServerWebExchange exchange, GatewayFilterChain chain, IdempotencyStore.Claim claim,
            byte[] body) {
        var request = new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                return body.length == 0 ? Flux.empty()
                        : Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(body)));
            }
        };
        var response = new RecordingResponse(exchange.getResponse(), store, claim, properties, json,
                () -> redis.unavailable(STORE_METRIC, new IllegalStateException("could not record a response")));
        return Mono.defer(() -> {
            Disposable heartbeat = Flux.interval(properties.idempotencyLease().dividedBy(3))
                    .onBackpressureDrop()
                    .concatMap(tick -> store.renew(claim).onErrorResume(ex -> Mono.empty()))
                    .subscribe();
            return chain.filter(exchange.mutate().request(request).response(response).build())
                    .onErrorResume(error -> Failures.neverSent(error)
                            ? store.release(claim).onErrorResume(ex -> Mono.empty()).then(Mono.error(error))
                            : Mono.error(error))
                    .doFinally(signal -> heartbeat.dispose());
        });
    }

    private Mono<Void> answer(ServerWebExchange exchange, IdempotencyStore.Outcome earlier, String fingerprint) {
        if (!earlier.fingerprint().equals(fingerprint)) {
            return Mono.error(new GateException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "This " + HEADER + " was used for a different request"));
        }
        if (earlier.response().isEmpty()) {
            return Mono.error(new GateException(HttpStatus.CONFLICT,
                    "A request with this " + HEADER + " is still in progress")
                    .retryAfter(java.time.Duration.ofSeconds(1)));
        }
        if (earlier.response().equals(IdempotencyStore.NOT_REPLAYABLE)) {
            return Mono.error(new GateException(HttpStatus.CONFLICT,
                    "This request completed, but its response was too large to replay"));
        }
        var stored = json.readValue(earlier.response(), StoredResponse.class);
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatusCode.valueOf(stored.status()));
        stored.headers().forEach((name, values) -> response.getHeaders().put(name, values));
        response.getHeaders().set(REPLAYED, "true");
        response.getHeaders().setContentLength(stored.body().length);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(stored.body())));
    }

    private Mono<byte[]> body(ServerWebExchange exchange) {
        int limit = Math.toIntExact(properties.maxRequestBody().toBytes());
        var tooLarge = new GateException(HttpStatus.CONTENT_TOO_LARGE,
                "Requests with an " + HEADER + " are limited to " + limit + " bytes");
        if (exchange.getRequest().getHeaders().getContentLength() > limit) {
            return Mono.error(tooLarge);
        }
        return DataBufferUtils.join(exchange.getRequest().getBody(), limit)
                .map(buffer -> {
                    var bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    DataBufferUtils.release(buffer);
                    return bytes;
                })
                .defaultIfEmpty(new byte[0])
                .onErrorMap(DataBufferLimitException.class, ex -> tooLarge);
    }

    private static String fingerprint(ServerWebExchange exchange, byte[] body) {
        var request = exchange.getRequest();
        var headers = request.getHeaders();
        return Hashes.sha256(String.join("\n",
                request.getMethod().name(),
                Gate.route(exchange).id().toString(),
                request.getURI().getRawPath(),
                String.valueOf(request.getURI().getRawQuery()),
                String.valueOf(headers.getFirst(HttpHeaders.CONTENT_TYPE)),
                Hashes.sha256(String.join("\n", headers.getOrEmpty(HttpHeaders.AUTHORIZATION))),
                Hashes.sha256(String.join("\n", headers.getOrEmpty(HttpHeaders.COOKIE))),
                Hashes.sha256(body)));
    }

    @Override
    public int getOrder() {
        return Gate.IDEMPOTENCY;
    }
}
