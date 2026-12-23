package com.fluxgate.analyticsservice.usage;

import java.time.Duration;

import com.fluxgate.common.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class KafkaConfig {

    private static final int PARTITIONS = 3;

    @Bean
    NewTopic usageTopic() {
        return topic(Topics.USAGE, Duration.ofDays(7));
    }

    @Bean
    NewTopic usageDeadLetterTopic() {
        return topic(Topics.USAGE_DEAD_LETTER, Duration.ofDays(14));
    }

    /**
     * A record at fault is tried three times, or once if it is invalid, then dead-lettered. Any other
     * failure retries the batch without end. Offsets are not committed past a record that could not
     * be written to the dead-letter topic.
     */
    @Bean
    DefaultErrorHandler usageErrorHandler(KafkaOperations<Object, Object> kafka) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, error) -> new TopicPartition(Topics.USAGE_DEAD_LETTER, record.partition()));
        var untilItWorks = new ExponentialBackOff(1000, 2);
        untilItWorks.setMaxInterval(30_000);
        var handler = new DefaultErrorHandler(recoverer, untilItWorks);
        // Spring Kafka asks this for whole-batch failures too; null means the endless default
        handler.setBackOffFunction((record, error) -> namesARecord(error) ? new FixedBackOff(500, 2) : null);
        handler.addNotRetryableExceptions(InvalidUsageEventException.class);
        return handler;
    }

    private static boolean namesARecord(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof BatchListenerFailedException) {
                return true;
            }
        }
        return false;
    }

    private static NewTopic topic(String name, Duration retention) {
        return TopicBuilder.name(name)
                .partitions(PARTITIONS)
                .config(TopicConfig.RETENTION_MS_CONFIG, Long.toString(retention.toMillis()))
                .build();
    }
}
