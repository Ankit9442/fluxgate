package com.fluxgate.userservice.auth;

import java.time.Instant;

import com.fluxgate.userservice.member.Emails;
import com.fluxgate.userservice.member.Organization;
import com.fluxgate.userservice.member.OrganizationRepository;
import com.fluxgate.userservice.member.Role;
import com.fluxgate.userservice.member.User;
import com.fluxgate.userservice.member.UserRepository;
import com.fluxgate.userservice.security.Secrets;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactions are explicit here so that BCrypt never runs while holding a database connection,
 * and so that revoking a reused token is committed even though the request fails.
 */
@Service
class AuthService {

    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final RefreshTokenRepository refreshTokens;
    private final TokenIssuer tokenIssuer;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;
    private final LoginThrottle throttle;
    /** Compared against when the email is unknown, so both failures take the same time. */
    private final String dummyHash;

    AuthService(UserRepository users, OrganizationRepository organizations, RefreshTokenRepository refreshTokens,
            TokenIssuer tokenIssuer, PasswordEncoder passwordEncoder, TransactionTemplate transaction,
            LoginThrottle throttle) {
        this.throttle = throttle;
        this.users = users;
        this.organizations = organizations;
        this.refreshTokens = refreshTokens;
        this.tokenIssuer = tokenIssuer;
        this.passwordEncoder = passwordEncoder;
        this.transaction = transaction;
        this.dummyHash = passwordEncoder.encode(Secrets.randomToken());
    }

    Session signup(AuthDtos.Signup request) {
        String email = Emails.normalize(request.email());
        if (users.existsByEmailAndRemovedAtIsNull(email)) {
            throw ApiException.conflict("Email is already registered");
        }
        String passwordHash = passwordEncoder.encode(request.password());
        return transaction.execute(status -> {
            var organization = organizations.save(new Organization(request.organizationName().strip()));
            var owner = users.save(new User(organization.getId(), email, passwordHash, Role.OWNER));
            return tokenIssuer.newSession(owner);
        });
    }

    Session login(AuthDtos.Login request, String clientIp) {
        String email = Emails.normalize(request.email());
        throttle.reserve(email, clientIp);
        var user = users.findByEmailAndRemovedAtIsNull(email);
        boolean matches = passwordEncoder.matches(request.password(),
                user.map(User::getPasswordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            throw invalidCredentials();
        }
        throttle.succeeded(email, clientIp);
        return transaction.execute(status -> users.lockActive(user.get().getId(), user.get().getOrgId())
                .map(tokenIssuer::newSession)
                .orElseThrow(AuthService::invalidCredentials));
    }

    Session refresh(String refreshToken) {
        Session session = refreshToken == null ? null : transaction.execute(status -> rotate(refreshToken));
        if (session == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token");
        }
        return session;
    }

    private Session rotate(String refreshToken) {
        String hash = Secrets.sha256(refreshToken);
        var token = refreshTokens.findByTokenHash(hash).orElse(null);
        if (token == null) {
            return null;
        }
        // Read from the database, so the new access token carries the user's current role
        var user = users.lockActive(token.getUserId(), token.getOrgId()).orElse(null);
        if (user == null) {
            return null;
        }
        if (refreshTokens.markUsed(hash) == 0) {
            // Already used or revoked: treat as stolen and end the whole session
            refreshTokens.revokeFamily(token.getFamilyId());
            return null;
        }
        if (token.getExpiresAt().isBefore(Instant.now())) {
            return null;
        }
        return tokenIssuer.issue(user, token.getFamilyId(), token.getFamilyExpiresAt());
    }

    void logout(String refreshToken) {
        if (refreshToken == null) {
            return;
        }
        transaction.executeWithoutResult(status -> refreshTokens.findByTokenHash(Secrets.sha256(refreshToken))
                .ifPresent(token -> {
                    users.lockActive(token.getUserId(), token.getOrgId());
                    refreshTokens.revokeFamily(token.getFamilyId());
                }));
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }
}
