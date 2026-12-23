package com.fluxgate.common.internal;

import java.util.List;

/** All enabled routes of one organization. */
public record OrgRoutes(List<OrgRoute> routes) {
}
