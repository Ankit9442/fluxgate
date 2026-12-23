package com.fluxgate.userservice.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.config.AuthProperties;
import com.fluxgate.userservice.member.User;
import com.fluxgate.userservice.security.Secrets;
import com.nimbusds.jose.jwk.RSAKey;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

@Component
class TokenIssuer {

    private final JwtEncoder encoder;
    private final RSAKey signingKey;
    private final AuthProperties properties;
    private final RefreshTokenRepository refreshTokens;

    TokenIssuer(JwtEncoder encoder, RSAKey signingKey, AuthProperties properties,
            RefreshTokenRepository refreshTokens) {
        this.encoder = encoder;
        this.signingKey = signingKey;
        this.properties = properties;
        this.refreshTokens = refreshTokens;
    }

    /** Starts a new login session. */
    Session newSession(User user) {
        return issue(user, UUID.randomUUID(), Instant.now().plus(properties.sessionTtl()));
    }

    /** Callers must run this in a transaction holding the user's row lock, or for a brand new user. */
    Session issue(User user, UUID familyId, Instant familyExpiresAt) {
        Instant now = Instant.now();
        Instant refreshExpiry = now.plus(properties.refreshTokenTtl());
        if (refreshExpiry.isAfter(familyExpiresAt)) {
            refreshExpiry = familyExpiresAt;
        }
        String refreshToken = Secrets.randomToken();
        refreshTokens.save(new RefreshToken(user.getId(), user.getOrgId(), familyId, Secrets.sha256(refreshToken),
                refreshExpiry, familyExpiresAt));

        var claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer(properties.issuer())
                .audience(List.of(properties.audience()))
                .subject(user.getId().toString())
                .claim("org", user.getOrgId().toString())
                .claim("role", user.getRole().name())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(signingKey.getKeyID()).build();
        String accessToken = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        return new Session(accessToken, properties.accessTokenTtl(), refreshToken,
                java.time.Duration.between(now, refreshExpiry));
    }
}
