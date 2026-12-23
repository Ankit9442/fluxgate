package com.fluxgate.common.internal;

import java.util.UUID;

/** What a valid API key resolves to. */
public record ApiKeyIdentity(UUID keyId, UUID orgId) {
}
