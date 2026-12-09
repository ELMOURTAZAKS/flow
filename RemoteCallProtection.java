package com.ticketflow.booking_service.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class RemoteCallProtection {
    private RemoteCallProtection() {}

    public static <T> T execute(CircuitBreaker breaker, TimeLimiter limiter, Retry retry,
                                ExecutorService workers, Callable<T> action) throws Exception {
        return breaker.executeCallable(() -> limiter.executeFutureSupplier(
                () -> workers.submit(() -> retry.executeCallable(action))));
    }

    public static ExecutorService workers(String name, int size) {
        // A cancelled blocking transport keeps its slot until it actually exits.
        return new ThreadPoolExecutor(size, size, 0, TimeUnit.SECONDS, new SynchronousQueue<>(),
                Thread.ofPlatform().name(name, 1).factory(), new ThreadPoolExecutor.AbortPolicy());
    }
}
