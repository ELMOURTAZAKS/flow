package com.ticketflow.booking_service.creation;

import com.ticketflow.booking_service.config.EventResilienceConfiguration;
import com.ticketflow.booking_service.config.EventResilienceProperties;
import com.ticketflow.booking_service.config.RemoteCallProtection;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

public class CreationCalls {
    private final EventResilienceProperties settings;
    private final ExecutorService customerWorkers;
    private final ExecutorService inventoryWorkers;
    private final ExecutorService releaseWorkers;
    private final CircuitBreaker customerBreaker;
    private final CircuitBreaker inventoryBreaker;
    private final Retry reads;
    private final Retry mutations = Retry.of("creation-mutation", RetryConfig.custom().maxAttempts(1).build());

    public CreationCalls(EventResilienceProperties settings, ExecutorService customerWorkers,
                         ExecutorService inventoryWorkers, ExecutorService releaseWorkers) {
        this.settings = settings;
        this.customerWorkers = customerWorkers;
        this.inventoryWorkers = inventoryWorkers;
        this.releaseWorkers = releaseWorkers;
        customerBreaker = breaker("creation-customer", settings);
        inventoryBreaker = breaker("creation-inventory", settings);
        reads = Retry.of("creation-read", RetryConfig.custom().maxAttempts(2).waitDuration(settings.retryDelay())
                .retryOnException(error -> !Thread.currentThread().isInterrupted()
                        && error instanceof CreationProblem problem && problem.getStatus() >= 500).build());
    }

    private static CircuitBreaker breaker(String name, EventResilienceProperties settings) {
        return CircuitBreaker.of(name, EventResilienceConfiguration.circuitBreakerConfig(settings)
                .ignoreException(error -> error instanceof RejectedExecutionException
                        || error instanceof CreationProblem problem && problem.getStatus() < 500).build());
    }

    public <T> T customer(Supplier<T> action) {
        return execute(customerBreaker, customerWorkers, reads, settings.timeLimit(), action);
    }

    public <T> T customer(CreationAttempt attempt, Supplier<T> action) {
        return execute(customerBreaker, customerWorkers, reads, attempt.remaining(), action);
    }

    public <T> T lookup(CreationAttempt attempt, Supplier<T> action) {
        return execute(inventoryBreaker, inventoryWorkers, reads, attempt.remaining(), action);
    }

    public <T> T reserve(CreationAttempt attempt, Supplier<T> action) {
        return execute(inventoryBreaker, inventoryWorkers, mutations, attempt.remaining(), action);
    }

    public <T> T release(CreationAttempt attempt, Supplier<T> action) {
        return execute(inventoryBreaker, releaseWorkers, mutations, attempt.remaining(), action);
    }

    private <T> T execute(CircuitBreaker breaker, ExecutorService workers, Retry retry,
                          Duration remaining, Supplier<T> action) {
        Duration limit = remaining.compareTo(settings.timeLimit()) < 0 ? remaining : settings.timeLimit();
        var limiter = TimeLimiter.of(TimeLimiterConfig.custom().timeoutDuration(limit).cancelRunningFuture(true).build());
        try {
            return RemoteCallProtection.execute(breaker, limiter, retry, workers, action::get);
        } catch (CallNotPermittedException open) {
            throw new CreationProblem(503, "dependency_circuit_open");
        } catch (RejectedExecutionException full) {
            throw new CreationProblem(503, "dependency_busy");
        } catch (TimeoutException timeout) {
            throw new CreationProblem(503, "dependency_timeout");
        } catch (CreationProblem problem) {
            throw problem;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CreationProblem(503, "dependency_unavailable");
        } catch (Exception failed) {
            throw new CreationProblem(503, "dependency_unavailable");
        }
    }
}
