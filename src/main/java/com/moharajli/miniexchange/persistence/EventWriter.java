package com.moharajli.miniexchange.persistence;

import com.moharajli.miniexchange.common.Validation;
import com.moharajli.miniexchange.engine.EventRecorder;
import com.moharajli.miniexchange.engine.OrderEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Saves events in the background, one by one and in order, on a single thread.
 * While the database is down it retries the same event with a growing delay.
 * When the queue is full, {@link #record} blocks until there is space.
 */
public final class EventWriter implements EventRecorder, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(EventWriter.class);
    private static final long POLL_MILLIS = 50;

    private final EventRepository repository;
    private final BlockingQueue<OrderEvent> queue;
    private final Duration initialBackoff;
    private final Duration maxBackoff;
    private final Thread thread;
    private volatile boolean running = true;

    public EventWriter(EventRepository repository, int capacity, Duration initialBackoff, Duration maxBackoff) {
        Validation.requireNotNull(repository, "Event repository");
        Validation.requirePositive(capacity, "Queue capacity");
        Validation.requireNotNull(initialBackoff, "Initial backoff");
        Validation.requireNotNull(maxBackoff, "Max backoff");
        Validation.requirePositive(initialBackoff.toMillis(), "Initial backoff in ms");
        Validation.requireTrue(maxBackoff.compareTo(initialBackoff) >= 0, "Max backoff must not be below initial backoff");
        this.repository = repository;
        this.queue = new ArrayBlockingQueue<>(capacity);
        this.initialBackoff = initialBackoff;
        this.maxBackoff = maxBackoff;
        this.thread = new Thread(this::processQueue, "event-writer");
    }

    public void start() {
        thread.start();
    }

    @Override
    public void record(List<OrderEvent> events) {
        Validation.requireNotNull(events, "Events");
        for (OrderEvent event : events) {
            if (!running) {
                throw new IllegalStateException("Event writer is closed");
            }
            try {
                queue.put(event);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while recording an event", e);
            }
        }
    }

    @Override
    public void close() {
        running = false;
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void processQueue() {
        try {
            while (running || !queue.isEmpty()) {
                OrderEvent event = queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS);
                if (event != null) {
                    saveWithRetry(event);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void saveWithRetry(OrderEvent event) throws InterruptedException {
        Duration delay = initialBackoff;
        while (true) {
            try {
                repository.save(event);
                return;
            } catch (RepositoryException e) {
                if (!e.retryable()) {
                    LOG.error("Event rejected by the database, skipped: {}", event, e);
                    return;
                }
                if (!running) {
                    LOG.error("Event not saved (shutting down): {}", event);
                    return;
                }
                LOG.warn("Could not save event, retrying in {} ms: {}", delay.toMillis(), e.getMessage());
                Thread.sleep(delay.toMillis());
                delay = nextDelay(delay);
            }
        }
    }

    private Duration nextDelay(Duration delay) {
        Duration doubled = delay.multipliedBy(2);
        return doubled.compareTo(maxBackoff) > 0 ? maxBackoff : doubled;
    }
}
