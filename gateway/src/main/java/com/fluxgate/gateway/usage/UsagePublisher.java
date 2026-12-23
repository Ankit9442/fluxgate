package com.fluxgate.gateway.usage;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import com.fluxgate.common.events.Topics;
import com.fluxgate.common.events.UsageEvent;
import com.fluxgate.gateway.config.GatewayProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Sends usage events without ever making a request wait: {@link #publish} only offers to a bounded
 * queue, and one thread does the sending, which can block while Kafka is away. Events that do not fit
 * or cannot be delivered are lost and counted.
 */
@Component
class UsagePublisher implements SmartLifecycle {

    static final String DROPPED = "fluxgate.usage.dropped";

    private static final Logger log = LoggerFactory.getLogger(UsagePublisher.class);
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);
    private static final long REPORT_EVERY = Duration.ofMinutes(1).toNanos();

    private final KafkaTemplate<Object, Object> kafka;
    private final BlockingQueue<UsageEvent> queue;
    private final Counter bufferFull;
    private final Counter sendFailed;
    private volatile boolean running;
    private Thread sender;

    UsagePublisher(KafkaTemplate<Object, Object> kafka, GatewayProperties properties, MeterRegistry metrics) {
        this.kafka = kafka;
        this.queue = new ArrayBlockingQueue<>(properties.usageBuffer());
        this.bufferFull = metrics.counter(DROPPED, "reason", "buffer_full");
        this.sendFailed = metrics.counter(DROPPED, "reason", "send_failed");
    }

    /** Never blocks. */
    void publish(UsageEvent event) {
        if (!queue.offer(event)) {
            bufferFull.increment();
        }
    }

    @Override
    public synchronized void start() {
        running = true;
        sender = Thread.ofPlatform().daemon().name("usage-sender").start(this::run);
    }

    @Override
    public synchronized void stop() {
        running = false;
        try {
            sender.join(SHUTDOWN_WAIT);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (!queue.isEmpty()) {
            log.warn("Shutting down with {} usage events unsent", queue.size());
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Stops after the web server, which has a higher phase, and before the Kafka producer. */
    @Override
    public int getPhase() {
        return 0;
    }

    private void run() {
        double reported = 0;
        long reportAt = System.nanoTime() + REPORT_EVERY;
        try {
            while (running || !queue.isEmpty()) {
                var event = queue.poll(200, TimeUnit.MILLISECONDS);
                if (event != null) {
                    send(event);
                }
                if (System.nanoTime() - reportAt >= 0) {
                    double dropped = bufferFull.count() + sendFailed.count();
                    if (dropped > reported) {
                        log.warn("Dropped {} usage events since the last report", (long) (dropped - reported));
                        reported = dropped;
                    }
                    reportAt = System.nanoTime() + REPORT_EVERY;
                }
            }
            kafka.flush();
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void send(UsageEvent event) {
        try {
            kafka.send(Topics.USAGE, event.orgId().toString(), event).whenComplete((result, ex) -> {
                if (ex != null) {
                    sendFailed.increment();
                }
            });
        }
        catch (RuntimeException ex) {
            sendFailed.increment();
        }
    }
}
