package com.fluxgate.gateway.idempotency;

import java.util.List;
import java.util.UUID;

import com.fluxgate.gateway.cache.RedisAccess;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.filter.Hashes;
import reactor.core.publisher.Mono;

import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * A record is a hash with the request fingerprint and either an owner (in progress, expiring with
 * the lease) or a response (completed). Only the owner can change an in-progress record.
 */
@Component
public class IdempotencyStore {

    /** Stands in for a response too large to keep. */
    public static final String NOT_REPLAYABLE = "not-replayable";

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CLAIM = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then
              redis.call('HSET', KEYS[1], 'fingerprint', ARGV[1], 'owner', ARGV[2])
              redis.call('PEXPIRE', KEYS[1], ARGV[3])
              return {}
            end
            local record = redis.call('HMGET', KEYS[1], 'fingerprint', 'response')
            return {record[1], record[2] or ''}
            """, List.class);

    private static final RedisScript<Long> RENEW = owned("redis.call('PEXPIRE', KEYS[1], ARGV[2])");

    private static final RedisScript<Long> RELEASE = owned("redis.call('DEL', KEYS[1])");

    private static final RedisScript<Long> COMPLETE = owned("""
            redis.call('HSET', KEYS[1], 'response', ARGV[2])
            redis.call('HDEL', KEYS[1], 'owner')
            redis.call('PEXPIRE', KEYS[1], ARGV[3])""");

    private final RedisAccess redis;
    private final GatewayProperties properties;

    IdempotencyStore(RedisAccess redis, GatewayProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /** A claim held by one request. */
    public record Claim(String key, String owner) {
    }

    /** Either this request now holds the claim, or an earlier one left a record. */
    public record Outcome(Claim claim, String fingerprint, String response) {
    }

    public static String key(UUID orgId, String idempotencyKey) {
        return "gw:idem:" + orgId + ":" + Hashes.sha256(idempotencyKey);
    }

    public Mono<Outcome> claim(String key, String fingerprint) {
        var claim = new Claim(key, UUID.randomUUID().toString());
        return redis.script(CLAIM, List.of(key), fingerprint, claim.owner(), lease())
                .map(record -> record.isEmpty()
                        ? new Outcome(claim, fingerprint, null)
                        : new Outcome(null, (String) record.get(0), (String) record.get(1)));
    }

    public Mono<Long> renew(Claim claim) {
        return redis.script(RENEW, List.of(claim.key()), claim.owner(), lease());
    }

    public Mono<Long> release(Claim claim) {
        return redis.script(RELEASE, List.of(claim.key()), claim.owner());
    }

    public Mono<Long> complete(Claim claim, String response) {
        return redis.script(COMPLETE, List.of(claim.key()), claim.owner(), response,
                properties.idempotencyTtl().toMillis());
    }

    private long lease() {
        return properties.idempotencyLease().toMillis();
    }

    private static RedisScript<Long> owned(String action) {
        return new DefaultRedisScript<>("""
                if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return 0 end
                %s
                return 1
                """.formatted(action), Long.class);
    }
}
