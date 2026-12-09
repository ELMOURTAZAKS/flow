package com.ticketflow.booking_service.creation;

import com.ticketflow.booking_service.entities.Booking;
import com.ticketflow.booking_service.entities.BookingClaim;
import com.ticketflow.booking_service.entities.BookingLine;
import com.ticketflow.booking_service.entities.BookingOutbox;
import com.ticketflow.booking_service.entities.CreationState;
import com.ticketflow.booking_service.repositorys.BookingClaimRepository;
import com.ticketflow.booking_service.repositorys.BookingRepository;
import com.ticketflow.booking_service.repositorys.BookingOutboxRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.time.Duration;
import io.github.resilience4j.core.IntervalFunction;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("${booking.creation.enabled:false} or ${booking.kafka.payments.enabled:false}")
public class CreationStore {
    private static final IntervalFunction BACKOFF = IntervalFunction.ofExponentialBackoff(1000L, 2.0, 40000L);
    private final BookingClaimRepository claims;
    private final BookingRepository bookings;
    private final BookingOutboxRepository outbox;
    private final CreationSettings settings;
    private final CreationJson json;
    private final Clock clock;

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public BookingClaim open(long owner, String key, CreateBookingRequest request, String correlation) {
        var claim = BookingClaim.create(owner, key, json.hash(request), clock.instant());
        claim.initializeCreation(json.write(request), claim.getCreatedAt().plus(settings.holdDuration()), correlation);
        return claims.saveAndFlush(claim);
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public BookingClaim acquire(Long id) {
        var claim = claims.lockById(id).orElseThrow();
        return claim.acquire(clock.instant(), settings.leaseDuration()) ? claim : null;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public CreationResult complete(Long id, String token, CreationDependencies.Hold hold, CreationAttempt attempt) {
        var claim = owned(id, token);
        if (claim == null || claim.getCreationState() != CreationState.PROCESSING) {
            return pending();
        }
        attempt.remaining();
        if (!claim.getDeadline().isAfter(clock.instant())) {
            claim.requireRelease("hold_expired", clock.instant());
            scheduleRetry(claim);
            return new CreationResult(503, null, "reconciliation_pending");
        }
        var request = json.storedRequest(claim.getNormalizedRequest());
        var lines = hold.lines().stream().map(line -> BookingLine.create(
                line.ticketTierId(), line.tierName(), line.quantity(), line.unitPrice())).toList();
        var booking = Booking.create(claim, request.eventId(), hold.currency(),
                claim.getCreatedAt(), claim.getDeadline(), lines);
        bookings.saveAndFlush(booking);
        var response = new BookingCreatedResponse(booking.getBookingReference(), booking.getEventId(),
                booking.getStatus().name(), booking.getCurrency(), booking.getTotalAmount(),
                booking.getHoldExpiresAt(), booking.getCreatedAt(), booking.getLines().stream()
                        .map(line -> new BookingCreatedResponse.Line(line.getTicketTierId(), line.getTierNameSnapshot(),
                                line.getQuantity(), line.getUnitPriceSnapshot(), line.getSubtotal())).toList());
        String body = json.write(response);
        var event = BookingOutbox.created(booking.getBookingReference(), clock.instant());
        event.initializePayload(json.write(Map.of("eventId", event.getEventId(), "type", event.getEventType(),
                "schemaVersion", 1, "occurredAt", event.getOccurredAt(), "aggregateId", booking.getBookingReference(),
                "correlationId", claim.getCorrelationId(), "payload",
                new CreatedPayload(booking.getExpectedPaymentAttemptId(), response.bookingReference(), claim.getCustomerId(), response.eventId(),
                        response.totalAmount(), response.currency(), response.holdExpiresAt(), response.lines()))));
        outbox.saveAndFlush(event);
        attempt.remaining();
        claim.complete(body);
        return new CreationResult(201, body, null);
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public boolean authorizeReserve(Long id, String token, CreationAttempt attempt) {
        var claim = owned(id, token);
        if (claim == null || claim.getCreationState() != CreationState.PROCESSING
                || !claim.getDeadline().isAfter(clock.instant())) return false;
        attempt.remaining();
        claim.markReserveAttempted();
        return true;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public boolean releasePending(Long id, String token, String code) {
        var claim = owned(id, token);
        if (claim == null) {
            return false;
        }
        claim.requireRelease(code, clock.instant());
        return true;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public boolean released(Long id, String token, CreationAttempt attempt) {
        var claim = owned(id, token);
        if (claim == null || claim.getCreationState() != CreationState.RELEASE_PENDING && !claim.isLifecycleReleasePending()) {
            return false;
        }
        attempt.remaining();
        if (claim.isLifecycleReleasePending()) claim.acknowledgeLifecycleRelease(clock.instant());
        else claim.released();
        return true;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public boolean reject(Long id, String token, int status, String code, CreationAttempt attempt) {
        var claim = owned(id, token);
        if (claim == null || claim.getCreationState() != CreationState.PROCESSING || claim.isReserveAttempted()) {
            return false;
        }
        attempt.remaining();
        claim.reject(status, code);
        return true;
    }

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public void retry(Long id, String token) {
        var claim = owned(id, token);
        if (claim != null) scheduleRetry(claim);
    }

    @Transactional(readOnly = true, timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public List<Long> due() {
        return claims.due(clock.instant(), PageRequest.of(0, settings.batchSize()));
    }

    @Transactional(readOnly = true, timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public long pendingReleases() {
        return claims.countPendingReleases();
    }

    private void scheduleRetry(BookingClaim claim) {
        // Randomize the capped baseline so jitter remains effective during prolonged outages.
        long delay = IntervalFunction.ofRandomized(BACKOFF.apply(claim.getAttempts()), 0.5).apply(1);
        claim.retry(clock.instant(), Duration.ofMillis(delay));
        if (claim.getAttempts() >= settings.warningAttempts()) {
            log.warn("Booking recovery requires attention: reference={}, state={}, releaseState={}, attempts={}, nextAttemptAt={}, code={}",
                    claim.getBookingReference(), claim.getCreationState(), claim.getLifecycleReleaseState(), claim.getAttempts(),
                    claim.getNextAttemptAt(), claim.isLifecycleReleasePending() ? claim.getLifecycleReleaseReason() : claim.getOutcomeCode());
        }
    }

    private BookingClaim owned(Long id, String token) {
        var claim = claims.lockById(id).orElseThrow();
        return claim.ownsLease(token, clock.instant()) ? claim : null;
    }

    private record CreatedPayload(String paymentAttemptId, String bookingReference, Long customerId, Long eventId,
                                  java.math.BigDecimal totalAmount, String currency,
                                  java.time.Instant holdExpiresAt, List<BookingCreatedResponse.Line> lines) {}

    static CreationResult pending() {
        return new CreationResult(409, null, "creation_in_progress");
    }
}
