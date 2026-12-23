package com.fluxgate.common.events;

public final class Topics {

    /** Values are {@link RoutesChanged}. */
    public static final String ROUTES_CHANGED = "fluxgate.routes-changed";

    /** Values are {@link ApiKeyRevoked}. */
    public static final String API_KEY_REVOKED = "fluxgate.api-key-revoked";

    /** Values are {@link UsageEvent}, keyed by organization. */
    public static final String USAGE = "fluxgate.usage";

    /** Usage records analytics-service could not process, with their original bytes. */
    public static final String USAGE_DEAD_LETTER = "fluxgate.usage.DLT";

    private Topics() {
    }
}
