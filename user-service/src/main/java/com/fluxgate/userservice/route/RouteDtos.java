package com.fluxgate.userservice.route;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class RouteDtos {

    private RouteDtos() {
    }

    /** Enabled defaults to true. */
    public record CreateRoute(@NotBlank @Size(max = 200) String path,
            @NotBlank @Size(max = 2000) String targetUrl,
            @NotEmpty Set<@NotNull RouteMethod> methods,
            @NotNull @Min(1) @Max(100_000) Integer rateLimitPerMinute,
            Boolean enabled) {
    }

    public record UpdateRoute(@NotBlank @Size(max = 200) String path,
            @NotBlank @Size(max = 2000) String targetUrl,
            @NotEmpty Set<@NotNull RouteMethod> methods,
            @NotNull @Min(1) @Max(100_000) Integer rateLimitPerMinute,
            @NotNull Boolean enabled,
            @NotNull Long version) {
    }

    public record RouteView(UUID id, String path, String targetUrl, Set<RouteMethod> methods,
            int rateLimitPerMinute, boolean enabled, long version, Instant createdAt, Instant updatedAt) {

        static RouteView from(Route route) {
            return new RouteView(route.getId(), route.getPath(), route.getTargetUrl(), route.getMethods(),
                    route.getRateLimitPerMinute(), route.isEnabled(), route.getVersion(), route.getCreatedAt(),
                    route.getUpdatedAt());
        }
    }
}
