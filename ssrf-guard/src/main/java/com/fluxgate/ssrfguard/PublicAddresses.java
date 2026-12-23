package com.fluxgate.ssrfguard;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.stream.Stream;

/** Which IP addresses a route target may use. Shared by user-service (on save) and gateway (on connect). */
public final class PublicAddresses {

    private static final List<Range> BLOCKED_V4 = ranges(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12",
            "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16", "198.18.0.0/15",
            "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
            // Azure's platform address is publicly numbered but internal
            "168.63.129.16/32");

    /** Loopback, unique local, link-local, multicast and NAT64 are all outside this block. */
    private static final Range GLOBAL_V6 = Range.parse("2000::/3");

    private static final List<Range> BLOCKED_V6 = ranges(
            "2001::/23", "2001:db8::/32", "2002::/16", "3fff::/20");

    private PublicAddresses() {
    }

    public static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return BLOCKED_V4.stream().noneMatch(range -> range.contains(bytes));
        }
        return GLOBAL_V6.contains(bytes) && BLOCKED_V6.stream().noneMatch(range -> range.contains(bytes));
    }

    private static List<Range> ranges(String... cidrs) {
        return Stream.of(cidrs).map(Range::parse).toList();
    }

    private record Range(byte[] network, int prefix) {

        static Range parse(String cidr) {
            String[] parts = cidr.split("/");
            try {
                return new Range(InetAddress.getByName(parts[0]).getAddress(), Integer.parseInt(parts[1]));
            }
            catch (UnknownHostException ex) {
                throw new IllegalStateException(ex);
            }
        }

        boolean contains(byte[] address) {
            if (address.length != network.length) {
                return false;
            }
            for (int bit = 0; bit < prefix; bit++) {
                int mask = 0x80 >>> (bit % 8);
                if ((address[bit / 8] & mask) != (network[bit / 8] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }
}
