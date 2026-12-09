package com.ticketflow.booking_service.client;

import feign.Feign;
import feign.Retryer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;

// This configuration belongs only to the Event Feign client.
class EventFeignConfiguration {
    @Bean
    @Scope("prototype")
    Feign.Builder eventFeignBuilder() {
        return Feign.builder();
    }

    @Bean
    Retryer eventFeignRetryer() {
        return Retryer.NEVER_RETRY;
    }
}
