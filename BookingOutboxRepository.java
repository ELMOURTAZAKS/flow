package com.ticketflow.booking_service.repositorys;

import com.ticketflow.booking_service.entities.BookingOutbox;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface BookingOutboxRepository extends JpaRepository<BookingOutbox, String> {
    long countByBookingReference(String bookingReference);
    long countByPublishedAtIsNull();
    @Query("select min(o.occurredAt) from BookingOutbox o where o.publishedAt is null")
    Optional<Instant> oldestPending();
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BookingOutbox o where o.eventId = :id")
    Optional<BookingOutbox> lockById(@Param("id") String id);
    @Query("select o.eventId from BookingOutbox o where o.publishedAt is null and o.nextAttemptAt <= :now"
            + " and (o.leaseUntil is null or o.leaseUntil <= :now)"
            + " and not exists (select p from BookingOutbox p where p.bookingReference = o.bookingReference"
            + " and p.publicationOrder < o.publicationOrder and p.publishedAt is null) order by o.publicationOrder")
    List<String> due(@Param("now") Instant now, Pageable limit);
    @Query("select count(p) from BookingOutbox p where p.bookingReference = :reference"
            + " and p.publicationOrder < :sequence and p.publishedAt is null")
    long unpublishedBefore(@Param("reference") String reference, @Param("sequence") long sequence);
}
