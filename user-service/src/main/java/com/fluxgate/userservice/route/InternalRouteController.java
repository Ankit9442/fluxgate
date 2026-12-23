package com.fluxgate.userservice.route;

import java.util.UUID;

import com.fluxgate.common.internal.InternalApi;
import com.fluxgate.common.internal.OrgRoutes;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** For the gateway only; SecurityConfig requires the service credential. */
@RestController
class InternalRouteController {

    private final RouteService routes;

    InternalRouteController(RouteService routes) {
        this.routes = routes;
    }

    @GetMapping(InternalApi.ORG_ROUTES_PATH)
    OrgRoutes routes(@PathVariable UUID orgId) {
        return routes.enabledRoutes(orgId);
    }
}
