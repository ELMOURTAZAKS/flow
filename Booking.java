package com.ticketflow.booking_service.entities;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "bookings", uniqueConstraints = @UniqueConstraint(columnNames = "booking_reference"))
public class Booking {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false, unique = true, updatable = false)
    @NotNull
    private BookingClaim claim;
    @Column(nullable = false, updatable = false, length = 36)
    @NotBlank
    @Size(min = 36, max = 36)
    private String bookingReference;
    @Column(nullable = false, updatable = false)
    @NotNull
    @Positive
    private Long customerId;
    @Column(nullable = false, updatable = false)
    @NotNull
    @Positive
    private Long eventId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @NotNull
    private BookingStatus status;
    @Column(nullable = false, updatable = false, length = 3)
    @NotNull
    @Pattern(regexp = "[A-Z]{3}")
    private String currency;
    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    @NotNull
    @DecimalMin("0.00")
    @Digits(integer = 17, fraction = 2)
    private BigDecimal totalAmount;
    @Column(nullable = false, updatable = false)
    @NotNull
    private Instant holdExpiresAt;
    @Column(nullable = false, updatable = false)
    @NotNull
    private Instant createdAt;
    @Column(nullable = false)
    @NotNull
    private Instant updatedAt;
    @Column(nullable = false, updatable = false, length = 36)
    private String expectedPaymentAttemptId;
    @Column(length = 128)
    private String confirmedPaymentReference;
    private Instant confirmedAt;
    @Version
    private long version;
    @OneToMany(mappedBy = "booking", cascade = CascadeType.PERSIST)
    @NotEmpty
    @Valid
    private List<BookingLine> lines = new ArrayList<>();

    @Builder
    public static Booking create(BookingClaim claim, Long eventId, String currency,
                                 Instant now, Instant expires, List<BookingLine> lines) {
        Objects.requireNonNull(claim);
        Objects.requireNonNull(now);
        if (expires == null || !expires.isAfter(now)) {
            throw new IllegalArgumentException("Invalid hold deadline");
        }
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid currency");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Booking requires lines");
        }
        Booking booking = new Booking();
        booking.claim = claim;
        booking.bookingReference = claim.getBookingReference();
        booking.customerId = claim.getCustomerId();
        booking.eventId = DomainValues.positive(eventId);
        booking.currency = currency;
        booking.createdAt = now;
        booking.updatedAt = now;
        booking.holdExpiresAt = expires;
        booking.status = BookingStatus.PENDING_PAYMENT;
        booking.expectedPaymentAttemptId = java.util.UUID.randomUUID().toString();
        booking.totalAmount = BigDecimal.ZERO.setScale(2);
        for (BookingLine line : lines) {
            booking.addLine(line);
        }
        return booking;
    }

    private void addLine(BookingLine line) {
        Objects.requireNonNull(line);
        if (lines.stream().anyMatch(existing -> existing.getTicketTierId().equals(line.getTicketTierId()))) {
            throw new IllegalArgumentException("Duplicate tier");
        }
        BigDecimal total = DomainValues.money(totalAmount.add(line.getSubtotal()));
        line.attach(this);
        lines.add(line);
        totalAmount = total;
    }

    public void confirmPayment(String reference, Instant now) {
        if (status != BookingStatus.PENDING_PAYMENT || !now.isBefore(holdExpiresAt)) {
            throw new IllegalStateException("Booking cannot be confirmed");
        }
        confirmedPaymentReference = DomainValues.text(reference, 128);
        confirmedAt = now;
        status = BookingStatus.CONFIRMED;
        touch(now);
    }

    public void cancelForPaymentFailure(Instant now) {
        if (status != BookingStatus.PENDING_PAYMENT) throw new IllegalStateException("Booking is not pending");
        status = BookingStatus.CANCELLED;
        touch(now);
    }

    public void touch(Instant now) {
        if (now == null || now.isBefore(updatedAt)) {
            throw new IllegalArgumentException("Timestamp must not go backwards");
        }
        updatedAt = now;
    }

    public List<BookingLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
