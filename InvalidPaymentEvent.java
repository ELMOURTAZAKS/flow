package com.ticketflow.booking_service.kafka;

public class InvalidPaymentEvent extends RuntimeException {
    public InvalidPaymentEvent() { super("Invalid draft payment event"); }
}
