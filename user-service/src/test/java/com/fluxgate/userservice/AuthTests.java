package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import com.nimbusds.jose.jwk.JWKSet;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class AuthTests extends AbstractIntegrationTest {

    @MockitoSpyBean
    PasswordEncoder passwordEncoder;

    @Test
    void signupCreatesAnOwner() throws Exception {
        var owner = signup();

        var me = send(as(owner, get("/api/me")));

        assertThat(me.getStatus()).isEqualTo(200);
        assertThat(AuthTests.<String>read(me, "$.role")).isEqualTo("OWNER");
        assertThat(owner.refreshCookie().isHttpOnly()).isTrue();
        assertThat(owner.refreshCookie().getSecure()).isTrue();
        assertThat(owner.refreshCookie().getPath()).isEqualTo("/api/auth");
        assertThat(jdbc.queryForObject("select password_hash from users.users where email = ?", String.class,
                owner.email())).startsWith("$2");
    }

    @Test
    void emailIsUniqueIgnoringCase() throws Exception {
        var owner = signup();

        var response = send(json(post("/api/auth/signup"),
                "{\"organizationName\":\"Other\",\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(owner.email().toUpperCase(), PASSWORD)));

        assertThat(response.getStatus()).isEqualTo(409);
    }

    @Test
    void concurrentSignupsWithOneEmailCreateOneAccount() throws Exception {
        String body = "{\"organizationName\":\"Race\",\"email\":\"%s\",\"password\":\"%s\"}"
                .formatted(uniqueEmail(), PASSWORD);
        Callable<Integer> signup = () -> send(json(post("/api/auth/signup"), body)).getStatus();

        assertThat(concurrently(List.of(signup, signup))).containsExactlyInAnyOrder(201, 409);
    }

    @Test
    void unknownEmailAndWrongPasswordLookTheSame() throws Exception {
        var owner = signup();
        String unknown = uniqueEmail();

        var wrongPassword = loginAttempt(owner.email(), "not-the-password");
        var unknownEmail = loginAttempt(unknown, "password-for-nobody");

        assertThat(wrongPassword.getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getStatus()).isEqualTo(401);
        assertThat(unknownEmail.getContentAsString()).isEqualTo(wrongPassword.getContentAsString());
        // The unknown email still costs a BCrypt comparison
        verify(passwordEncoder).matches(eq("password-for-nobody"), startsWith("$2"));
    }

    @Test
    void passwordsOverSeventyTwoBytesAreRejected() throws Exception {
        String tooLong = "\uD83D\uDD11".repeat(19); // 19 characters to a reader, 76 bytes

        var signup = send(json(post("/api/auth/signup"),
                "{\"organizationName\":\"Acme\",\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(uniqueEmail(), tooLong)));
        var login = loginAttempt(uniqueEmail(), "a".repeat(73));
        var exactly72 = send(json(post("/api/auth/signup"),
                "{\"organizationName\":\"Acme\",\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(uniqueEmail(), "a".repeat(72))));

        assertThat(signup.getStatus()).isEqualTo(400);
        assertThat(AuthTests.<String>read(signup, "$.errors.password")).contains("72 bytes");
        assertThat(login.getStatus()).isEqualTo(400);
        assertThat(exactly72.getStatus()).isEqualTo(201);
    }

    @Test
    void refreshRotatesAndReuseEndsTheSession() throws Exception {
        var owner = signup();

        var first = refresh(owner);
        assertThat(first.getStatus()).isEqualTo(200);
        var rotated = account(owner.email(), first);
        assertThat(rotated.refreshCookie().getValue()).isNotEqualTo(owner.refreshCookie().getValue());

        assertThat(refresh(owner).getStatus()).isEqualTo(401);
        assertThat(refresh(rotated).getStatus()).isEqualTo(401);
    }

    @Test
    void concurrentRefreshOfOneTokenSucceedsOnce() throws Exception {
        var owner = signup();
        Callable<Integer> refresh = () -> refresh(owner).getStatus();

        assertThat(concurrently(List.of(refresh, refresh))).containsExactlyInAnyOrder(200, 401);
    }

    @Test
    void refreshReadsTheRoleFromTheDatabase() throws Exception {
        var owner = signup();
        jdbc.update("update users.users set role = 'MEMBER' where email = ?", owner.email());

        var refreshed = account(owner.email(), refresh(owner));

        assertThat(verifyWithJwks(refreshed.accessToken()).getClaimAsString("role")).isEqualTo("MEMBER");
    }

    @Test
    void expiredMissingAndLoggedOutTokensAreRejected() throws Exception {
        var expired = signup();
        jdbc.update("""
                update users.refresh_tokens set expires_at = now() - interval '1 second'
                where user_id = (select id from users.users where email = ?)""", expired.email());
        var loggedOut = signup();
        assertThat(send(post("/api/auth/logout").cookie(loggedOut.refreshCookie())).getStatus()).isEqualTo(204);

        assertThat(refresh(expired).getStatus()).isEqualTo(401);
        assertThat(refresh(loggedOut).getStatus()).isEqualTo(401);
        assertThat(send(post("/api/auth/refresh")).getStatus()).isEqualTo(401);
    }

    @Test
    void accessTokensVerifyWithThePublishedPublicKeyOnly() throws Exception {
        var owner = signup();

        Jwt jwt = verifyWithJwks(owner.accessToken());

        assertThat(jwt.getAudience()).containsExactly("fluxgate");
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(900));
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsKey("kid");
        var key = (Map<?, ?>) ((List<?>) read(send(get("/.well-known/jwks.json")), "$.keys")).getFirst();
        assertThat(key.keySet()).map(Object::toString).contains("n", "e").doesNotContain("d", "p", "q");
    }

    @Test
    void tamperedTokensAreRejected() throws Exception {
        var owner = signup();
        var parts = owner.accessToken().split("\\.");
        var forged = new Account(owner.email(), parts[0] + "." + parts[1] + "." + "A".repeat(parts[2].length()),
                null);

        assertThat(send(as(forged, get("/api/me"))).getStatus()).isEqualTo(401);
    }

    private Jwt verifyWithJwks(String token) throws Exception {
        var jwks = JWKSet.parse(send(get("/.well-known/jwks.json")).getContentAsString());
        var key = jwks.getKeys().getFirst().toRSAKey().toRSAPublicKey();
        return NimbusJwtDecoder.withPublicKey(key).build().decode(token);
    }

    private MockHttpServletResponse refresh(Account account) throws Exception {
        return send(post("/api/auth/refresh").cookie(account.refreshCookie()));
    }

    private MockHttpServletResponse loginAttempt(String email, String password) throws Exception {
        return send(json(post("/api/auth/login"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }
}
