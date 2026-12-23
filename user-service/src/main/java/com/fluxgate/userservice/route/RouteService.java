package com.fluxgate.userservice.route;

import java.util.List;
import java.util.UUID;

import com.fluxgate.userservice.ssrf.TargetUrlValidator;
import com.fluxgate.userservice.web.ApiException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** URL validation does DNS lookups, so it runs before any transaction starts. */
@Service
public class RouteService {

    private final RouteRepository routes;
    private final TargetUrlValidator targetUrls;
    private final TransactionTemplate transaction;

    RouteService(RouteRepository routes, TargetUrlValidator targetUrls, TransactionTemplate transaction) {
        this.routes = routes;
        this.targetUrls = targetUrls;
        this.transaction = transaction;
    }

    public List<RouteDtos.RouteView> list(UUID orgId) {
        return routes.findByOrgIdOrderByPath(orgId).stream().map(RouteDtos.RouteView::from).toList();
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
            return RouteDtos.RouteView.from(routes.saveAndFlush(route));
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
            return RouteDtos.RouteView.from(route);
        });
    }

    public void delete(UUID orgId, UUID id) {
        transaction.executeWithoutResult(status -> routes.delete(find(orgId, id)));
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
