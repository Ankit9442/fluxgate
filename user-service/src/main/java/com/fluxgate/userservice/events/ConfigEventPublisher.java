package com.fluxgate.userservice.events;

import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.fluxgate.common.events.ApiKeyRevoked;
import com.fluxgate.common.events.RoutesChanged;
import com.fluxgate.common.events.Topics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the gateways what to drop from their caches, once the change is committed. Sending happens
 * on a separate thread because Kafka's send can block while the broker is away. A lost event is
 * acceptable: the gateway's cache TTL covers it.
 */
@Component
class ConfigEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ConfigEventPublisher.class);

    private final KafkaTemplate<Object, Object> kafka;
    private final Counter failures;
    /** One thread, so events leave in commit order. */
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1000));

    ConfigEventPublisher(KafkaTemplate<Object, Object> kafka, MeterRegistry metrics) {
        this.kafka = kafka;
        this.failures = metrics.counter("fluxgate.events.publish.failures");
    }

    @TransactionalEventListener
    void routesChanged(RoutesChanged event) {
        send(Topics.ROUTES_CHANGED, event.orgId(), event);
    }

    @TransactionalEventListener
    void apiKeyRevoked(ApiKeyRevoked event) {
        send(Topics.API_KEY_REVOKED, event.orgId(), event);
    }

    private void send(String topic, UUID orgId, Object event) {
        try {
            sender.execute(() -> {
                try {
                    kafka.send(topic, orgId.toString(), event).whenComplete((result, ex) -> {
                        if (ex != null) {
                            failed(topic, ex);
                        }
                    });
                }
                catch (RuntimeException ex) {
                    failed(topic, ex);
                }
            });
        }
        catch (RejectedExecutionException ex) {
            failed(topic, ex);
        }
    }

    private void failed(String topic, Throwable ex) {
        failures.increment();
        log.warn("Could not publish to {}: {}", topic, ex.toString());
    }

    @PreDestroy
    void close() throws InterruptedException {
        sender.shutdown();
        sender.awaitTermination(5, TimeUnit.SECONDS);
    }
}
