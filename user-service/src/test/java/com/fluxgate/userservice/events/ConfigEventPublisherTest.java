package com.fluxgate.userservice.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import com.fluxgate.common.events.RoutesChanged;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import org.springframework.kafka.core.KafkaTemplate;

class ConfigEventPublisherTest {

    @Test
    @SuppressWarnings("unchecked")
    void anUnreachableBrokerNeitherBlocksNorFailsTheCaller() throws Exception {
        KafkaTemplate<Object, Object> kafka = mock(KafkaTemplate.class);
        var release = new CountDownLatch(1);
        when(kafka.send(any(), any(), any())).thenAnswer(invocation -> {
            release.await();
            throw new IllegalStateException("broker unavailable");
        });
        var metrics = new SimpleMeterRegistry();
        var publisher = new ConfigEventPublisher(kafka, metrics);

        long started = System.nanoTime();
        publisher.routesChanged(new RoutesChanged(UUID.randomUUID()));

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
        release.countDown();
        publisher.close();
        assertThat(metrics.counter("fluxgate.events.publish.failures").count()).isEqualTo(1);
    }
}
