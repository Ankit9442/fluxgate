package com.fluxgate.common.events;

public final class Topics {

    /** Values are {@link RoutesChanged}. */
    public static final String ROUTES_CHANGED = "fluxgate.routes-changed";

    /** Values are {@link ApiKeyRevoked}. */
    public static final String API_KEY_REVOKED = "fluxgate.api-key-revoked";

    private Topics() {
    }
}
