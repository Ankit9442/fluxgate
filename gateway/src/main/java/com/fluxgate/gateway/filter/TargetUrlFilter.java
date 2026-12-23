package com.fluxgate.gateway.filter;

import java.net.URI;

import com.fluxgate.common.internal.OrgRoute;
import reactor.core.publisher.Mono;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** Sends the request to the route's target: the rest of the path and the query are appended. */
@Component
class TargetUrlFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var uri = exchange.getRequest().getURI();
        exchange.getAttributes().put(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR,
                target(Gate.route(exchange), uri.getRawPath(), uri.getRawQuery()));
        return chain.filter(exchange);
    }

    static URI target(OrgRoute route, String rawPath, String rawQuery) {
        URI base = URI.create(route.targetUrl());
        String rest = rawPath.substring(route.path().length());
        String path = base.getRawPath();
        if (!rest.isEmpty() && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        var url = new StringBuilder(base.getScheme()).append("://").append(base.getRawAuthority())
                .append(path).append(rest);
        String separator = "?";
        for (String query : new String[] { base.getRawQuery(), rawQuery }) {
            if (query != null) {
                url.append(separator).append(query);
                separator = "&";
            }
        }
        return URI.create(url.toString());
    }

    @Override
    public int getOrder() {
        return Gate.TARGET;
    }
}
