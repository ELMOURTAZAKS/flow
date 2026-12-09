package com.ticketflow.booking_service.kafka;

import com.ticketflow.booking_service.entities.*;
import com.ticketflow.booking_service.repositorys.*;
import java.time.Clock;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "booking.kafka.payments.enabled", havingValue = "true")
public class PaymentProcessor {
    public static final String CONSUMER = "booking-payments-v1";
    private final BookingClaimRepository claims;
    private final BookingRepository bookings;
    private final BookingInboxRepository inbox;
    private final BookingOutboxRepository outbox;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional(timeoutString = "${booking.creation.transaction-timeout-seconds:5}")
    public void process(PaymentJson.Payment payment) {
        if (duplicate(payment)) return;
        // Creation also locks claim before Booking; keep the same lock order.
        var claim = claims.lockByReference(payment.reference()).orElseThrow(MissingBooking::new);
        var booking = bookings.lockByReference(payment.reference()).orElseThrow(MissingBooking::new);
        if (duplicate(payment)) return;
        String outcome = "IGNORED";
        if (!booking.getExpectedPaymentAttemptId().equals(payment.attempt())) {
            outcome = "RECONCILIATION_REQUIRED";
        } else if ("PaymentSucceeded".equals(payment.type())) {
            boolean matches = booking.getTotalAmount().compareTo(payment.amount()) == 0
                    && booking.getCurrency().equals(payment.currency());
            if (!matches) outcome = "RECONCILIATION_REQUIRED";
            else if (booking.getStatus() == BookingStatus.CONFIRMED) {
                if (!java.util.Objects.equals(booking.getConfirmedPaymentReference(), payment.paymentReference())) outcome = "RECONCILIATION_REQUIRED";
            } else if (booking.getStatus() == BookingStatus.PENDING_PAYMENT
                    && clock.instant().isBefore(booking.getHoldExpiresAt())
                    && "NONE".equals(claim.getLifecycleReleaseState())) {
                booking.confirmPayment(payment.paymentReference(), clock.instant());
                lifecycle(booking, payment, "BookingConfirmed");
                outcome = "APPLIED";
            } else outcome = "RECONCILIATION_REQUIRED";
        } else if (payment.terminal() && booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
            booking.cancelForPaymentFailure(clock.instant());
            claim.requireLifecycleRelease("payment_failed", clock.instant());
            lifecycle(booking, payment, "BookingCancelled");
            outcome = "APPLIED";
        }
        inbox.saveAndFlush(BookingInbox.processed(CONSUMER, payment.id(), payment.hash(), payment.reference(),
                payment.attempt(), payment.type(), clock.instant(), outcome, payment.json()));
        if ("RECONCILIATION_REQUIRED".equals(outcome)) {
            log.warn("Payment requires reconciliation: eventId={}, bookingReference={}", payment.id(), payment.reference());
        }
    }

    private boolean duplicate(PaymentJson.Payment payment) {
        var existing = inbox.findByConsumerNameAndEventId(CONSUMER, payment.id());
        if (existing.isEmpty()) return false;
        if (!existing.get().getContentHash().equals(payment.hash())) throw new InvalidPaymentEvent();
        return true;
    }

    private void lifecycle(Booking booking, PaymentJson.Payment payment, String type) {
        var event = BookingOutbox.event(booking.getBookingReference(), type, clock.instant());
        var payload = new LifecyclePayload(booking.getBookingReference(), booking.getCustomerId(), booking.getEventId(),
                booking.getTotalAmount(), booking.getCurrency(), booking.getExpectedPaymentAttemptId(),
                booking.getConfirmedPaymentReference(), "BookingCancelled".equals(type) ? "payment_failed" : null,
                booking.getLines().stream().map(line -> new FrozenLine(line.getTicketTierId(), line.getTierNameSnapshot(),
                        line.getQuantity(), line.getUnitPriceSnapshot(), line.getSubtotal())).toList());
        event.initializePayload(json.writeValueAsString(Map.of("eventId", event.getEventId(), "type", type,
                "schemaVersion", 1, "occurredAt", event.getOccurredAt(), "aggregateId", booking.getBookingReference(),
                "correlationId", payment.correlation(), "payload", payload)));
        outbox.saveAndFlush(event);
    }

    public static final class MissingBooking extends RuntimeException {}
    private record FrozenLine(Long ticketTierId, String tierName, int quantity, java.math.BigDecimal unitPrice,
                              java.math.BigDecimal subtotal) {}
    private record LifecyclePayload(String bookingReference, Long customerId, Long eventId,
            java.math.BigDecimal totalAmount, String currency, String paymentAttemptId, String paymentReference,
            String reason, java.util.List<FrozenLine> lines) {}
}
