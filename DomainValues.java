package com.ticketflow.booking_service.entities;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class DomainValues {
    private DomainValues() {
    }

    static Long positive(Long value) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException("Identifier must be positive");
        }
        return value;
    }

    static String text(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new IllegalArgumentException("Invalid text length");
        }
        return value;
    }

    static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("Invalid amount");
        }
        BigDecimal exact;
        try {
            exact = value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException roundingRequired) {
            throw new IllegalArgumentException("Amount requires rounding", roundingRequired);
        }
        if (exact.precision() > 19) {
            throw new IllegalArgumentException("Amount exceeds precision");
        }
        return exact;
    }
}
