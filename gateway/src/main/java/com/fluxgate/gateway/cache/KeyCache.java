package com.fluxgate.gateway.cache;

import java.util.Optional;
import java.util.UUID;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.userservice.UserServiceClient;
import reactor.core.publisher.Mono;

import org.springframework.stereotype.Component;

@Component
public class KeyCache {

    private static final String UNKNOWN = "unknown";
    private static final String REVOKED = "revoked";
    private static final String METRIC = "fluxgate.cache.unavailable";

    private final RedisAccess redis;
    private final UserServiceClient userService;
    private final GatewayProperties properties;

    KeyCache(RedisAccess redis, UserServiceClient userService, GatewayProperties properties) {
        this.redis = redis;
        this.userService = userService;
        this.properties = properties;
    }

    /** Empty on a miss; an inner empty Optional means the key is known to be invalid. */
    public Mono<Optional<ApiKeyIdentity>> cached(String keyHash) {
        return redis.get(key(keyHash))
                .map(KeyCache::decode)
                .onErrorResume(ex -> {
                    redis.unavailable(METRIC, ex);
                    return Mono.empty();
                });
    }

    public Mono<Optional<ApiKeyIdentity>> load(String keyHash) {
        return userService.resolveKey(keyHash).flatMap(identity -> {
            var value = identity.map(id -> id.orgId() + ":" + id.keyId()).orElse(UNKNOWN);
            var ttl = identity.isPresent() ? properties.cacheTtl() : properties.unknownKeyTtl();
            // Only if absent: an answer fetched before a revocation must not replace the marker
            return redis.setIfAbsent(key(keyHash), value, ttl)
                    .onErrorResume(ex -> {
                        redis.unavailable(METRIC, ex);
                        return Mono.just(false);
                    })
                    .thenReturn(identity);
        });
    }

    public Mono<Void> revoke(String keyHash) {
        return redis.set(key(keyHash), REVOKED, properties.cacheTtl()).then();
    }

    private static String key(String keyHash) {
        return "gw:key:" + keyHash;
    }

    private static Optional<ApiKeyIdentity> decode(String value) {
        if (value.equals(UNKNOWN) || value.equals(REVOKED)) {
            return Optional.empty();
        }
        String[] parts = value.split(":");
        return Optional.of(new ApiKeyIdentity(UUID.fromString(parts[1]), UUID.fromString(parts[0])));
    }
}
