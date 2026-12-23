package com.fluxgate.userservice.auth;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;

import com.fluxgate.userservice.config.AuthProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuthController {

    static final String REFRESH_COOKIE = "fg_refresh";

    private final AuthService auth;
    private final AuthProperties properties;
    private final Map<String, Object> publicKeys;
    private final ClientAddress clientAddress;

    AuthController(AuthService auth, AuthProperties properties, RSAKey signingKey,
            ClientAddress clientAddress) {
        this.clientAddress = clientAddress;
        this.auth = auth;
        this.properties = properties;
        this.publicKeys = new JWKSet(signingKey).toPublicJWKSet().toJSONObject();
    }

    @PostMapping("/api/auth/signup")
    ResponseEntity<AuthDtos.AccessToken> signup(@Valid @RequestBody AuthDtos.Signup request) {
        return respond(HttpStatus.CREATED, auth.signup(request));
    }

    @PostMapping("/api/auth/login")
    ResponseEntity<AuthDtos.AccessToken> login(@Valid @RequestBody AuthDtos.Login request,
            HttpServletRequest http) throws UnknownHostException {
        // The container reports an IP literal, so this does no lookup
        String ip = clientAddress.of(InetAddress.getByName(http.getRemoteAddr()),
                Collections.list(http.getHeaders("X-Forwarded-For")));
        return respond(HttpStatus.OK, auth.login(request, ip));
    }

    @PostMapping("/api/auth/refresh")
    ResponseEntity<AuthDtos.AccessToken> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        return respond(HttpStatus.OK, auth.refresh(refreshToken));
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        auth.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .build();
    }

    @GetMapping("/.well-known/jwks.json")
    Map<String, Object> jwks() {
        return publicKeys;
    }

    private ResponseEntity<AuthDtos.AccessToken> respond(HttpStatus status, Session session) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookie(session.refreshToken(), session.refreshTokenTtl()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new AuthDtos.AccessToken(session.accessToken(), "Bearer",
                        session.accessTokenTtl().toSeconds()));
    }

    private String cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Strict")
                .path("/api/auth")
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
