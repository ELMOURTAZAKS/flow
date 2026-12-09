package com.ticketflow.booking_service.config;

import feign.FeignException;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import java.net.ConnectException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventResilienceProperties.class)
public class EventResilienceConfiguration {
    private static final String NAME = "event-lookup";

    @Bean
    CircuitBreaker eventCircuitBreaker(EventResilienceProperties settings) {
        return CircuitBreaker.of(NAME, circuitBreakerConfig(settings).build());
    }

    public static CircuitBreakerConfig.Builder circuitBreakerConfig(EventResilienceProperties settings) {
        return CircuitBreakerConfig.custom()
                .slidingWindowSize(settings.slidingWindowSize())
                .minimumNumberOfCalls(settings.minimumNumberOfCalls())
                .failureRateThreshold(settings.failureRateThreshold())
                .waitDurationInOpenState(settings.waitInOpenState())
                .permittedNumberOfCallsInHalfOpenState(settings.permittedCallsInHalfOpenState())
                .ignoreExceptions(FeignException.NotFound.class, RejectedExecutionException.class);
    }

    @Bean
    TimeLimiter eventTimeLimiter(EventResilienceProperties settings) {
        return TimeLimiter.of(NAME, TimeLimiterConfig.custom()
                .timeoutDuration(settings.timeLimit())
                .cancelRunningFuture(true)
                .build());
    }

    @Bean
    Retry eventRetry(EventResilienceProperties settings) {
        return Retry.of(NAME, RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(settings.retryDelay())
                .retryOnException(EventResilienceConfiguration::isRetryable)
                .build());
    }

    private static boolean isRetryable(Throwable error) {
        return error instanceof FeignException feign
                && (feign.status() == 502 || feign.status() == 503 || feign.status() == 504
                || (error instanceof RetryableException && error.getCause() instanceof ConnectException));
    }

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService eventLookupWorkers(EventResilienceProperties settings) {
        return RemoteCallProtection.workers("event-lookup-", settings.maxConcurrentCalls());
    }
}
