package com.fluxgate.userservice.config;

import java.util.List;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Stops startup, before anything connects or listens, if a required secret is empty or blank. */
@Configuration(proxyBeanMethods = false)
class RequiredSecrets {

    private static final List<String> NAMES = List.of("JWT_PRIVATE_KEY", "FLUXGATE_INTERNAL_TOKEN", "FLUXGATE_ANALYTICS_TOKEN", "POSTGRES_PASSWORD");

    @Bean
    static BeanFactoryPostProcessor requiredSecretsCheck(Environment environment) {
        return beanFactory -> NAMES.forEach(name -> {
            String value = environment.getProperty(name);
            if (value == null || value.isBlank()) {
                throw new IllegalStateException("Required secret " + name + " is not set, empty or blank");
            }
        });
    }
}
