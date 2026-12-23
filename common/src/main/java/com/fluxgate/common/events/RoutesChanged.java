package com.fluxgate.common.events;

import java.util.UUID;

/** Some route of this organization was created, changed or deleted. */
public record RoutesChanged(UUID orgId) {
}
