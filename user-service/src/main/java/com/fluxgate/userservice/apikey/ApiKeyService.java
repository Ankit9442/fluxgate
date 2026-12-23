package com.fluxgate.userservice.apikey;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fluxgate.userservice.security.Caller;
import com.fluxgate.userservice.security.Secrets;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeys;

    ApiKeyService(ApiKeyRepository apiKeys) {
        this.apiKeys = apiKeys;
    }

    public ApiKeyDtos.CreatedApiKey create(Caller caller, ApiKeyDtos.CreateApiKey request) {
        String prefix = "fg_" + Secrets.randomHex(6);
        String key = prefix + "_" + Secrets.randomToken();
        var saved = apiKeys.save(new ApiKey(caller.orgId(), request.name().strip(), prefix, Secrets.sha256(key),
                caller.userId()));
        return new ApiKeyDtos.CreatedApiKey(saved.getId(), saved.getName(), prefix, key, saved.getCreatedAt());
    }

    public List<ApiKeyDtos.ApiKeySummary> list(UUID orgId) {
        return apiKeys.findByOrgIdOrderByCreatedAt(orgId).stream().map(ApiKeyDtos.ApiKeySummary::from).toList();
    }

    @Transactional
    public void revoke(UUID orgId, UUID id) {
        apiKeys.findByIdAndOrgId(id, orgId).orElseThrow(() -> ApiException.notFound("API key")).revoke();
    }

    /** Resolves a presented key. The gateway will use this contract in Phase 3. */
    public Optional<ApiKeyDtos.ApiKeyIdentity> findActive(String presentedKey) {
        return apiKeys.findByKeyHashAndRevokedAtIsNull(Secrets.sha256(presentedKey))
                .map(key -> new ApiKeyDtos.ApiKeyIdentity(key.getId(), key.getOrgId()));
    }
}
