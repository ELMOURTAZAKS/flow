package com.ticketflow.booking_service.kafka;

import com.ticketflow.booking_service.repositorys.BookingOutboxRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "booking.kafka.publisher.enabled", havingValue = "true")
public class OutboxPublisher {
    private final OutboxStore store;
    private final KafkaTemplate<String, byte[]> kafka;
    private final KafkaSettings settings;
    private final BookingOutboxRepository events;
    private final MeterRegistry metrics;
    private final Clock clock;

    @PostConstruct
    void metrics() {
        Gauge.builder("booking.outbox.pending", events, BookingOutboxRepository::countByPublishedAtIsNull).register(metrics);
        Gauge.builder("booking.outbox.oldest.age", events, repository -> repository.oldestPending()
                .map(time -> Math.max(0, Duration.between(time, clock.instant()).toSeconds())).orElse(0L)).register(metrics);
    }

    @Scheduled(scheduler = "outboxScheduler", fixedDelayString = "${booking.kafka.recovery-delay-ms:5000}",
            initialDelayString = "${booking.kafka.recovery-delay-ms:5000}")
    public void publishDue() {
        for (String id : store.due()) {
            try { publish(id); }
            catch (RuntimeException failure) {
                log.warn("Outbox recovery could not finish: eventId={}, failureType={}", id, failure.getClass().getSimpleName());
            }
        }
    }

    public void publish(String id) {
        var publication = store.acquire(id);
        if (publication == null) return;
        try {
            var result = kafka.send(settings.topic(publication.type()), publication.reference(),
                    publication.payload().getBytes(StandardCharsets.UTF_8))
                    .get(settings.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            var metadata = result.getRecordMetadata();
            store.published(publication, metadata.topic(), metadata.partition(), metadata.offset());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.retry(publication, "InterruptedException");
        } catch (Exception failure) {
            // A lost acknowledgement is uncertain; replay retains the original event ID.
            store.retry(publication, failure.getClass().getSimpleName());
        }
    }
}
