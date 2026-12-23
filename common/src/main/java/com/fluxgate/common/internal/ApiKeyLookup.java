package com.fluxgate.common.internal;

/** The key is identified by its SHA-256 hex hash, so the key itself never leaves the gateway. */
public record ApiKeyLookup(String keyHash) {
}
