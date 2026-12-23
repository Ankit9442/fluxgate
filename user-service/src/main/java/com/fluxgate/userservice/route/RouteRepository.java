package com.fluxgate.userservice.route;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface RouteRepository extends JpaRepository<Route, UUID> {

    List<Route> findByOrgIdOrderByPath(UUID orgId);

    Optional<Route> findByIdAndOrgId(UUID id, UUID orgId);

    boolean existsByOrgIdAndPath(UUID orgId, String path);
}
