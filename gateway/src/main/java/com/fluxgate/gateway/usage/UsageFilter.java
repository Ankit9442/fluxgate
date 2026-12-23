package com.fluxgate.gateway.usage;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fluxgate.common.events.UsageEvent;
import com.fluxgate.gateway.filter.Gate;
import reactor.core.publisher.Mono;
import reactor.netty.channel.AbortedException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

/**
 * Publishes one usage event for each request that reached one of the caller's routes, once its
 * response is finished. It wraps the whole gateway, so it sees rejections and errors too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class UsageFilter implements WebFilter {

    /** Not a real status: the client went away before there was a response. */
    static final int CLIENT_CLOSED = 499;

    private final UsagePublisher publisher;
    private final WebExceptionHandler errors;

    UsageFilter(UsagePublisher publisher, WebExceptionHandler problemExceptionHandler) {
        this.publisher = publisher;
        this.errors = problemExceptionHandler;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        Instant occurredAt = Instant.now();
        long start = System.nanoTime();
        var recorded = new AtomicBoolean();
        return chain.filter(exchange)
                // Write the error response here, so that its status and duration are known
                .onErrorResume(error -> errors.handle(exchange, error))
                .doOnSuccess(done -> record(exchange, recorded, occurredAt, start, status(exchange)))
                .doOnError(error -> record(exchange, recorded, occurredAt, start,
                        error instanceof AbortedException ? CLIENT_CLOSED : 502))
                .doOnCancel(() -> record(exchange, recorded, occurredAt, start, CLIENT_CLOSED));
    }

    private void record(ServerWebExchange exchange, AtomicBoolean recorded, Instant occurredAt, long start,
            int status) {
        var route = Gate.matchedRoute(exchange);
        if (route == null || !recorded.compareAndSet(false, true)) {
            return;
        }
        var caller = Gate.caller(exchange);
        // The client chooses the method, so keep it short
        String method = exchange.getRequest().getMethod().name();
        publisher.publish(new UsageEvent(UUID.randomUUID(), caller.orgId(), caller.keyId(), route.id(),
                method.length() > 16 ? "OTHER" : method, status, (System.nanoTime() - start) / 1_000_000,
                occurredAt));
    }

    private static int status(ServerWebExchange exchange) {
        var status = exchange.getResponse().getStatusCode();
        return status == null ? 200 : status.value();
    }
}
