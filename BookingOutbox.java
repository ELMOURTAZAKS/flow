package com.ticketflow.booking_service.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "booking_outbox", uniqueConstraints = @UniqueConstraint(columnNames = {"booking_reference", "event_type"}))
public class BookingOutbox {
    @Id
    @Column(length = 36)
    private String eventId;
    @Column(nullable = false, length = 36)
    private String bookingReference;
    @Column(nullable = false, length = 64)
    private String eventType;
    @Column(nullable = false)
    private Instant occurredAt;
    @Column(nullable = false, columnDefinition = "text")
    private String payloadJson;

    @Column(insertable = false, updatable = false, nullable = false)
    @org.hibernate.annotations.Generated(event = org.hibernate.generator.EventType.INSERT)
    private Long publicationOrder;
    @Column(nullable = false, length = 16)
    private String deliveryState = "PENDING";
    private int attempts;
    @Column(nullable = false) private Instant nextAttemptAt;
    @Column(length = 36) private String leaseToken;
    private Instant leaseUntil;
    private Instant publishedAt;
    @Column(length = 249) private String publishedTopic;
    private Integer publishedPartition;
    private Long publishedOffset;
    @Column(length = 64) private String lastFailure;
    @jakarta.persistence.Version private long version;

    public boolean acquire(Instant now, java.time.Duration lease) {
        if (publishedAt != null || nextAttemptAt.isAfter(now) || leaseUntil != null && leaseUntil.isAfter(now)) return false;
        deliveryState = "IN_FLIGHT";
        leaseToken = UUID.randomUUID().toString();
        leaseUntil = now.plus(lease);
        attempts++;
        return true;
    }

    public boolean ownsLease(String token, Instant now) {
        return token != null && token.equals(leaseToken) && leaseUntil != null && leaseUntil.isAfter(now) && publishedAt == null;
    }

    public void published(Instant now, String topic, int partition, long offset) {
        deliveryState = "PUBLISHED";
        publishedAt = now;
        publishedTopic = topic;
        publishedPartition = partition;
        publishedOffset = offset;
        lastFailure = null;
        leaseToken = null;
        leaseUntil = null;
    }

    public void retry(Instant now, java.time.Duration delay, String failure) {
        deliveryState = "PENDING";
        nextAttemptAt = now.plus(delay);
        lastFailure = failure;
        leaseToken = null;
        leaseUntil = null;
    }

    public static BookingOutbox created(String reference, Instant now) {
        return event(reference, "BookingCreated", now);
    }

    public static BookingOutbox event(String reference, String type, Instant now) {
        if (!java.util.Set.of("BookingCreated", "BookingConfirmed", "BookingCancelled").contains(type)) {
            throw new IllegalArgumentException("Unsupported booking event");
        }
        BookingOutbox event = new BookingOutbox();
        event.eventId = UUID.randomUUID().toString();
        event.bookingReference = reference;
        event.eventType = type;
        event.nextAttemptAt = now;
        event.occurredAt = now;
        return event;
    }

    public void initializePayload(String payload) {
        if (payloadJson != null || payload == null) {
            throw new IllegalStateException("Payload already initialized or absent");
        }
        payloadJson = payload;
    }
}
