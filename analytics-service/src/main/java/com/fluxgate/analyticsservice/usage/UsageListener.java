package com.fluxgate.analyticsservice.usage;

import java.util.ArrayList;
import java.util.List;

import com.fluxgate.common.events.Topics;
import com.fluxgate.common.events.UsageEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.stereotype.Component;

/**
 * Counts a batch in one transaction. When a record is at fault, everything before it is counted and
 * the exception names it, so that only that record is retried or dead-lettered.
 */
@Component
class UsageListener {

    private final UsageEventReader reader;
    private final UsageStore store;

    UsageListener(UsageEventReader reader, UsageStore store) {
        this.reader = reader;
        this.store = store;
    }

    @KafkaListener(topics = Topics.USAGE)
    void consume(List<ConsumerRecord<String, byte[]>> records) {
        var events = new ArrayList<UsageEvent>(records.size());
        for (int i = 0; i < records.size(); i++) {
            try {
                events.add(reader.read(records.get(i).value()));
            }
            catch (InvalidUsageEventException ex) {
                record(events);
                throw new BatchListenerFailedException(ex.getMessage(), ex, i);
            }
        }
        record(events);
    }

    private void record(List<UsageEvent> events) {
        try {
            store.record(events);
        }
        catch (RuntimeException ex) {
            if (Failures.isTemporary(ex)) {
                throw ex;
            }
            findCulprit(events);
        }
    }

    /** The database refused the batch: count one at a time to learn which record it was. */
    private void findCulprit(List<UsageEvent> events) {
        // Events are the first records of the batch, so the positions are the same
        for (int i = 0; i < events.size(); i++) {
            try {
                store.record(List.of(events.get(i)));
            }
            catch (RuntimeException ex) {
                if (Failures.isTemporary(ex)) {
                    throw ex;
                }
                throw new BatchListenerFailedException("The database refused this event", ex, i);
            }
        }
    }
}
