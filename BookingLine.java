package com.ticketflow.booking_service.entities;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "booking_lines", uniqueConstraints = @UniqueConstraint(columnNames = {"booking_id", "ticket_tier_id"}))
public class BookingLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, updatable = false)
    @NotNull
    private Booking booking;
    @Column(nullable = false, updatable = false)
    @NotNull
    @Positive
    private Long ticketTierId;
    @Column(nullable = false, updatable = false, length = 255)
    @NotBlank
    @Size(max = 255)
    private String tierNameSnapshot;
    @Column(nullable = false, updatable = false)
    @Positive
    private int quantity;
    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    @NotNull
    @DecimalMin("0.00")
    @Digits(integer = 17, fraction = 2)
    private BigDecimal unitPriceSnapshot;
    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    @NotNull
    @DecimalMin("0.00")
    @Digits(integer = 17, fraction = 2)
    private BigDecimal subtotal;

    public static BookingLine create(Long tier, String name, int quantity, BigDecimal price) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        BookingLine line = new BookingLine();
        line.ticketTierId = DomainValues.positive(tier);
        line.tierNameSnapshot = DomainValues.text(name, 255);
        line.quantity = quantity;
        line.unitPriceSnapshot = DomainValues.money(price);
        line.subtotal = DomainValues.money(line.unitPriceSnapshot.multiply(BigDecimal.valueOf(quantity)));
        return line;
    }
    void attach(Booking owner) {
        if (booking != null) {
            throw new IllegalArgumentException("Line already belongs to a booking");
        }
        booking = owner;
    }

}
