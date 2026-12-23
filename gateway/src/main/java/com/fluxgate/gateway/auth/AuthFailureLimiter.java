package com.fluxgate.gateway.auth;

import java.time.Duration;
import java.util.List;

import com.fluxgate.gateway.cache.RedisAccess;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.web.GateException;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Failed API key attempts per client IP. Skipped while Redis is down. */
@Component
class AuthFailureLimiter {

    private static final String METRIC = "fluxgate.authlimit.skipped";

    /** Returns 0 and counts the attempt, or returns the milliseconds to wait. */
    private static final RedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            if tonumber(redis.call('GET', KEYS[1]) or '0') >= tonumber(ARGV[1]) then
              return redis.call('PTTL', KEYS[1])
            end
            if redis.call('INCR', KEYS[1]) == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[2]) end
            return 0
            """, Long.class);

    private static final RedisScript<Long> REFUND = new DefaultRedisScript<>("""
            if tonumber(redis.call('GET', KEYS[1]) or '0') > 0 then redis.call('DECR', KEYS[1]) end
            return 0
            """, Long.class);

    private final RedisAccess redis;
    private final GatewayProperties properties;

    AuthFailureLimiter(RedisAccess redis, GatewayProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /** Counts an attempt before it is checked, so parallel guesses cannot pass the limit. */
    Mono<Void> reserve(String ip) {
        return redis.script(RESERVE, keys(ip), properties.authFailureLimit(),
                        properties.authFailureWindow().toMillis())
                .onErrorResume(ex -> {
                    redis.unavailable(METRIC, ex);
                    return Mono.just(0L);
                })
                .flatMap(wait -> wait > 0
                        ? Mono.error(new GateException(HttpStatus.TOO_MANY_REQUESTS,
                                "Too many failed API key attempts").retryAfter(Duration.ofMillis(wait)))
                        : Mono.empty());
    }

    /** Takes the count back after a valid key. */
    Mono<Void> refund(String ip) {
        return redis.script(REFUND, keys(ip))
                .onErrorResume(ex -> {
                    redis.unavailable(METRIC, ex);
                    return Mono.empty();
                })
                .then();
    }

    private static List<String> keys(String ip) {
        return List.of("gw:authfail:" + ip);
    }
}
