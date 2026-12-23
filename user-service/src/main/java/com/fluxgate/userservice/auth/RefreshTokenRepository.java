package com.fluxgate.userservice.auth;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Returns 0 if the token was already used or revoked. */
    @Modifying
    @Query("""
            update RefreshToken t set t.usedAt = current_timestamp
            where t.tokenHash = :tokenHash and t.usedAt is null and t.revokedAt is null""")
    int markUsed(String tokenHash);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = current_timestamp where t.familyId = :familyId and t.revokedAt is null")
    void revokeFamily(UUID familyId);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = current_timestamp where t.userId = :userId and t.revokedAt is null")
    void revokeByUser(UUID userId);
}
