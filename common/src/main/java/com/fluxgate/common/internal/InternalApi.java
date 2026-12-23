package com.fluxgate.common.internal;

/** The HTTP contract between gateway and user-service. */
public final class InternalApi {

    /** Carries the service credential on every internal call. */
    public static final String TOKEN_HEADER = "X-Fluxgate-Internal-Token";

    public static final String RESOLVE_API_KEY_PATH = "/internal/api-keys/resolve";

    public static final String ORG_ROUTES_PATH = "/internal/orgs/{orgId}/routes";

    private InternalApi() {
    }
}
