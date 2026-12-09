package com.ticketflow.booking_service.service;

import com.ticketflow.booking_service.client.EventClient;
import com.ticketflow.booking_service.dto.EventResponse;
import com.ticketflow.booking_service.config.RemoteCallProtection;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import java.util.concurrent.ExecutorService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BookingService {
    private final EventClient eventClient;
    private final CircuitBreaker eventCircuitBreaker;
    private final TimeLimiter eventTimeLimiter;
    private final Retry eventRetry;
    private final ExecutorService eventLookupWorkers;

    public void validateEvent(Long eventId, String correlationId) throws Exception {
        RemoteCallProtection.execute(eventCircuitBreaker, eventTimeLimiter, eventRetry, eventLookupWorkers, () -> {
            EventResponse response = eventClient.getById(eventId, correlationId);
            if (response == null || !eventId.equals(response.getId())) {
                throw new InvalidEventResponse();
            }
            return response;
        });
    }

    public static final class InvalidEventResponse extends RuntimeException {
    }
}
