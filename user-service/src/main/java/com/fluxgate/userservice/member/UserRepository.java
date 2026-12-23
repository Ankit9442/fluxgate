package com.fluxgate.userservice.member;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmailAndRemovedAtIsNull(String email);

    boolean existsByEmailAndRemovedAtIsNull(String email);

    Optional<User> findByIdAndOrgIdAndRemovedAtIsNull(UUID id, UUID orgId);

    List<User> findByOrgIdAndRemovedAtIsNullOrderByCreatedAt(UUID orgId);

    long countByOrgIdAndRoleAndRemovedAtIsNull(UUID orgId, Role role);

    /** Serialises token issue, rotation and revocation for one user. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.orgId = :orgId and u.removedAt is null")
    Optional<User> lockActive(UUID id, UUID orgId);
}
