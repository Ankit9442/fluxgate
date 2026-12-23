package com.fluxgate.gateway.routing;

import java.util.Comparator;

import com.fluxgate.common.internal.OrgRoute;
import com.fluxgate.gateway.cache.RouteCache;
import com.fluxgate.gateway.filter.Gate;
import com.fluxgate.gateway.web.GateException;
import reactor.core.publisher.Mono;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** Picks the caller organization's route with the longest whole-segment prefix. */
@Component
class RouteMatchFilter implements GlobalFilter, Ordered {

    private final RouteCache routes;

    RouteMatchFilter(RouteCache routes) {
        this.routes = routes;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getRawPath();
        String method = exchange.getRequest().getMethod().name();
        return routes.routes(Gate.caller(exchange).orgId()).flatMap(all -> {
            var match = all.stream()
                    .filter(route -> path.equals(route.path()) || path.startsWith(route.path() + "/"))
                    .max(Comparator.comparingInt((OrgRoute route) -> route.path().length()));
            if (match.isEmpty()) {
                return Mono.error(new GateException(HttpStatus.NOT_FOUND, "No route matches this path"));
            }
            // Set before the method check, so that a 405 counts as a request to this route
            Gate.route(exchange, match.get());
            if (!match.get().methods().contains(method)) {
                return Mono.error(new GateException(HttpStatus.METHOD_NOT_ALLOWED,
                        "This route does not allow " + method));
            }
            return chain.filter(exchange);
        });
    }

    @Override
    public int getOrder() {
        return Gate.ROUTING;
    }
}
