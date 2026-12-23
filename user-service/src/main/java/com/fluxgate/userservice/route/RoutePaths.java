package com.fluxgate.userservice.route;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.fluxgate.userservice.web.ApiException;

/** A route path is a literal prefix: no encoding, wildcards or relative segments. */
final class RoutePaths {

    private static final Pattern SEGMENTS = Pattern.compile("(/[A-Za-z0-9._~-]+)+");
    private static final Set<String> RESERVED = Set.of("actuator", ".well-known", "internal", "fallback");

    private RoutePaths() {
    }

    static void validate(String path) {
        if (path.contains("..")) {
            throw invalid("must not contain '..'");
        }
        if (path.contains("%") || path.contains("\\")) {
            throw invalid("must not contain encoded characters, encoded slashes or backslashes");
        }
        if (!SEGMENTS.matcher(path).matches()) {
            throw invalid("must look like /orders or /shop/orders, without a trailing slash");
        }
        String[] segments = path.substring(1).split("/");
        for (String segment : segments) {
            if (segment.equals(".")) {
                throw invalid("must not contain '.' segments");
            }
        }
        String first = segments[0].toLowerCase(Locale.ROOT);
        if (RESERVED.contains(first)) {
            throw invalid("must not start with the reserved prefix /" + first);
        }
    }

    private static ApiException invalid(String reason) {
        return ApiException.badRequest("path " + reason);
    }
}
