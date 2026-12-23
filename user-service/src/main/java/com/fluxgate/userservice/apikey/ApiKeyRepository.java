package com.fluxgate.userservice.apikey;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ApiKeyRepository extends JpaRepository<ApiKey, UUID> {

    List<ApiKey> findByOrgIdOrderByCreatedAt(UUID orgId);

    Optional<ApiKey> findByIdAndOrgId(UUID id, UUID orgId);

    Optional<ApiKey> findByKeyHashAndRevokedAtIsNull(String keyHash);
}
