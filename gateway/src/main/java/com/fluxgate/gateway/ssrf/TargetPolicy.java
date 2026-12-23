package com.fluxgate.gateway.ssrf;

import java.net.InetAddress;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.fluxgate.ssrfguard.PublicAddresses;

class TargetPolicy {

    private final Set<String> allowedHosts;

    TargetPolicy(Set<String> allowedHosts) {
        this.allowedHosts = allowedHosts.stream()
                .map(host -> host.strip().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    boolean permits(String host, InetAddress address) {
        return allowedHosts.contains(host.toLowerCase(Locale.ROOT)) || PublicAddresses.isPublic(address);
    }
}
