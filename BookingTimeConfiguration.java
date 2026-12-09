package com.ticketflow.booking_service.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BookingTimeConfiguration {
    @Bean
    Clock bookingClock() {
        return Clock.systemUTC();
    }
}
