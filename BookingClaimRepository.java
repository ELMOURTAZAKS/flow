package com.ticketflow.booking_service.repositorys;

import com.ticketflow.booking_service.entities.BookingClaim;
import java.util.Optional;
import java.util.List;
import java.time.Instant;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingClaimRepository extends JpaRepository<BookingClaim, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BookingClaim c where c.id = :id")
    Optional<BookingClaim> lockById(@Param("id") Long id);

    @Query("select c.id from BookingClaim c where c.normalizedRequest is not null"
            + " and (c.lifecycleReleaseState = 'PENDING' or c.creationState in (com.ticketflow.booking_service.entities.CreationState.PROCESSING,"
            + " com.ticketflow.booking_service.entities.CreationState.RELEASE_PENDING))"
            + " and c.nextAttemptAt <= :now and (c.leaseUntil is null or c.leaseUntil <= :now)"
            + " order by c.nextAttemptAt, c.id")
    List<Long> due(@Param("now") Instant now, Pageable limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BookingClaim c where c.bookingReference = :reference")
    Optional<BookingClaim> lockByReference(@Param("reference") String reference);

    @Query("select count(c) from BookingClaim c where c.creationState = com.ticketflow.booking_service.entities.CreationState.RELEASE_PENDING or c.lifecycleReleaseState = 'PENDING'")
    long countPendingReleases();

    long countByCreationState(com.ticketflow.booking_service.entities.CreationState state);

    Optional<BookingClaim> findByCustomerIdAndIdempotencyKey(Long customerId, String idempotencyKey);
}
