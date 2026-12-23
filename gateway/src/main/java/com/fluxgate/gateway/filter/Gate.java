package com.fluxgate.gateway.filter;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.common.internal.OrgRoute;

import org.springframework.web.server.ServerWebExchange;

/**
 * Filter order and what the filters pass along. All but TARGET run before Spring Cloud Gateway's
 * response writer (order -1), so a filter here can capture the response.
 */
public final class Gate {

    public static final int REQUEST_GUARD = -100;
    public static final int AUTHENTICATION = -90;
    public static final int ROUTING = -80;
    public static final int RATE_LIMIT = -70;
    public static final int IDEMPOTENCY = -60;
    public static final int CIRCUIT_BREAKER = -50;
    /** After RouteToRequestUrlFilter (10000), whose URL it replaces. */
    public static final int TARGET = 10001;

    private static final String CALLER = "fluxgate.caller";
    private static final String ROUTE = "fluxgate.route";
    private static final String CLIENT_IP = "fluxgate.client-ip";

    private Gate() {
    }

    static void clientIp(ServerWebExchange exchange, String ip) {
        exchange.getAttributes().put(CLIENT_IP, ip);
    }

    public static String clientIp(ServerWebExchange exchange) {
        return exchange.getRequiredAttribute(CLIENT_IP);
    }

    public static void caller(ServerWebExchange exchange, ApiKeyIdentity caller) {
        exchange.getAttributes().put(CALLER, caller);
    }

    public static ApiKeyIdentity caller(ServerWebExchange exchange) {
        return exchange.getRequiredAttribute(CALLER);
    }

    public static void route(ServerWebExchange exchange, OrgRoute route) {
        exchange.getAttributes().put(ROUTE, route);
    }

    public static OrgRoute route(ServerWebExchange exchange) {
        return exchange.getRequiredAttribute(ROUTE);
    }

    /** Null if the request was rejected before a route was found. */
    public static OrgRoute matchedRoute(ServerWebExchange exchange) {
        return exchange.getAttribute(ROUTE);
    }
}
