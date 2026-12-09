package com.ticketflow.booking_service.entities;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "booking_inbox", uniqueConstraints = @UniqueConstraint(columnNames = {"consumer_name", "event_id"}))
public class BookingInbox {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 64) private String consumerName;
    @Column(nullable = false, length = 36) private String eventId;
    @Column(nullable = false, length = 64) private String contentHash;
    @Column(nullable = false, length = 36) private String bookingReference;
    @Column(nullable = false, length = 36) private String paymentAttemptId;
    @Column(nullable = false, length = 64) private String eventType;
    @Column(nullable = false) private Instant processedAt;
    @Column(nullable = false, length = 32) private String outcome;
    @Column(nullable = false, columnDefinition = "text") private String payloadJson;

    public static BookingInbox processed(String consumer, String eventId, String hash, String reference,
            String attempt, String type, Instant now, String outcome, String payload) {
        var row = new BookingInbox();
        row.consumerName = consumer; row.eventId = eventId; row.contentHash = hash;
        row.bookingReference = reference; row.paymentAttemptId = attempt; row.eventType = type;
        row.processedAt = now; row.outcome = outcome; row.payloadJson = payload;
        return row;
    }
}
