package com.fluxgate.gateway.cache;

import java.time.Duration;
import java.util.List;

import com.fluxgate.gateway.config.GatewayProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Redis with a deadline on every call, so callers can decide what an outage means to them. */
@Component
public class RedisAccess {

    private static final Logger log = LoggerFactory.getLogger(RedisAccess.class);

    private final ReactiveStringRedisTemplate redis;
    private final Duration timeout;
    private final MeterRegistry metrics;

    RedisAccess(ReactiveStringRedisTemplate redis, GatewayProperties properties, MeterRegistry metrics) {
        this.redis = redis;
        this.timeout = properties.redisTimeout();
        this.metrics = metrics;
    }

    /** Empty when the key does not exist. */
    public Mono<String> get(String key) {
        return redis.opsForValue().get(key).timeout(timeout);
    }

    public Mono<Boolean> set(String key, String value, Duration ttl) {
        return redis.opsForValue().set(key, value, ttl).timeout(timeout);
    }

    public Mono<Boolean> setIfAbsent(String key, String value, Duration ttl) {
        return redis.opsForValue().setIfAbsent(key, value, ttl).timeout(timeout);
    }

    /** Runs a script atomically and returns its first result. */
    public <T> Mono<T> script(RedisScript<T> script, List<String> keys, Object... args) {
        var arguments = Flux.fromArray(args).map(String::valueOf).collectList();
        return arguments.flatMap(list -> redis.execute(script, keys, list).next()).timeout(timeout);
    }

    /** Records that something was skipped or bypassed because Redis failed. */
    public void unavailable(String metric, Throwable error) {
        metrics.counter(metric).increment();
        log.warn("Redis unavailable ({}): {}", metric, error.toString());
    }
}
