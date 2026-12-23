package com.fluxgate.userservice.ssrf;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** DNS lookup, replaceable so tests never touch real DNS. */
@FunctionalInterface
public interface HostResolver {

    InetAddress[] resolve(String host) throws UnknownHostException;
}
