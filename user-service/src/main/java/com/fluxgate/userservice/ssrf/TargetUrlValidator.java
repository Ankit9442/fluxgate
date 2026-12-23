package com.fluxgate.userservice.ssrf;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.fluxgate.ssrfguard.PublicAddresses;
import com.fluxgate.userservice.web.ApiException;

/**
 * Rejects route targets that point inside the network. This runs when a route is saved; DNS can
 * change afterwards, so the gateway must check again when it connects.
 */
public class TargetUrlValidator {

    private static final Pattern NUMERIC_LABEL = Pattern.compile("0x[0-9a-f]*|[0-9]+");
    private static final String OCTET = "(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])";
    private static final Pattern DOTTED_QUAD = Pattern.compile("(" + OCTET + "\\.){3}" + OCTET);

    private final HostResolver resolver;
    private final Set<String> allowedHosts;

    public TargetUrlValidator(HostResolver resolver, Set<String> allowedHosts) {
        this.resolver = resolver;
        this.allowedHosts = allowedHosts.stream()
                .map(host -> host.strip().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public void validate(String targetUrl) {
        URI uri;
        try {
            uri = new URI(targetUrl);
        }
        catch (URISyntaxException ex) {
            throw invalid("is not a valid URL");
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
            throw invalid("must use http or https");
        }
        if (uri.getHost() == null) {
            throw invalid("must have a valid host");
        }
        if (uri.getRawUserInfo() != null) {
            throw invalid("must not contain a username or password");
        }
        if (uri.getRawFragment() != null) {
            throw invalid("must not contain a fragment");
        }
        if (uri.getPort() == 0 || uri.getPort() > 65535) {
            throw invalid("has an invalid port");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (allowedHosts.contains(host)) {
            return;
        }
        InetAddress[] addresses = addressesOf(host);
        if (addresses.length == 0) {
            throw invalid("host could not be resolved");
        }
        // Every address must be public: the client may connect to any of them
        for (InetAddress address : addresses) {
            if (!PublicAddresses.isPublic(address)) {
                throw invalid("must resolve only to public addresses");
            }
        }
    }

    private InetAddress[] addressesOf(String host) {
        try {
            if (host.startsWith("[")) {
                if (host.contains("%")) {
                    throw invalid("must not contain an IPv6 zone");
                }
                // A literal address: parsed without a DNS lookup
                return new InetAddress[] { InetAddress.getByName(host.substring(1, host.length() - 1)) };
            }
            String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
            String lastLabel = name.substring(name.lastIndexOf('.') + 1);
            if (NUMERIC_LABEL.matcher(lastLabel).matches()) {
                // Octal, hex and short forms are read differently by different HTTP clients
                if (!DOTTED_QUAD.matcher(name).matches()) {
                    throw invalid("has an ambiguous numeric host");
                }
                return new InetAddress[] { InetAddress.getByName(name) };
            }
            return resolver.resolve(host);
        }
        catch (UnknownHostException ex) {
            throw invalid("host could not be resolved");
        }
    }

    private static ApiException invalid(String reason) {
        return ApiException.badRequest("targetUrl " + reason);
    }
}
