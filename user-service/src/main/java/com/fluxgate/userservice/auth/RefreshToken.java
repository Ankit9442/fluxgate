package com.fluxgate.userservice.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID userId;
    private UUID orgId;
    private UUID familyId;
    private String tokenHash;
    private Instant expiresAt;
    private Instant familyExpiresAt;
    private Instant usedAt;
    private Instant revokedAt;
    private Instant createdAt;

    protected RefreshToken() {
    }

    RefreshToken(UUID userId, UUID orgId, UUID familyId, String tokenHash, Instant expiresAt,
            Instant familyExpiresAt) {
        this.userId = userId;
        this.orgId = orgId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.familyExpiresAt = familyExpiresAt;
        this.createdAt = Instant.now();
    }

    UUID getUserId() {
        return userId;
    }

    UUID getOrgId() {
        return orgId;
    }

    UUID getFamilyId() {
        return familyId;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    Instant getFamilyExpiresAt() {
        return familyExpiresAt;
    }
}
