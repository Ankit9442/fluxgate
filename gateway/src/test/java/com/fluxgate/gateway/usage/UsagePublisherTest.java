package com.fluxgate.gateway.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import com.fluxgate.common.events.UsageEvent;
import com.fluxgate.gateway.config.GatewayProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import org.springframework.kafka.core.KafkaTemplate;

class UsagePublisherTest {

    @Test
    void neverWaitsForKafkaAndCountsWhatItDrops() throws Exception {
        var sending = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        KafkaTemplate<Object, Object> kafka = mock();
        when(kafka.send(any(), any(), any())).thenAnswer(call -> {
            sending.countDown();
            release.await();
            return CompletableFuture.failedFuture(new IllegalStateException("no broker"));
        });
        var properties = mock(GatewayProperties.class);
        when(properties.usageBuffer()).thenReturn(2);
        var metrics = new SimpleMeterRegistry();
        var publisher = new UsagePublisher(kafka, properties, metrics);
        publisher.start();

        publisher.publish(event());
        sending.await();
        long start = System.nanoTime();
        // Two fit in the buffer while the sender is stuck; the other three are dropped
        for (int i = 0; i < 5; i++) {
            publisher.publish(event());
        }

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(500));
        assertThat(metrics.counter(UsagePublisher.DROPPED, "reason", "buffer_full").count()).isEqualTo(3);
        release.countDown();
        publisher.stop();
        assertThat(metrics.counter(UsagePublisher.DROPPED, "reason", "send_failed").count()).isEqualTo(3);
    }

    private static UsageEvent event() {
        return new UsageEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "GET",
                200, 1, Instant.now());
    }
}
