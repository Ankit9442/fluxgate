package com.fluxgate.gateway.userservice;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.common.internal.ApiKeyLookup;
import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.common.internal.OrgRoutes;
import com.fluxgate.gateway.config.GatewayProperties;
import com.fluxgate.gateway.web.GateException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.netty.channel.ChannelOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

/** Internal calls with a short timeout and a circuit breaker. Any failure is a 503. */
@Component
public class UserServiceClient {

    private static final Logger log = LoggerFactory.getLogger(UserServiceClient.class);

    private final WebClient client;
    private final Duration timeout;
    private final CircuitBreaker breaker;

    UserServiceClient(GatewayProperties properties, CircuitBreakerRegistry breakers) {
        this.timeout = properties.userServiceTimeout();
        var http = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 1000)
                .responseTimeout(timeout);
        this.client = WebClient.builder()
                .baseUrl(properties.userServiceUrl().toString())
                .clientConnector(new ReactorClientHttpConnector(http))
                .defaultHeader(InternalApi.TOKEN_HEADER, properties.internalToken())
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
        this.breaker = breakers.circuitBreaker("user-service", CircuitBreakerConfig.custom()
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build());
    }

    /** Empty when there is no active key with this hash. */
    public Mono<Optional<ApiKeyIdentity>> resolveKey(String keyHash) {
        return guarded(client.post()
                .uri(InternalApi.RESOLVE_API_KEY_PATH)
                .bodyValue(new ApiKeyLookup(keyHash))
                .exchangeToMono(response -> {
                    if (response.statusCode() == HttpStatus.NOT_FOUND) {
                        return response.releaseBody().thenReturn(Optional.<ApiKeyIdentity>empty());
                    }
                    if (!response.statusCode().is2xxSuccessful()) {
                        return response.createError();
                    }
                    return response.bodyToMono(ApiKeyIdentity.class).map(Optional::of);
                }));
    }

    public Mono<OrgRoutes> routes(UUID orgId) {
        return guarded(client.get()
                .uri(InternalApi.ORG_ROUTES_PATH, orgId)
                .retrieve()
                .bodyToMono(OrgRoutes.class));
    }

    private <T> Mono<T> guarded(Mono<T> call) {
        return call.timeout(timeout)
                .transformDeferred(CircuitBreakerOperator.of(breaker))
                .doOnError(ex -> log.warn("user-service call failed: {}", ex.toString()))
                .onErrorMap(ex -> new GateException(HttpStatus.SERVICE_UNAVAILABLE,
                        "The gateway cannot verify this request right now", ex));
    }
}
