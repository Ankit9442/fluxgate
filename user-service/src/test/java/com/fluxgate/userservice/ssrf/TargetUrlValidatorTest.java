package com.fluxgate.userservice.ssrf;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Set;

import com.fluxgate.userservice.web.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TargetUrlValidatorTest {

    /** A fake DNS: names encode the addresses they resolve to, and nothing leaves the JVM. */
    private static InetAddress[] resolve(String host) throws UnknownHostException {
        String[] records = switch (host) {
            case "public.test" -> new String[] { "93.184.215.14", "2606:2800:21f:cb07:6820:80da:af6b:8b2c" };
            case "private.test" -> new String[] { "192.168.1.10" };
            case "loopback.test" -> new String[] { "127.0.0.1" };
            case "metadata.test" -> new String[] { "169.254.169.254" };
            case "mixed.test" -> new String[] { "93.184.215.14", "10.1.2.3" };
            case "v6local.test" -> new String[] { "93.184.215.14", "fd00:ec2::254" };
            case "mapped.test" -> new String[] { "::ffff:10.0.0.1" };
            case "empty.test" -> new String[0];
            default -> throw new UnknownHostException(host);
        };
        var addresses = new InetAddress[records.length];
        for (int i = 0; i < records.length; i++) {
            addresses[i] = InetAddress.getByName(records[i]);
        }
        return addresses;
    }

    private final TargetUrlValidator validator = new TargetUrlValidator(TargetUrlValidatorTest::resolve,
            Set.of("LocalHost", ""));

    @ParameterizedTest
    @ValueSource(strings = { "https://public.test/v1?x=1", "http://public.test:8080", "http://93.184.215.14",
            "http://[2606:4700:4700::1111]/", "http://localhost:9000" })
    void acceptsPublicAndAllowListedTargets(String url) {
        assertThatCode(() -> validator.validate(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://private.test", "http://loopback.test", "http://metadata.test",
            "http://mixed.test", "http://v6local.test", "http://mapped.test", "http://empty.test",
            "http://missing.test", "http://127.0.0.1", "http://127.0.0.2:8080", "http://0.0.0.0",
            "http://10.0.0.1", "http://172.16.0.1", "http://172.31.255.255", "http://100.100.100.200",
            "http://168.63.129.16", "http://224.0.0.1", "http://255.255.255.255", "http://[::1]",
            "http://[::]", "http://[fe80::1]", "http://[fc00::1]", "http://[::ffff:127.0.0.1]",
            "http://[64:ff9b::a00:1]", "http://[2002:7f00:1::]", "http://[2001:db8::1]" })
    void rejectsNonPublicTargets(String url) {
        assertThatThrownBy(() -> validator.validate(url)).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "ftp://public.test", "file:///etc/passwd", "public.test", "//public.test",
            "http://", "http://user:secret@public.test", "http://public.test#x", "http://public.test:0",
            "http://public.test:99999", "http://bad host", "http://2130706433", "http://0x7f.0.0.1",
            "http://0177.0.0.1", "http://127.1", "http://999.1.1.1", "http://public.test\\@loopback.test" })
    void rejectsMalformedAndAmbiguousUrls(String url) {
        assertThatThrownBy(() -> validator.validate(url)).isInstanceOf(ApiException.class);
    }

    @Test
    void theAllowListMatchesExactHostsOnly() {
        assertThatThrownBy(() -> validator.validate("http://localhost.test")).isInstanceOf(ApiException.class);
    }
}
