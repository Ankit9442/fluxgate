package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RouteTests extends AbstractIntegrationTest {

    @Test
    void createReadUpdateDelete() throws Exception {
        var owner = signup();

        var created = send(as(owner, json(post("/api/routes"), routeJson("/shop/orders", PUBLIC_URL))));
        assertThat(created.getStatus()).isEqualTo(201);
        assertThat(RouteTests.<Boolean>read(created, "$.enabled")).isTrue();
        assertThat(RouteTests.<Integer>read(created, "$.version")).isZero();
        String url = "/api/routes/" + RouteTests.<String>read(created, "$.id");

        var updated = send(as(owner, json(put(url), routeUpdateJson("/shop/orders", 5, 0))));
        assertThat(updated.getStatus()).isEqualTo(200);
        assertThat(RouteTests.<Integer>read(updated, "$.version")).isEqualTo(1);
        assertThat(RouteTests.<List<String>>read(send(as(owner, get(url))), "$.methods")).containsExactly("GET");

        assertThat(send(as(owner, delete(url))).getStatus()).isEqualTo(204);
        assertThat(send(as(owner, get(url))).getStatus()).isEqualTo(404);
    }

    @Test
    void updatesNeedTheCurrentVersion() throws Exception {
        var owner = signup();
        String url = "/api/routes/" + RouteTests.<String>read(
                send(as(owner, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL)))), "$.id");
        assertThat(send(as(owner, json(put(url), routeUpdateJson("/orders", 5, 0)))).getStatus()).isEqualTo(200);

        var stale = send(as(owner, json(put(url), routeUpdateJson("/orders", 9, 0))));
        var missing = send(as(owner, json(put(url), routeUpdateJson("/orders", 9, 0).replace(",\"version\":0", ""))));

        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(missing.getStatus()).isEqualTo(400);
        assertThat(RouteTests.<Integer>read(send(as(owner, get(url))), "$.rateLimitPerMinute")).isEqualTo(5);
    }

    @Test
    void concurrentUpdatesOfOneVersionSucceedOnce() throws Exception {
        var owner = signup();
        String url = "/api/routes/" + RouteTests.<String>read(
                send(as(owner, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL)))), "$.id");
        Callable<Integer> update = () -> send(as(owner, json(put(url), routeUpdateJson("/orders", 7, 0))))
                .getStatus();

        assertThat(concurrently(List.of(update, update))).containsExactlyInAnyOrder(200, 409);
    }

    @Test
    void pathsAreUniquePerOrganization() throws Exception {
        var acme = signup();
        var other = signup();
        var body = routeJson("/orders", PUBLIC_URL);

        assertThat(send(as(acme, json(post("/api/routes"), body))).getStatus()).isEqualTo(201);
        assertThat(send(as(acme, json(post("/api/routes"), body))).getStatus()).isEqualTo(409);
        assertThat(send(as(other, json(post("/api/routes"), body))).getStatus()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(strings = { "orders", "/", "/orders/", "//orders", "/a/../b", "/a/..", "/a/./b", "/a%2Fb",
            "/a%2e%2e/b", "/a\\\\b", "/a?x=1", "/a/*", "/actuator", "/Actuator/env", "/.well-known/jwks.json",
            "/internal/x", "/fallback" })
    void unsafeAndReservedPathsAreRejected(String path) throws Exception {
        var owner = signup();

        var response = send(as(owner, json(post("/api/routes"), routeJson(path, PUBLIC_URL))));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(RouteTests.<String>read(response, "$.detail")).startsWith("path ");
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://internal.example.com", "http://mixed.example.com",
            "http://169.254.169.254/latest/meta-data", "http://unknown.example.com" })
    void unsafeTargetsAreRejectedOnCreateAndUpdate(String target) throws Exception {
        var owner = signup();
        String url = "/api/routes/" + RouteTests.<String>read(
                send(as(owner, json(post("/api/routes"), routeJson("/safe", PUBLIC_URL)))), "$.id");

        assertThat(send(as(owner, json(post("/api/routes"), routeJson("/orders", target)))).getStatus())
                .isEqualTo(400);
        assertThat(send(as(owner, json(put(url), routeUpdateJson("/safe", 5, 0).replace(PUBLIC_URL, target))))
                .getStatus()).isEqualTo(400);
    }
}
