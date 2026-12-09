package com.ticketflow.booking_service.kafka;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "booking.kafka.payments.enabled", havingValue = "true")
public class PaymentListener {
    private final PaymentJson json;
    private final PaymentProcessor payments;

    @KafkaListener(id = "payment-succeeded", topics = "${booking.kafka.succeeded-topic}", groupId = "${booking.kafka.group-id}",
            containerFactory = "paymentListenerFactory")
    public void succeeded(ConsumerRecord<String, byte[]> record) {
        payments.process(json.read(record.key(), record.value(), "PaymentSucceeded"));
    }

    @KafkaListener(id = "payment-failed", topics = "${booking.kafka.failed-topic}", groupId = "${booking.kafka.group-id}",
            containerFactory = "paymentListenerFactory")
    public void failed(ConsumerRecord<String, byte[]> record) {
        payments.process(json.read(record.key(), record.value(), "PaymentFailed"));
    }
}
