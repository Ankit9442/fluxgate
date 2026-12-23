package com.fluxgate.userservice.security;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.member.UserRepository;
import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
class SecurityConfig {

    /** analytics-service's one endpoint: only its own credential opens it. */
    @Bean
    @Order(1)
    SecurityFilterChain userStatusFilterChain(HttpSecurity http,
            @Value("${fluxgate.internal.analytics-token}") String token,
            @Value("${fluxgate.internal.token}") String gatewayToken,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
        if (token.equals(gatewayToken)) {
            throw new IllegalStateException("FLUXGATE_ANALYTICS_TOKEN must differ from FLUXGATE_INTERNAL_TOKEN");
        }
        return serviceOnly(http, "/internal/orgs/*/users/*",
                new InternalTokenFilter("FLUXGATE_ANALYTICS_TOKEN", token, resolver));
    }

    /** The gateway's endpoints, and anything else under /internal. */
    @Bean
    @Order(2)
    SecurityFilterChain internalFilterChain(HttpSecurity http,
            @Value("${fluxgate.internal.token}") String token,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
        return serviceOnly(http, "/internal/**",
                new InternalTokenFilter("FLUXGATE_INTERNAL_TOKEN", token, resolver));
    }

    private static SecurityFilterChain serviceOnly(HttpSecurity http, String paths, InternalTokenFilter filter)
            throws Exception {
        return http
                .securityMatcher(paths)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(filter, AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
        // Both delegate to the MVC exception handler so that 401 and 403 are ProblemDetail too
        AuthenticationEntryPoint entryPoint = (request, response, ex) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            resolver.resolveException(request, response, null, ex);
        };
        AccessDeniedHandler denied = (request, response, ex) -> resolver.resolveException(request, response, null, ex);

        return http
                // APIs authenticate with a bearer header; the only cookie is SameSite=Strict
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/auth/**", "/.well-known/jwks.json", "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/**").authenticated()
                        .requestMatchers("/api/**").hasRole("OWNER")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(denied))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(denied))
                .build();
    }

    /** Looks the user up on every request, so removing a member takes effect at once. */
    @Bean
    Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter(UserRepository users) {
        return jwt -> {
            var user = users.findByIdAndOrgIdAndRemovedAtIsNull(UUID.fromString(jwt.getSubject()),
                            UUID.fromString(jwt.getClaimAsString("org")))
                    .orElseThrow(() -> new InvalidBearerTokenException("User is no longer active"));
            return new JwtAuthenticationToken(jwt,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
