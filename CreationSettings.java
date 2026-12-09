package com.ticketflow.booking_service.creation;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("booking.creation")
public record CreationSettings(Duration holdDuration, Duration leaseDuration, @Min(1) @Max(20) int batchSize,
                               Duration attemptTimeout, @Min(1) int transactionTimeoutSeconds,
                               @Min(1) int compensationConcurrency, @Min(1) int warningAttempts,
                               @Min(100) long recoveryDelayMs) {
    public CreationSettings {
        if (holdDuration == null || holdDuration.isNegative() || holdDuration.isZero()
                || attemptTimeout == null || attemptTimeout.isNegative() || attemptTimeout.isZero()
                || leaseDuration == null || leaseDuration.compareTo(attemptTimeout.plusSeconds(transactionTimeoutSeconds)) <= 0) {
            throw new IllegalArgumentException("Lease must exceed attempt budget plus transaction timeout");
        }
    }
}
