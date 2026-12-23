package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fluxgate.userservice.apikey.ApiKeyService;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

class ApiKeyTests extends AbstractIntegrationTest {

    @Autowired
    ApiKeyService apiKeys;

    @Test
    void aKeyIsShownOnceStoredHashedAndStopsWorkingWhenRevoked() throws Exception {
        var owner = signup();

        var created = send(as(owner, json(post("/api/api-keys"), "{\"name\":\"ci\"}")));
        assertThat(created.getStatus()).isEqualTo(201);
        String id = read(created, "$.id");
        String key = read(created, "$.key");
        assertThat(key).matches("fg_[0-9a-f]{12}_[A-Za-z0-9_-]{43}");

        var listed = send(as(owner, get("/api/api-keys"))).getContentAsString();
        assertThat(listed).contains(key.substring(0, 15)).doesNotContain(key);
        assertThat(jdbc.queryForObject("select key_hash from users.api_keys where id = ?::uuid", String.class, id))
                .matches("[0-9a-f]{64}")
                .isNotEqualTo(key);
        assertThat(apiKeys.findActive(key)).isPresent();
        assertThat(apiKeys.findActive(key + "x")).isEmpty();

        assertThat(send(as(owner, delete("/api/api-keys/" + id))).getStatus()).isEqualTo(204);
        assertThat(apiKeys.findActive(key)).isEmpty();
    }
}
