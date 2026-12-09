package com.ticketflow.booking_service.creation;

import com.ticketflow.booking_service.entities.BookingClaim;
import com.ticketflow.booking_service.entities.CreationState;
import com.ticketflow.booking_service.repositorys.BookingClaimRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("${booking.creation.enabled:false} or ${booking.kafka.payments.enabled:false}")
public class BookingCreationService {
    private final CreationDependencies.Identity identity;
    private final CreationDependencies.Eligibility eligibility;
    private final CreationDependencies.Inventory inventory;
    private final CreationCalls calls;
    private final CreationStore store;
    private final BookingClaimRepository claims;
    private final CreationJson json;
    private final Clock clock;
    private final CreationSettings settings;

    public CreationResult create(String subject, String key, CreateBookingRequest request, String correlation) {
        if (key == null || key.isBlank() || !key.matches("[ -~]{1,128}")) {
            throw new CreationProblem(400, "invalid_idempotency_key");
        }
        long owner = calls.customer(() -> identity.customerId(subject));
        if (owner <= 0) {
            throw new CreationProblem(403, "unmapped_customer");
        }
        BookingClaim claim;
        try {
            claim = store.open(owner, key, request, correlation);
        } catch (DataIntegrityViolationException conflict) {
            claim = claims.findByCustomerIdAndIdempotencyKey(owner, key).orElseThrow(() -> conflict);
            if (claim.getNormalizedRequest() == null) {
                throw new CreationProblem(409, "legacy_claim_requires_review");
            }
            if (!claim.getRequestHash().equals(json.hash(request))) {
                throw new CreationProblem(409, "idempotency_conflict");
            }
            if (claim.getCreationState() == CreationState.COMPLETED)
                return new CreationResult(200, claim.getResponseJson(), null);
            if (claim.getCreationState() == CreationState.REJECTED || claim.getCreationState() == CreationState.RELEASED)
                return new CreationResult(claim.getOutcomeStatus(), null, claim.getOutcomeCode());
            return CreationStore.pending();
        }
        return process(claim.getId());
    }

    public CreationResult process(Long id) {
        var attempt = new CreationAttempt(clock, settings.attemptTimeout());
        BookingClaim claim = store.acquire(id);
        if (claim == null) {
            return CreationStore.pending();
        }
        String token = claim.getLeaseToken();
        boolean mayHaveHold = claim.isReserveAttempted();
        try {
            if (claim.getCreationState() == CreationState.RELEASE_PENDING || claim.isLifecycleReleasePending()) {
                return release(claim, attempt);
            }
            var request = json.storedRequest(claim.getNormalizedRequest());
            if (!claim.getDeadline().isAfter(clock.instant())) {
                if (!prepareRelease(claim, "hold_expired")) {
                    return CreationStore.pending();
                }
                return release(claim, attempt);
            }
            var lookup = calls.lookup(attempt, () -> inventory.lookup(claim.getBookingReference()));
            if (lookup == null) {
                throw new CreationProblem(503, "invalid_inventory_lookup");
            }
            if (lookup.released()) {
                if (!store.releasePending(id, token, "hold_released")) {
                    return CreationStore.pending();
                }
                store.released(id, token, attempt);
                return new CreationResult(409, null, "hold_released");
            }
            var hold = lookup.hold();
            mayHaveHold |= hold != null;
            if (!calls.customer(attempt, () -> eligibility.eligible(claim.getCustomerId())))
                throw new CreationProblem(403, "customer_ineligible");
            if (hold == null) {
                if (!store.authorizeReserve(id, token, attempt)) {
                    return CreationStore.pending();
                }
                mayHaveHold = true;
                hold = calls.reserve(attempt, () -> inventory.reserve(claim.getBookingReference(), request, claim.getDeadline()));
            }
            validateHold(claim, request, hold);
            return store.complete(id, token, hold, attempt);
        } catch (CreationProblem problem) {
            if (problem.getStatus() < 500) {
                if (mayHaveHold) {
                    if (!prepareRelease(claim, problem.getCode())) {
                        return CreationStore.pending();
                    }
                    return release(claim, attempt);
                }
                if (!store.reject(id, token, problem.getStatus(), problem.getCode(), attempt)) {
                    return CreationStore.pending();
                }
            } else {
                // Transport failures preserve uncertainty and the stable operation reference.
                store.retry(id, token);
            }
            return new CreationResult(problem.getStatus(), null, problem.getCode());
        } catch (RuntimeException failure) {
            // A failed local finalization rolls back; the durable reserve intent remains recoverable.
            store.retry(id, token);
            return new CreationResult(503, null, "creation_recovery_pending");
        }
    }

    private boolean prepareRelease(BookingClaim claim, String code) {
        if (!store.releasePending(claim.getId(), claim.getLeaseToken(), code)) {
            return false;
        }
        claim.requireRelease(code, clock.instant());
        return true;
    }

    private CreationResult release(BookingClaim claim, CreationAttempt attempt) {
        Long id = claim.getId();
        String token = claim.getLeaseToken();
        try {
            calls.release(attempt, () -> {
                inventory.release(claim.getBookingReference());
                return true;
            });
            if (!store.released(id, token, attempt)) {
                return CreationStore.pending();
            }
            return new CreationResult(409, null, claim.getOutcomeCode() == null ? "hold_released" : claim.getOutcomeCode());
        } catch (RuntimeException failure) {
            store.retry(id, token);
            return new CreationResult(503, null, "release_pending");
        }
    }

    private void validateHold(BookingClaim claim, CreateBookingRequest request, CreationDependencies.Hold hold) {
        try {
            if (hold == null || !request.eventId().equals(hold.eventId())
                    || !claim.getDeadline().equals(hold.expiresAt()) || hold.lines() == null
                    || hold.lines().size() != request.lines().size()
                    || hold.currency() == null || !hold.currency().matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("Hold metadata mismatch");
            }
            var expected = new HashMap<Long, Integer>();
            request.lines().forEach(line -> expected.put(line.ticketTierId(), line.quantity()));
            var seen = new HashSet<Long>();
            BigDecimal total = BigDecimal.ZERO;
            for (var price : hold.lines()) {
                if (price == null || !seen.add(price.ticketTierId())
                        || !Integer.valueOf(price.quantity()).equals(expected.get(price.ticketTierId()))
                        || price.tierName() == null || price.tierName().isBlank() || price.tierName().length() > 255
                        || price.unitPrice() == null || price.unitPrice().signum() < 0) {
                    throw new IllegalArgumentException("Hold line mismatch");
                }
                var amount = price.unitPrice().setScale(2, RoundingMode.UNNECESSARY);
                if (amount.precision() > 19) {
                    throw new IllegalArgumentException("Price precision");
                }
                total = total.add(amount.multiply(BigDecimal.valueOf(price.quantity())));
            }
            if (total.setScale(2, RoundingMode.UNNECESSARY).precision() > 19)
                throw new IllegalArgumentException("Total precision");
        } catch (RuntimeException invalid) {
            throw new CreationProblem(409, "invalid_inventory_hold");
        }
    }

}
