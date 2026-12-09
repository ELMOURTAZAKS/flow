package com.ticketflow.booking_service.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("ticketflow.resilience.event-service")
public record EventResilienceProperties(
        @Min(1) int slidingWindowSize,
        @Min(1) int minimumNumberOfCalls,
        @Min(1) @Max(100) int failureRateThreshold,
        @NotNull Duration waitInOpenState,
        @Min(1) int permittedCallsInHalfOpenState,
        @NotNull Duration timeLimit,
        @NotNull Duration retryDelay,
        @Min(1) int maxConcurrentCalls) {

    public EventResilienceProperties {
        if (minimumNumberOfCalls > slidingWindowSize
                || !positive(waitInOpenState) || !positive(timeLimit) || !positive(retryDelay)) {
            throw new IllegalArgumentException("Invalid Event resilience window or duration");
        }
    }

    private static boolean positive(Duration value) {
        return value != null && value.toMillis() > 0;
    }
}
