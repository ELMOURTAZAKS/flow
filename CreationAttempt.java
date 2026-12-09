package com.ticketflow.booking_service.creation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** One cooperative budget, including acquisition, remote calls and local processing. */
final class CreationAttempt {
    private final Clock clock;
    private final Instant deadline;
    private final long deadlineNanos;

    CreationAttempt(Clock clock, Duration budget) {
        this.clock = clock;
        deadline = clock.instant().plus(budget);
        deadlineNanos = System.nanoTime() + budget.toNanos();
    }

    Duration remaining() {
        Duration wall = Duration.between(clock.instant(), deadline);
        Duration monotonic = Duration.ofNanos(deadlineNanos - System.nanoTime());
        Duration remaining = wall.compareTo(monotonic) < 0 ? wall : monotonic;
        if (remaining.isNegative() || remaining.isZero()) throw new CreationProblem(503, "attempt_timeout");
        return remaining;
    }
}
