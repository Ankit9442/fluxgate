package com.fluxgate.userservice.route;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.security.Caller;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/routes")
class RouteController {

    private final RouteService routes;

    RouteController(RouteService routes) {
        this.routes = routes;
    }

    @GetMapping
    List<RouteDtos.RouteView> list(@AuthenticationPrincipal Jwt jwt) {
        return routes.list(Caller.of(jwt).orgId());
    }

    @GetMapping("/{id}")
    RouteDtos.RouteView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return routes.get(Caller.of(jwt).orgId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RouteDtos.RouteView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RouteDtos.CreateRoute request) {
        return routes.create(Caller.of(jwt).orgId(), request);
    }

    @PutMapping("/{id}")
    RouteDtos.RouteView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Valid @RequestBody RouteDtos.UpdateRoute request) {
        return routes.update(Caller.of(jwt).orgId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        routes.delete(Caller.of(jwt).orgId(), id);
    }
}
