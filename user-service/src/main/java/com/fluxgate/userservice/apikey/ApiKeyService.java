package com.fluxgate.userservice.apikey;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fluxgate.common.events.ApiKeyRevoked;
import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.userservice.security.Caller;
import com.fluxgate.userservice.security.Secrets;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeys;
    private final ApplicationEventPublisher events;

    ApiKeyService(ApiKeyRepository apiKeys, ApplicationEventPublisher events) {
        this.events = events;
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
        var key = apiKeys.findByIdAndOrgId(id, orgId).orElseThrow(() -> ApiException.notFound("API key"));
        key.revoke();
        // Sent after commit, and again on a repeated revoke in case the first event was lost
        events.publishEvent(new ApiKeyRevoked(orgId, id, key.getKeyHash()));
    }

    /** Resolves a presented key. */
    public Optional<ApiKeyIdentity> findActive(String presentedKey) {
        return findActiveByHash(Secrets.sha256(presentedKey));
    }

    public Optional<ApiKeyIdentity> findActiveByHash(String keyHash) {
        return apiKeys.findByKeyHashAndRevokedAtIsNull(keyHash)
                .map(key -> new ApiKeyIdentity(key.getId(), key.getOrgId()));
    }
}
