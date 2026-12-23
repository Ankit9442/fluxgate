package com.fluxgate.userservice.route;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import com.fluxgate.common.events.RoutesChanged;
import com.fluxgate.common.internal.OrgRoute;
import com.fluxgate.common.internal.OrgRoutes;
import com.fluxgate.userservice.ssrf.TargetUrlValidator;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** URL validation does DNS lookups, so it runs before any transaction starts. */
@Service
public class RouteService {

    private final RouteRepository routes;
    private final TargetUrlValidator targetUrls;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;

    RouteService(RouteRepository routes, TargetUrlValidator targetUrls, TransactionTemplate transaction,
            ApplicationEventPublisher events) {
        this.events = events;
        this.routes = routes;
        this.targetUrls = targetUrls;
        this.transaction = transaction;
    }

    public List<RouteDtos.RouteView> list(UUID orgId) {
        return routes.findByOrgIdOrderByPath(orgId).stream().map(RouteDtos.RouteView::from).toList();
    }

    /** What the gateway serves for one organization. */
    public OrgRoutes enabledRoutes(UUID orgId) {
        return new OrgRoutes(routes.findByOrgIdOrderByPath(orgId).stream()
                .filter(Route::isEnabled)
                .map(route -> new OrgRoute(route.getId(), route.getPath(), route.getTargetUrl(),
                        route.getMethods().stream().map(Enum::name).collect(Collectors.toSet()),
                        route.getRateLimitPerMinute()))
                .toList());
    }

    public RouteDtos.RouteView get(UUID orgId, UUID id) {
        return RouteDtos.RouteView.from(find(orgId, id));
    }

    public RouteDtos.RouteView create(UUID orgId, RouteDtos.CreateRoute request) {
        RoutePaths.validate(request.path());
        targetUrls.validate(request.targetUrl());
        return transaction.execute(status -> {
            requireFreePath(orgId, request.path());
            var route = new Route(orgId);
            route.change(request.path(), request.targetUrl(), request.methods(), request.rateLimitPerMinute(),
                    request.enabled() == null || request.enabled());
            var saved = routes.saveAndFlush(route);
            events.publishEvent(new RoutesChanged(orgId));
            return RouteDtos.RouteView.from(saved);
        });
    }

    public RouteDtos.RouteView update(UUID orgId, UUID id, RouteDtos.UpdateRoute request) {
        RoutePaths.validate(request.path());
        targetUrls.validate(request.targetUrl());
        return transaction.execute(status -> {
            var route = find(orgId, id);
            // @Version covers writers that pass this check at the same moment
            if (!route.getVersion().equals(request.version())) {
                throw ApiException.conflict("Route was changed by someone else; reload it and try again");
            }
            if (!route.getPath().equals(request.path())) {
                requireFreePath(orgId, request.path());
            }
            route.change(request.path(), request.targetUrl(), request.methods(), request.rateLimitPerMinute(),
                    request.enabled());
            routes.flush();
            events.publishEvent(new RoutesChanged(orgId));
            return RouteDtos.RouteView.from(route);
        });
    }

    public void delete(UUID orgId, UUID id) {
        transaction.executeWithoutResult(status -> {
            routes.delete(find(orgId, id));
            events.publishEvent(new RoutesChanged(orgId));
        });
    }

    private Route find(UUID orgId, UUID id) {
        return routes.findByIdAndOrgId(id, orgId).orElseThrow(() -> ApiException.notFound("Route"));
    }

    private void requireFreePath(UUID orgId, String path) {
        if (routes.existsByOrgIdAndPath(orgId, path)) {
            throw ApiException.conflict("A route with this path already exists");
        }
    }
}
