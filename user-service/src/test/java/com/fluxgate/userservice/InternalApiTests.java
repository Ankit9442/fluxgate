package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;

import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.userservice.security.Secrets;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class InternalApiTests extends AbstractIntegrationTest {

    @Test
    void resolvesAnActiveKeyByItsHashUntilItIsRevoked() throws Exception {
        var owner = signup();
        var created = send(as(owner, json(post("/api/api-keys"), "{\"name\":\"ci\"}")));
        String id = read(created, "$.id");
        String hash = Secrets.sha256(read(created, "$.key"));

        var resolved = resolve(hash);
        assertThat(resolved.getStatus()).isEqualTo(200);
        assertThat(InternalApiTests.<String>read(resolved, "$.keyId")).isEqualTo(id);
        assertThat(InternalApiTests.<String>read(resolved, "$.orgId")).isEqualTo(orgId(owner));

        send(as(owner, delete("/api/api-keys/" + id)));
        assertThat(resolve(hash).getStatus()).isEqualTo(404);
        assertThat(resolve("not-a-hash").getStatus()).isEqualTo(400);
    }

    @Test
    void listsOnlyTheEnabledRoutesOfThatOrganization() throws Exception {
        var acme = signup();
        var other = signup();
        send(as(acme, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL))));
        send(as(acme, json(post("/api/routes"),
                routeJson("/off", PUBLIC_URL).replace("}", ",\"enabled\":false}"))));
        send(as(other, json(post("/api/routes"), routeJson("/theirs", PUBLIC_URL))));

        var response = send(trusted(get(InternalApi.ORG_ROUTES_PATH, orgId(acme))));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(InternalApiTests.<List<String>>read(response, "$.routes[*].path")).containsExactly("/orders");
        assertThat(InternalApiTests.<List<String>>read(response, "$.routes[0].methods"))
                .containsExactlyInAnyOrder("GET", "POST");
    }

    @Test
    void onlyTheServiceCredentialOpensInternalEndpoints() throws Exception {
        var owner = signup();
        String url = InternalApi.ORG_ROUTES_PATH.replace("{orgId}", UUID.randomUUID().toString());

        var anonymous = send(get(url));
        var wrong = send(get(url).header(InternalApi.TOKEN_HEADER, INTERNAL_TOKEN + "x"));
        var userToken = send(as(owner, get(url)));

        assertThat(List.of(anonymous, wrong, userToken)).extracting(MockHttpServletResponse::getStatus)
                .containsOnly(401);
        assertThat(anonymous.getContentType()).startsWith("application/problem+json");
        // The credential is not a user login
        assertThat(send(trusted(get("/api/routes"))).getStatus()).isEqualTo(401);
    }

    private MockHttpServletResponse resolve(String keyHash) throws Exception {
        return send(trusted(json(post(InternalApi.RESOLVE_API_KEY_PATH), "{\"keyHash\":\"%s\"}".formatted(keyHash))));
    }

    private static MockHttpServletRequestBuilder trusted(MockHttpServletRequestBuilder request) {
        return request.header(InternalApi.TOKEN_HEADER, INTERNAL_TOKEN);
    }

    private String orgId(Account account) throws Exception {
        return read(send(as(account, get("/api/me"))), "$.organizationId");
    }
}
