package com.fluxgate.common.internal;

import java.util.Set;
import java.util.UUID;

/** An enabled route. Methods are HTTP method names. */
public record OrgRoute(UUID id, String path, String targetUrl, Set<String> methods, int rateLimitPerMinute) {
}
