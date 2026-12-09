package com.ticketflow.booking_service.creation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Local boundaries only. Production adapters require approved contracts. */
public final class CreationDependencies {
    private CreationDependencies() {}

    public interface Identity {
        long customerId(String verifiedSubject);
    }
    public interface Eligibility {
        boolean eligible(long customerId);
    }
    public interface Inventory {
        Lookup lookup(String reference);
        Hold reserve(String reference, CreateBookingRequest request, Instant expiresAt);
        void release(String reference);
    }
    public record Lookup(Hold hold, boolean released) {}
    public record Hold(Long eventId, String currency, Instant expiresAt, List<Price> lines) {}
    public record Price(Long ticketTierId, String tierName, int quantity, BigDecimal unitPrice) {}
}
