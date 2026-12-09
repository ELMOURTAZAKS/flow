package com.ticketflow.booking_service.repositorys;

import com.ticketflow.booking_service.entities.Booking;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.bookingReference = :reference")
    Optional<Booking> lockByReference(@Param("reference") String reference);

    Optional<Booking> findByCustomerIdAndBookingReference(Long customerId, String bookingReference);
    Page<Booking> findByCustomerId(Long customerId, Pageable pageable);
    @Query("select b from Booking b left join fetch b.lines where b.customerId = :owner and b.bookingReference = :reference")
    Optional<Booking> findDetail(@Param("owner") Long owner, @Param("reference") String reference);
}
