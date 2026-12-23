package com.fluxgate.gateway;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.common.internal.ApiKeyLookup;
import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.common.internal.OrgRoute;
import com.fluxgate.common.internal.OrgRoutes;
import io.netty.handler.codec.http.HttpHeaders;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import tools.jackson.databind.json.JsonMapper;

/** A stand-in user-service and a stand-in target API, both on loopback. */
final class Stubs {

    static final String TOKEN = "test-internal-token-0123456789abcdef";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Received(String uri, HttpHeaders headers, String body) {
    }

    static final Map<String, ApiKeyIdentity> keys = new ConcurrentHashMap<>();
    static final Map<String, List<OrgRoute>> routes = new ConcurrentHashMap<>();
    static final List<Received> received = new CopyOnWriteArrayList<>();
    static final AtomicInteger lookups = new AtomicInteger();
    static volatile boolean userServiceDown;
    static volatile Duration userServiceDelay = Duration.ZERO;

    static final DisposableServer userService = HttpServer.create().host("127.0.0.1").port(0)
            .route(r -> r
                    .post(InternalApi.RESOLVE_API_KEY_PATH, (request, response) -> request.receive()
                            .aggregate().asString()
                            .flatMap(body -> {
                                lookups.incrementAndGet();
                                var identity = keys.get(JSON.readValue(body, ApiKeyLookup.class).keyHash());
                                int status = unavailable(request.requestHeaders()) ? 503
                                        : identity == null ? 404 : 200;
                                return Mono.delay(userServiceDelay).then(response.status(status)
                                        .header("Content-Type", "application/json")
                                        .sendString(Mono.just(status == 200 ? JSON.writeValueAsString(identity) : "{}"))
                                        .then());
                            }))
                    .get("/internal/orgs/{orgId}/routes", (request, response) -> {
                        var found = new OrgRoutes(routes.getOrDefault(request.param("orgId"), List.of()));
                        return Mono.delay(userServiceDelay).then(response
                                .status(unavailable(request.requestHeaders()) ? 503 : 200)
                                .header("Content-Type", "application/json")
                                .sendString(Mono.just(JSON.writeValueAsString(found)))
                                .then());
                    }))
            .bindNow();

    /** The path tells the target how to answer: .../status/503, .../slow/2500, .../big. */
    static final DisposableServer target = HttpServer.create().host("127.0.0.1").port(0)
            .handle((request, response) -> request.receive().aggregate().asString().defaultIfEmpty("")
                    .flatMap(body -> {
                        received.add(new Received(request.uri(), request.requestHeaders(), body));
                        String[] parts = request.fullPath().split("/");
                        String last = parts[parts.length - 1];
                        String before = parts.length > 1 ? parts[parts.length - 2] : "";
                        int status = before.equals("status") ? Integer.parseInt(last) : 200;
                        var delay = before.equals("slow") ? Duration.ofMillis(Long.parseLong(last)) : Duration.ZERO;
                        String answer = last.equals("big") ? "x".repeat(50_000) : "call-" + received.size();
                        return Mono.delay(delay).then(response.status(status)
                                .header("Set-Cookie", "session=1")
                                .header("Location", "http://127.0.0.1:1/elsewhere")
                                .header("X-Target", "yes")
                                .sendString(Mono.just(answer))
                                .then());
                    }))
            .bindNow();

    private static boolean unavailable(HttpHeaders headers) {
        return userServiceDown || !TOKEN.equals(headers.get(InternalApi.TOKEN_HEADER));
    }

    static void reset() {
        received.clear();
        lookups.set(0);
        userServiceDown = false;
        userServiceDelay = Duration.ZERO;
    }
}
