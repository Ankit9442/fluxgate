package com.fluxgate.gateway.ssrf;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Blocking DNS lookup, replaceable so tests never touch real DNS. */
@FunctionalInterface
public interface HostResolver {

    InetAddress[] resolve(String host) throws UnknownHostException;
}
