package com.ticketflow.booking_service.kafka;

import jakarta.validation.constraints.*;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("booking.kafka")
public record KafkaSettings(boolean draftContracts, @NotBlank String createdTopic, @NotBlank String confirmedTopic,
        @NotBlank String cancelledTopic, @NotBlank String succeededTopic, @NotBlank String failedTopic,
        @NotBlank String groupId, Duration leaseDuration, Duration sendTimeout,
        @Min(1) @Max(20) int batchSize, @Min(100) long recoveryDelayMs) {
    public KafkaSettings {
        if (sendTimeout == null || sendTimeout.isNegative() || sendTimeout.isZero()
                || leaseDuration == null || leaseDuration.compareTo(sendTimeout.plusSeconds(7)) <= 0) {
            throw new IllegalArgumentException("Publication lease must exceed send/block/database budget");
        }
    }
    public String topic(String type) {
        return switch (type) {
            case "BookingCreated" -> createdTopic;
            case "BookingConfirmed" -> confirmedTopic;
            case "BookingCancelled" -> cancelledTopic;
            default -> throw new IllegalArgumentException("Unsupported outbox type");
        };
    }
}
