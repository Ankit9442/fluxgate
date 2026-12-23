package com.fluxgate.gateway.filter;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.fluxgate.gateway.web.GateException;
import reactor.core.publisher.Mono;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** Rejects paths a target could read differently, and removes headers only a proxy may set. */
@Component
class RequestGuardFilter implements GlobalFilter, Ordered {

    /** Encoded dots, slashes, backslashes and NUL; path parameters; empty and dot segments. */
    private static final Pattern AMBIGUOUS_PATH = Pattern.compile(
            "%2[eEfF]|%5[cC]|%00|;|\\\\|//|/\\.{1,2}(/|$)");

    private static final List<String> STRIPPED_PREFIXES = List.of("x-fluxgate-", "x-internal-", "x-forwarded-");

    private final ClientAddress clientAddress;

    RequestGuardFilter(ClientAddress clientAddress) {
        this.clientAddress = clientAddress;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        if (request.getHeaders().containsHeader(HttpHeaders.UPGRADE)) {
            return Mono.error(new GateException(HttpStatus.BAD_REQUEST, "Protocol upgrades are not supported"));
        }
        if (AMBIGUOUS_PATH.matcher(request.getURI().getRawPath()).find()) {
            return Mono.error(new GateException(HttpStatus.BAD_REQUEST, "The request path is not allowed"));
        }
        // Read before X-Forwarded-For is removed below
        var remote = request.getRemoteAddress();
        Gate.clientIp(exchange, remote == null ? "unknown"
                : clientAddress.of(remote.getAddress(), request.getHeaders().getOrEmpty("X-Forwarded-For")));
        var cleaned = request.mutate().headers(headers -> List.copyOf(headers.headerNames()).forEach(name -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("forwarded") || lower.equals("x-real-ip")
                    || STRIPPED_PREFIXES.stream().anyMatch(lower::startsWith)) {
                headers.remove(name);
            }
        })).build();
        return chain.filter(exchange.mutate().request(cleaned).build());
    }

    @Override
    public int getOrder() {
        return Gate.REQUEST_GUARD;
    }
}
