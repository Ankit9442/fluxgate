package com.fluxgate.common.internal;

/** The HTTP contract of user-service's internal endpoints. */
public final class InternalApi {

    /** Carries the service credential on every internal call. */
    public static final String TOKEN_HEADER = "X-Fluxgate-Internal-Token";

    public static final String RESOLVE_API_KEY_PATH = "/internal/api-keys/resolve";

    public static final String ORG_ROUTES_PATH = "/internal/orgs/{orgId}/routes";

    /**
     * For analytics-service. It has its own credential, which opens nothing else, and the
     * gateway's credential does not open it.
     */
    public static final String USER_STATUS_PATH = "/internal/orgs/{orgId}/users/{userId}";

    private InternalApi() {
    }
}
