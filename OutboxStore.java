package com.ticketflow.booking_service.kafka;

import com.ticketflow.booking_service.entities.BookingOutbox;
import com.ticketflow.booking_service.repositorys.BookingOutboxRepository;
import io.github.resilience4j.core.IntervalFunction;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "booking.kafka.publisher.enabled", havingValue = "true")
public class OutboxStore {
    private static final IntervalFunction BACKOFF = IntervalFunction.ofExponentialBackoff(1000L, 2.0, 40000L);
    private final BookingOutboxRepository events;
    private final KafkaSettings settings;
    private final Clock clock;

    @Transactional(readOnly = true, timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public List<String> due() { return events.due(clock.instant(), PageRequest.of(0, settings.batchSize())); }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public Publication acquire(String id) {
        var row = events.lockById(id).orElseThrow();
        if (events.unpublishedBefore(row.getBookingReference(), row.getPublicationOrder()) != 0
                || !row.acquire(clock.instant(), settings.leaseDuration())) return null;
        return new Publication(row.getEventId(), row.getBookingReference(), row.getEventType(), row.getPayloadJson(), row.getLeaseToken());
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public boolean published(Publication publication, String topic, int partition, long offset) {
        var row = events.lockById(publication.id()).orElseThrow();
        if (!row.ownsLease(publication.token(), clock.instant())) return false;
        row.published(clock.instant(), topic, partition, offset);
        return true;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public void retry(Publication publication, String failure) {
        var row = events.lockById(publication.id()).orElseThrow();
        if (!row.ownsLease(publication.token(), clock.instant())) return;
        long delay = IntervalFunction.ofRandomized(BACKOFF.apply(row.getAttempts()), 0.5).apply(1);
        row.retry(clock.instant(), Duration.ofMillis(delay), failure);
        log.warn("Outbox publication pending: eventId={}, attempts={}, nextAttemptAt={}, failureType={}",
                row.getEventId(), row.getAttempts(), row.getNextAttemptAt(), failure);
    }

    public record Publication(String id, String reference, String type, String payload, String token) {}
}
