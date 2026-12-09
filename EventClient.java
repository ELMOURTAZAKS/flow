package com.ticketflow.booking_service.client;

import com.ticketflow.booking_service.dto.EventResponse;
import com.ticketflow.booking_service.web.CorrelationIdFilter;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "event-service", configuration = EventFeignConfiguration.class)
public interface EventClient {
    @GetMapping("/api/events/{id}")
    EventResponse getById(@PathVariable("id") Long id,
                          @RequestHeader(CorrelationIdFilter.HEADER) String correlationId);
}
