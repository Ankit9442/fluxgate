package com.fluxgate.gateway.ssrf;

import java.net.InetAddress;

import com.fluxgate.gateway.config.GatewayProperties;

import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Applies to the client that calls route targets, not to the one that calls user-service. */
@Configuration
class SsrfConfig {

    @Bean
    HostResolver hostResolver() {
        return InetAddress::getAllByName;
    }

    @Bean
    HttpClientCustomizer ssrfGuard(HostResolver resolver, GatewayProperties properties) {
        var policy = new TargetPolicy(properties.allowedHosts());
        var resolvers = new GuardedResolverGroup(resolver, policy);
        return client -> client.resolver(resolvers)
                .followRedirect(false)
                // A silent resend could run a request twice
                .disableRetry(true)
                .doOnChannelInit((observer, channel, remote) -> channel.pipeline()
                        .addFirst("fluxgate.ssrf", new ConnectGuard(policy)));
    }
}
