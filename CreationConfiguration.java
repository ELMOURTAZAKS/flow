package com.ticketflow.booking_service.creation;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.context.annotation.Bean;
import com.ticketflow.booking_service.config.EventResilienceProperties;
import com.ticketflow.booking_service.config.RemoteCallProtection;
import java.util.concurrent.ExecutorService;

@Configuration(proxyBeanMethods = false)
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("${booking.creation.enabled:false} or ${booking.kafka.payments.enabled:false}")
@EnableConfigurationProperties(CreationSettings.class)
@EnableScheduling
public class CreationConfiguration {
    @Bean(destroyMethod = "shutdownNow")
    ExecutorService creationCustomerWorkers(EventResilienceProperties settings) {
        return RemoteCallProtection.workers("creation-customer-", settings.maxConcurrentCalls());
    }

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService creationInventoryWorkers(EventResilienceProperties settings) {
        return RemoteCallProtection.workers("creation-inventory-", settings.maxConcurrentCalls());
    }

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService creationReleaseWorkers(CreationSettings settings) {
        return RemoteCallProtection.workers("creation-release-", settings.compensationConcurrency());
    }

    @Bean
    CreationCalls creationCalls(EventResilienceProperties settings, ExecutorService creationCustomerWorkers,
                                ExecutorService creationInventoryWorkers, ExecutorService creationReleaseWorkers) {
        return new CreationCalls(settings, creationCustomerWorkers, creationInventoryWorkers, creationReleaseWorkers);
    }
}
