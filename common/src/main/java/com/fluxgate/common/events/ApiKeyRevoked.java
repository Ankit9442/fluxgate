package com.fluxgate.common.events;

import java.util.UUID;

/** The hash is what the gateway caches the key under. */
public record ApiKeyRevoked(UUID orgId, UUID keyId, String keyHash) {
}
