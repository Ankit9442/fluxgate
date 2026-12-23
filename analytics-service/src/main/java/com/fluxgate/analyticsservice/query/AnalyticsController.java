package com.fluxgate.analyticsservice.query;

import java.time.Instant;
import java.util.UUID;

import com.fluxgate.analyticsservice.security.Caller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The organization always comes from the token. */
@RestController
@RequestMapping("/api/analytics")
class AnalyticsController {

    private final AnalyticsService analytics;

    AnalyticsController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/summary")
    AnalyticsDtos.Summary summary(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
        return analytics.summary(Caller.of(jwt).orgId(), from, to);
    }

    @GetMapping("/routes/{routeId}")
    AnalyticsDtos.Route route(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID routeId,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
        return analytics.route(Caller.of(jwt).orgId(), routeId, from, to);
    }

    @GetMapping("/timeseries")
    AnalyticsDtos.Timeseries timeseries(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID routeId,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String interval) {
        return analytics.timeseries(Caller.of(jwt).orgId(), routeId, from, to, interval);
    }
}
