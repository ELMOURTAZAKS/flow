package com.ticketflow.booking_service.repositorys;

import com.ticketflow.booking_service.entities.BookingInbox;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingInboxRepository extends JpaRepository<BookingInbox, Long> {
    Optional<BookingInbox> findByConsumerNameAndEventId(String consumer, String eventId);
    long countByOutcome(String outcome);
}
