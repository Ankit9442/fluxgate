package com.fluxgate.gateway.web;

import java.io.IOException;

import com.fluxgate.gateway.ssrf.SsrfBlockedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

/** Every error the gateway produces is a ProblemDetail. */
@Component
@Order(-2)
class ProblemExceptionHandler implements WebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemExceptionHandler.class);

    private final JsonMapper json;

    ProblemExceptionHandler(JsonMapper json) {
        this.json = json;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(error);
        }
        ProblemDetail problem;
        response.getHeaders().remove(HttpHeaders.CONTENT_LENGTH);
        if (error instanceof ErrorResponse known) {
            problem = known.getBody();
            response.getHeaders().putAll(known.getHeaders());
        }
        else if (Failures.neverSent(error) || Failures.causedBy(error, IOException.class)) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                    Failures.causedBy(error, SsrfBlockedException.class)
                            ? "The target address is not allowed" : "The target could not be reached");
            log.warn("Upstream failure: {}", error.toString());
        }
        else {
            problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
            log.error("Unexpected gateway error", error);
        }
        response.setStatusCode(HttpStatus.valueOf(problem.getStatus()));
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(json.writeValueAsBytes(problem))));
    }
}
