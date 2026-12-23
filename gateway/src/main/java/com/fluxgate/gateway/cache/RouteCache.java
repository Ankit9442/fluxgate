package com.fluxgate.gateway.cache;

import java.util.List;
import java.util.UUID;

import com.fluxgate.common.internal.OrgRoute;
import com.fluxgate.common.internal.OrgRoutes;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.userservice.UserServiceClient;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Routes per organization. A generation number, raised by every change event, stops an answer that
 * was fetched before a change from being cached after it.
 */
@Component
public class RouteCache {

    private static final String METRIC = "fluxgate.cache.unavailable";

    private static final RedisScript<Long> FILL = new DefaultRedisScript<>("""
            if (redis.call('GET', KEYS[2]) or '0') ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);

    private static final RedisScript<Long> INVALIDATE = new DefaultRedisScript<>("""
            redis.call('INCR', KEYS[2])
            redis.call('PEXPIRE', KEYS[2], 3600000)
            redis.call('DEL', KEYS[1])
            return 1
            """, Long.class);

    private final RedisAccess redis;
    private final UserServiceClient userService;
    private final GatewayProperties properties;
    private final JsonMapper json;

    RouteCache(RedisAccess redis, UserServiceClient userService, GatewayProperties properties, JsonMapper json) {
        this.redis = redis;
        this.userService = userService;
        this.properties = properties;
        this.json = json;
    }

    public Mono<List<OrgRoute>> routes(UUID orgId) {
        return redis.get(key(orgId))
                .map(value -> json.readValue(value, OrgRoutes.class))
                .switchIfEmpty(Mono.defer(() -> load(orgId)))
                .onErrorResume(ex -> !(ex instanceof com.fluxgate.gateway.web.GateException), ex -> {
                    redis.unavailable(METRIC, ex);
                    return userService.routes(orgId);
                })
                .map(OrgRoutes::routes);
    }

    private Mono<OrgRoutes> load(UUID orgId) {
        // The generation is read before the fetch
        return redis.get(generationKey(orgId))
                .defaultIfEmpty("0")
                .flatMap(generation -> userService.routes(orgId)
                        .flatMap(fetched -> redis.script(FILL, keys(orgId), generation,
                                        json.writeValueAsString(fetched), properties.cacheTtl().toMillis())
                                .onErrorResume(ex -> {
                                    redis.unavailable(METRIC, ex);
                                    return Mono.empty();
                                })
                                .thenReturn(fetched)));
    }

    public Mono<Void> invalidate(UUID orgId) {
        return redis.script(INVALIDATE, keys(orgId)).then();
    }

    private static List<String> keys(UUID orgId) {
        return List.of(key(orgId), generationKey(orgId));
    }

    private static String key(UUID orgId) {
        return "gw:routes:" + orgId;
    }

    private static String generationKey(UUID orgId) {
        return "gw:routes-gen:" + orgId;
    }
}
