package com.fluxgate.userservice.apikey;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class ApiKeyDtos {

    private ApiKeyDtos() {
    }

    public record CreateApiKey(@NotBlank @Size(max = 100) String name) {
    }

    public record ApiKeySummary(UUID id, String name, String prefix, Instant createdAt, Instant revokedAt) {

        static ApiKeySummary from(ApiKey key) {
            return new ApiKeySummary(key.getId(), key.getName(), key.getKeyPrefix(), key.getCreatedAt(),
                    key.getRevokedAt());
        }
    }

    /** The only response that ever contains the full key. */
    public record CreatedApiKey(UUID id, String name, String prefix, String key, Instant createdAt) {

        @Override
        public String toString() {
            return "CreatedApiKey[prefix=" + prefix + "]";
        }
    }

    /** What a valid presented key resolves to. */
    public record ApiKeyIdentity(UUID keyId, UUID orgId) {
    }
}
