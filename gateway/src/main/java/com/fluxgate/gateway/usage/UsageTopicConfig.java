package com.fluxgate.gateway.usage;

import java.time.Duration;

import com.fluxgate.common.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** The gateway publishes usage events, so it creates their topic. */
@Configuration
class UsageTopicConfig {

    @Bean
    NewTopic usageTopic() {
        return TopicBuilder.name(Topics.USAGE)
                .partitions(3)
                .config(TopicConfig.RETENTION_MS_CONFIG, Long.toString(Duration.ofDays(7).toMillis()))
                .build();
    }
}
