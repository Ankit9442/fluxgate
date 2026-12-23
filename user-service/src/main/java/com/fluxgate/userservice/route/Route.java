package com.fluxgate.userservice.route;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "routes")
public class Route {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID orgId;
    private String path;
    private String targetUrl;
    @Convert(converter = RouteMethodsConverter.class)
    private Set<RouteMethod> methods;
    private int rateLimitPerMinute;
    private boolean enabled;
    @Version
    private Long version;
    private Instant createdAt;
    private Instant updatedAt;

    protected Route() {
    }

    Route(UUID orgId) {
        this.orgId = orgId;
        this.createdAt = Instant.now();
    }

    void change(String path, String targetUrl, Set<RouteMethod> methods, int rateLimitPerMinute, boolean enabled) {
        this.path = path;
        this.targetUrl = targetUrl;
        this.methods = EnumSet.copyOf(methods);
        this.rateLimitPerMinute = rateLimitPerMinute;
        this.enabled = enabled;
        this.updatedAt = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getPath() {
        return path;
    }

    String getTargetUrl() {
        return targetUrl;
    }

    Set<RouteMethod> getMethods() {
        return EnumSet.copyOf(methods);
    }

    int getRateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    boolean isEnabled() {
        return enabled;
    }

    Long getVersion() {
        return version;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
