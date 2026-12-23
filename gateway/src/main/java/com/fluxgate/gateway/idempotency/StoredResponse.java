package com.fluxgate.gateway.idempotency;

import java.util.List;
import java.util.Map;

record StoredResponse(int status, Map<String, List<String>> headers, byte[] body) {
}
