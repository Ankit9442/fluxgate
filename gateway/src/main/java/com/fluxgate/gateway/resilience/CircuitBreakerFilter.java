package com.fluxgate.gateway.resilience;

import java.util.concurrent.TimeUnit;

import com.fluxgate.gateway.filter.Gate;
import com.fluxgate.gateway.web.GateException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import reactor.core.publisher.Mono;
import reactor.netty.channel.AbortedException;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** One breaker per route: errors, timeouts and 5xx answers open it. */
@Component
class CircuitBreakerFilter implements GlobalFilter, Ordered {

    private static final CircuitBreakerConfig CONFIG = CircuitBreakerConfig.custom()
            .slidingWindowSize(20)
            .minimumNumberOfCalls(10)
            .failureRateThreshold(50)
            .waitDurationInOpenState(java.time.Duration.ofSeconds(30))
            .permittedNumberOfCallsInHalfOpenState(3)
            .build();

    private final CircuitBreakerRegistry breakers;

    CircuitBreakerFilter(CircuitBreakerRegistry breakers) {
        this.breakers = breakers;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return Mono.defer(() -> {
            CircuitBreaker breaker = breakers.circuitBreaker("route-" + Gate.route(exchange).id(), CONFIG);
            if (!breaker.tryAcquirePermission()) {
                return Mono.error(new GateException(HttpStatus.SERVICE_UNAVAILABLE,
                        "The target is failing; try again later",
                        CallNotPermittedException.createCallNotPermittedException(breaker)));
            }
            long start = System.nanoTime();
            return chain.filter(exchange)
                    .doOnSuccess(done -> {
                        var status = exchange.getResponse().getStatusCode();
                        long elapsed = System.nanoTime() - start;
                        if (status != null && status.is5xxServerError()) {
                            breaker.onError(elapsed, TimeUnit.NANOSECONDS, new IllegalStateException("5xx"));
                        }
                        else {
                            breaker.onSuccess(elapsed, TimeUnit.NANOSECONDS);
                        }
                    })
                    .doOnError(ex -> {
                        // A client that went away says nothing about the target
                        if (ex instanceof AbortedException) {
                            breaker.releasePermission();
                        }
                        else {
                            breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, ex);
                        }
                    })
                    .doOnCancel(breaker::releasePermission);
        });
    }

    @Override
    public int getOrder() {
        return Gate.CIRCUIT_BREAKER;
    }
}
