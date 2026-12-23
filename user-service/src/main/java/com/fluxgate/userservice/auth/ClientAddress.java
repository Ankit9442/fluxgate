package com.fluxgate.userservice.auth;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;

import io.netty.handler.ipfilter.IpFilterRuleType;
import io.netty.handler.ipfilter.IpSubnetFilterRule;
import io.netty.util.NetUtil;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The address limits are counted against. It is the connection's address, unless that belongs to a
 * trusted proxy: then it is the single address the proxy put in X-Forwarded-For. The proxy must
 * overwrite that header. Nobody is trusted by default.
 */
@Component
class ClientAddress {

    private final List<IpSubnetFilterRule> trusted;

    ClientAddress(@Value("${fluxgate.trusted-proxy}") String trustedProxies) {
        this.trusted = Arrays.stream(trustedProxies.split(","))
                .map(String::strip)
                .filter(entry -> !entry.isEmpty())
                .map(ClientAddress::rule)
                .toList();
    }

    String of(InetAddress peer, List<String> forwardedFor) {
        var remote = new InetSocketAddress(peer, 0);
        if (forwardedFor.size() == 1 && trusted.stream().anyMatch(rule -> rule.matches(remote))) {
            InetAddress client = parse(forwardedFor.getFirst().strip());
            if (client != null) {
                return client.getHostAddress();
            }
        }
        return peer.getHostAddress();
    }

    /** An IP address or a CIDR block. Names are refused: they would need a DNS lookup. */
    private static IpSubnetFilterRule rule(String entry) {
        String[] parts = entry.split("/", 2);
        InetAddress address = parse(parts[0]);
        if (address == null) {
            throw new IllegalStateException("TRUSTED_PROXY is not an IP address or CIDR block: " + entry);
        }
        int bits = address.getAddress().length * 8;
        int prefix = parts.length == 1 ? bits : Integer.parseInt(parts[1]);
        return new IpSubnetFilterRule(address, prefix, IpFilterRuleType.ACCEPT);
    }

    /** Null if the text is not an IP address literal. */
    private static InetAddress parse(String text) {
        return NetUtil.createInetAddressFromIpAddressString(text);
    }
}
