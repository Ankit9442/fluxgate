package com.fluxgate.analyticsservice.security;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

/** Identity taken from the verified access token. Never build this from request data. */
public record Caller(UUID userId, UUID orgId) {

    public static Caller of(Jwt jwt) {
        return new Caller(UUID.fromString(jwt.getSubject()), UUID.fromString(jwt.getClaimAsString("org")));
    }
}
