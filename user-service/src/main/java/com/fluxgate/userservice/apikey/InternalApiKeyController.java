package com.fluxgate.userservice.apikey;

import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.common.internal.ApiKeyLookup;
import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** For the gateway only; SecurityConfig requires the service credential. */
@RestController
class InternalApiKeyController {

    private final ApiKeyService apiKeys;

    InternalApiKeyController(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
    }

    @PostMapping(InternalApi.RESOLVE_API_KEY_PATH)
    ApiKeyIdentity resolve(@RequestBody ApiKeyLookup lookup) {
        if (lookup.keyHash() == null || !lookup.keyHash().matches("[0-9a-f]{64}")) {
            throw ApiException.badRequest("keyHash must be a SHA-256 hex hash");
        }
        return apiKeys.findActiveByHash(lookup.keyHash()).orElseThrow(() -> ApiException.notFound("API key"));
    }
}
