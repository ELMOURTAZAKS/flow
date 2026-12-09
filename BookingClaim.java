package com.ticketflow.booking_service.entities;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import jakarta.persistence.Version;
import java.time.Duration;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "booking_claims", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"customer_id", "idempotency_key"}),
        @UniqueConstraint(columnNames = "booking_reference")})
public class BookingClaim {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false)
    @NotNull
    @Positive
    private Long customerId;
    @Column(nullable = false, updatable = false, length = 128)
    @NotBlank
    @Size(max = 128)
    private String idempotencyKey;
    @Column(nullable = false, updatable = false, length = 64)
    @NotNull
    @Pattern(regexp = "[a-f0-9]{64}")
    private String requestHash;
    @Column(nullable = false, updatable = false, length = 36)
    @NotBlank
    @Size(min = 36, max = 36)
    private String bookingReference;
    @Column(nullable = false, updatable = false)
    @NotNull
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CreationState creationState = CreationState.PROCESSING;
    @Column(columnDefinition = "text")
    private String normalizedRequest;
    private Instant deadline;
    @Column(length = 64)
    private String correlationId;
    @Column(length = 36)
    private String leaseToken;
    private Instant leaseUntil;
    private Instant nextAttemptAt;
    private int attempts;
    private boolean reserveAttempted;
    @Column(length = 64)
    private String outcomeCode;
    private Integer outcomeStatus;
    @Column(columnDefinition = "text")
    private String responseJson;
    @Column(nullable = false, length = 16)
    private String lifecycleReleaseState = "NONE";
    @Column(length = 64)
    private String lifecycleReleaseReason;
    private Instant lifecycleReleasedAt;
    @Version
    private long version;

    public void initializeCreation(String request, Instant deadline, String correlation) {
        if (normalizedRequest != null || request == null || !deadline.isAfter(createdAt)) {
            throw new IllegalArgumentException("Invalid creation initialization");
        }
        this.normalizedRequest = request;
        this.deadline = deadline;
        this.correlationId = correlation;
        this.nextAttemptAt = createdAt;
    }

    public boolean acquire(Instant now, Duration duration) {
        if (normalizedRequest == null
                || (creationState != CreationState.PROCESSING && creationState != CreationState.RELEASE_PENDING
                    && !isLifecycleReleasePending())
                || nextAttemptAt.isAfter(now) || (leaseUntil != null && leaseUntil.isAfter(now))) return false;
        leaseToken = UUID.randomUUID().toString();
        leaseUntil = now.plus(duration);
        attempts++;
        return true;
    }

    public boolean isLifecycleReleasePending() {
        return creationState == CreationState.COMPLETED && "PENDING".equals(lifecycleReleaseState);
    }

    public void requireLifecycleRelease(String reason, Instant now) {
        if (creationState != CreationState.COMPLETED) throw new IllegalStateException("Creation is not completed");
        if (!"NONE".equals(lifecycleReleaseState)) return;
        lifecycleReleaseState = "PENDING";
        lifecycleReleaseReason = DomainValues.text(reason, 64);
        nextAttemptAt = now;
    }

    public void acknowledgeLifecycleRelease(Instant now) {
        if (!isLifecycleReleasePending()) throw new IllegalStateException("No pending lifecycle release");
        lifecycleReleaseState = "RELEASED";
        lifecycleReleasedAt = now;
        clearLease();
    }

    public boolean ownsLease(String token, Instant now) {
        return token != null && token.equals(leaseToken) && leaseUntil != null && leaseUntil.isAfter(now);
    }

    public void markReserveAttempted() {
        reserveAttempted = true;
    }

    public void complete(String response) {
        creationState = CreationState.COMPLETED;
        outcomeStatus = 201;
        responseJson = response;
        clearLease();
    }

    public void reject(int status, String code) {
        creationState = CreationState.REJECTED;
        outcomeStatus = status;
        outcomeCode = code;
        clearLease();
    }

    public void requireRelease(String code, Instant now) {
        creationState = CreationState.RELEASE_PENDING;
        outcomeCode = code;
        nextAttemptAt = now;
    }

    public void released() {
        creationState = CreationState.RELEASED;
        outcomeStatus = 409;
        clearLease();
    }

    public void retry(Instant now, Duration delay) {
        if (delay == null || delay.isNegative() || delay.isZero()) throw new IllegalArgumentException("Retry delay must be positive");
        nextAttemptAt = now.plus(delay);
        clearLease();
    }

    private void clearLease() {
        leaseToken = null;
        leaseUntil = null;
    }

    public static BookingClaim create(Long customerId, String key, String hash, Instant now) {
        BookingClaim claim = new BookingClaim();
        claim.customerId = DomainValues.positive(customerId);
        claim.idempotencyKey = DomainValues.text(key, 128);
        if (hash == null || !hash.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Expected lowercase SHA-256 hash");
        }
        claim.requestHash = hash;
        claim.bookingReference = UUID.randomUUID().toString();
        claim.createdAt = Objects.requireNonNull(now);
        return claim;
    }

}
