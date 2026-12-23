package com.fluxgate.gateway.ratelimit;

import java.time.Duration;
import java.util.List;

import com.fluxgate.gateway.cache.RedisAccess;
import com.fluxgate.gateway.filter.Gate;
import com.fluxgate.gateway.web.GateException;
import reactor.core.publisher.Mono;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/**
 * Token bucket per API key and route: it holds the per-minute limit and refills at limit/60 per
 * second. Requests are allowed while Redis is down.
 */
@Component
class RateLimitFilter implements GlobalFilter, Ordered {

    /** Returns 0 after taking a token, or the milliseconds until there is one. */
    private static final RedisScript<Long> TAKE = new DefaultRedisScript<>("""
            local limit = tonumber(ARGV[1])
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'at')
            local tokens = tonumber(bucket[1]) or limit
            local at = tonumber(bucket[2]) or now
            tokens = math.min(limit, tokens + math.max(0, now - at) * limit / 60000)
            local wait = 0
            if tokens >= 1 then
              tokens = tokens - 1
            else
              wait = math.ceil((1 - tokens) * 60000 / limit)
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'at', now)
            redis.call('PEXPIRE', KEYS[1], 60000)
            return wait
            """, Long.class);

    private final RedisAccess redis;

    RateLimitFilter(RedisAccess redis) {
        this.redis = redis;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var caller = Gate.caller(exchange);
        var route = Gate.route(exchange);
        String key = "gw:rl:" + caller.orgId() + ":" + caller.keyId() + ":" + route.id();
        return redis.script(TAKE, List.of(key), route.rateLimitPerMinute())
                .onErrorResume(ex -> {
                    redis.unavailable("fluxgate.ratelimit.skipped", ex);
                    return Mono.just(0L);
                })
                .flatMap(wait -> wait > 0
                        ? Mono.error(new GateException(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded")
                                .retryAfter(Duration.ofMillis(wait)))
                        : chain.filter(exchange));
    }

    @Override
    public int getOrder() {
        return Gate.RATE_LIMIT;
    }
}
