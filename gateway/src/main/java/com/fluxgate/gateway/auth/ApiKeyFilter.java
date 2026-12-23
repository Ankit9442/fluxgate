package com.fluxgate.gateway.auth;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.gateway.cache.KeyCache;
import com.fluxgate.gateway.filter.Gate;
import com.fluxgate.gateway.filter.Hashes;
import com.fluxgate.gateway.web.GateException;
import reactor.core.publisher.Mono;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** Authenticates X-API-Key and removes it, so the target never sees it. */
@Component
class ApiKeyFilter implements GlobalFilter, Ordered {

    static final String HEADER = "X-API-Key";

    private static final Pattern FORMAT = Pattern.compile("fg_[0-9a-f]{12}_[A-Za-z0-9_-]{43}");

    private final KeyCache keys;
    private final AuthFailureLimiter limiter;
    /** Concurrent requests with one uncached key share a single lookup, and count once. */
    private final Map<String, Mono<Optional<ApiKeyIdentity>>> inFlight = new ConcurrentHashMap<>();

    ApiKeyFilter(KeyCache keys, AuthFailureLimiter limiter) {
        this.keys = keys;
        this.limiter = limiter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var remote = exchange.getRequest().getRemoteAddress();
        String ip = remote == null ? "unknown" : remote.getAddress().getHostAddress();
        List<String> presented = exchange.getRequest().getHeaders().getOrEmpty(HEADER);
        if (presented.size() != 1 || !FORMAT.matcher(presented.getFirst()).matches()) {
            return limiter.reserve(ip).then(Mono.error(unauthorized()));
        }
        String hash = Hashes.sha256(presented.getFirst());
        var forwarded = exchange.mutate()
                .request(exchange.getRequest().mutate().headers(headers -> headers.remove(HEADER)).build())
                .build();
        return keys.cached(hash)
                .flatMap(cached -> cached.isPresent()
                        ? Mono.just(cached)
                        : limiter.reserve(ip).thenReturn(cached))
                .switchIfEmpty(Mono.defer(() -> lookup(hash, ip)))
                .flatMap(identity -> {
                    if (identity.isEmpty()) {
                        return Mono.error(unauthorized());
                    }
                    Gate.caller(forwarded, identity.get());
                    return chain.filter(forwarded);
                });
    }

    private Mono<Optional<ApiKeyIdentity>> lookup(String hash, String ip) {
        String flight = hash + "|" + ip;
        return inFlight.computeIfAbsent(flight, ignored -> limiter.reserve(ip)
                .then(Mono.defer(() -> keys.load(hash)))
                .flatMap(identity -> identity.isPresent()
                        ? limiter.refund(ip).thenReturn(identity)
                        : Mono.just(identity))
                .doFinally(signal -> inFlight.remove(flight))
                .cache());
    }

    private static GateException unauthorized() {
        return new GateException(HttpStatus.UNAUTHORIZED, "A valid API key is required in " + HEADER);
    }

    @Override
    public int getOrder() {
        return Gate.AUTHENTICATION;
    }
}
