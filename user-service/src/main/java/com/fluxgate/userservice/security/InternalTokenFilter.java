package com.fluxgate.userservice.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.userservice.web.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** Deliberately not a bean: Spring Boot would also run it for every other request. */
class InternalTokenFilter extends OncePerRequestFilter {

    private final byte[] expected;
    private final HandlerExceptionResolver resolver;

    InternalTokenFilter(String variable, String token, HandlerExceptionResolver resolver) {
        // An unset variable can arrive here as the unresolved placeholder
        if (token.length() < 32 || token.startsWith("${")) {
            throw new IllegalStateException(variable + " must be set to at least 32 characters");
        }
        this.expected = token.getBytes(StandardCharsets.UTF_8);
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(InternalApi.TOKEN_HEADER);
        if (presented == null || !MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.UTF_8))) {
            resolver.resolveException(request, response, null,
                    new ApiException(HttpStatus.UNAUTHORIZED, "Service credential required"));
            return;
        }
        chain.doFilter(request, response);
    }
}
