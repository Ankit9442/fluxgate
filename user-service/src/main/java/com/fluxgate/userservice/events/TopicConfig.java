package com.fluxgate.userservice.events;

import com.fluxgate.common.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** user-service publishes these topics, so it creates them. */
@Configuration
class TopicConfig {

    @Bean
    NewTopic routesChangedTopic() {
        return TopicBuilder.name(Topics.ROUTES_CHANGED).partitions(1).build();
    }

    @Bean
    NewTopic apiKeyRevokedTopic() {
        return TopicBuilder.name(Topics.API_KEY_REVOKED).partitions(1).build();
    }
}
