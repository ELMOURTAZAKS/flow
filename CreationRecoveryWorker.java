package com.ticketflow.booking_service.creation;

import lombok.RequiredArgsConstructor;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Gauge;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("${booking.creation.enabled:false} or ${booking.kafka.payments.enabled:false}")
public class CreationRecoveryWorker {
    private final CreationStore store;
    private final BookingCreationService creation;
    private final MeterRegistry metrics;

    @PostConstruct
    void registerMetrics() {
        Gauge.builder("booking.creation.release.pending", store, CreationStore::pendingReleases)
                .description("Durable unresolved inventory release obligations").register(metrics);
    }

    @Scheduled(fixedDelayString = "${booking.creation.recovery-delay-ms:5000}",
            initialDelayString = "${booking.creation.recovery-delay-ms:5000}")
    public void recover() {
        for (Long id : store.due()) {
            try {
                creation.process(id);
            } catch (RuntimeException failure) {
                log.warn("Booking recovery attempt could not finish: claimId={}, failureType={}", id, failure.getClass().getSimpleName());
            }
        }
    }
}
