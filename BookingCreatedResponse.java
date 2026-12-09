package com.ticketflow.booking_service.creation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record BookingCreatedResponse(String bookingReference, Long eventId, String status, String currency,
        BigDecimal totalAmount, Instant holdExpiresAt, Instant createdAt, List<Line> lines) {
    public record Line(Long ticketTierId, String tierNameSnapshot, int quantity,
                       BigDecimal unitPriceSnapshot, BigDecimal subtotal) {}
}
