package com.fluxgate.userservice.ssrf;

import java.net.InetAddress;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class SsrfConfig {

    @Bean
    HostResolver hostResolver() {
        return InetAddress::getAllByName;
    }

    @Bean
    TargetUrlValidator targetUrlValidator(HostResolver resolver,
            @Value("${fluxgate.ssrf.allowed-hosts}") Set<String> allowedHosts) {
        return new TargetUrlValidator(resolver, allowedHosts);
    }
}
