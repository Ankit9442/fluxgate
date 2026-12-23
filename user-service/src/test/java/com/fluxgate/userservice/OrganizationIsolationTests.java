package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;

import org.junit.jupiter.api.Test;

class OrganizationIsolationTests extends AbstractIntegrationTest {

    @Test
    void routesOfAnotherOrganizationCannotBeReadOrChanged() throws Exception {
        var acme = signup();
        var rival = signup();
        String id = read(send(as(acme, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL)))), "$.id");

        assertThat(send(as(rival, get("/api/routes/" + id))).getStatus()).isEqualTo(404);
        assertThat(send(as(rival, json(put("/api/routes/" + id), routeUpdateJson("/stolen", 1, 0)))).getStatus())
                .isEqualTo(404);
        assertThat(send(as(rival, delete("/api/routes/" + id))).getStatus()).isEqualTo(404);
        assertThat(list(rival, "/api/routes")).isEmpty();

        var unchanged = send(as(acme, get("/api/routes/" + id)));
        assertThat(unchanged.getStatus()).isEqualTo(200);
        assertThat(OrganizationIsolationTests.<String>read(unchanged, "$.path")).isEqualTo("/orders");
    }

    @Test
    void apiKeysOfAnotherOrganizationCannotBeSeenOrRevoked() throws Exception {
        var acme = signup();
        var rival = signup();
        String id = read(send(as(acme, json(post("/api/api-keys"), "{\"name\":\"ci\"}"))), "$.id");

        assertThat(send(as(rival, delete("/api/api-keys/" + id))).getStatus()).isEqualTo(404);
        assertThat(list(rival, "/api/api-keys")).isEmpty();
        assertThat(OrganizationIsolationTests.<Object>read(send(as(acme, get("/api/api-keys"))), "$[0].revokedAt"))
                .isNull();
    }

    @Test
    void membersOfAnotherOrganizationCannotBeSeenOrRemoved() throws Exception {
        var acme = signup();
        var rival = signup();
        String id = read(send(as(acme, get("/api/me"))), "$.id");

        assertThat(send(as(rival, delete("/api/members/" + id))).getStatus()).isEqualTo(404);
        assertThat(list(rival, "/api/members")).hasSize(1);
        assertThat(send(as(acme, get("/api/me"))).getStatus()).isEqualTo(200);
    }

    @Test
    void anOrganizationIdSentByTheClientIsIgnored() throws Exception {
        var acme = signup();
        var rival = signup();
        String acmeOrg = read(send(as(acme, get("/api/me"))), "$.organizationId");
        String body = routeJson("/planted", PUBLIC_URL).replaceFirst("\\{", "{\"orgId\":\"" + acmeOrg + "\",");

        assertThat(send(as(rival, json(post("/api/routes?orgId=" + acmeOrg), body))).getStatus()).isEqualTo(201);

        assertThat(list(acme, "/api/routes")).isEmpty();
        assertThat(list(rival, "/api/routes")).hasSize(1);
    }

    private List<Object> list(Account account, String path) throws Exception {
        return read(send(as(account, get(path))), "$");
    }
}
