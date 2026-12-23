package com.fluxgate.userservice.apikey;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.security.Caller;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ApiKeyController {

    private final ApiKeyService apiKeys;

    ApiKeyController(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
    }

    @GetMapping("/api/api-keys")
    List<ApiKeyDtos.ApiKeySummary> list(@AuthenticationPrincipal Jwt jwt) {
        return apiKeys.list(Caller.of(jwt).orgId());
    }

    @PostMapping("/api/api-keys")
    ResponseEntity<ApiKeyDtos.CreatedApiKey> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ApiKeyDtos.CreateApiKey request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(apiKeys.create(Caller.of(jwt), request));
    }

    @DeleteMapping("/api/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        apiKeys.revoke(Caller.of(jwt).orgId(), id);
    }
}
