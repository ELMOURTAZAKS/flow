package com.ticketflow.booking_service.kafka;

import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.*;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "booking.kafka.payments.enabled", havingValue = "true")
public class PaymentJson {
    private final ObjectMapper json;
    private final Validator validator;

    public Payment read(String key, byte[] bytes, String expectedType) {
        try {
            var envelope = decode(bytes, Envelope.class);
            if (envelope.schemaVersion() != 1 || !expectedType.equals(envelope.type())
                    || !key.equals(envelope.aggregateId().toString())) throw new InvalidPaymentEvent();
            String reference; UUID attempt; BigDecimal amount = null; String currency = null; String paymentRef = null;
            boolean terminal = false;
            if ("PaymentSucceeded".equals(expectedType)) {
                var payload = decode(json.writeValueAsBytes(envelope.payload()), Succeeded.class);
                reference = payload.bookingReference(); attempt = payload.paymentAttemptId();
                amount = payload.paidAmount(); currency = payload.currency(); paymentRef = payload.paymentReference();
            } else {
                var payload = decode(json.writeValueAsBytes(envelope.payload()), Failed.class);
                reference = payload.bookingReference(); attempt = payload.paymentAttemptId(); terminal = payload.terminal();
            }
            if (!key.equals(reference)) throw new InvalidPaymentEvent();
            String canonical = json.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(json.convertValue(envelope, java.util.Map.class));
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
            return new Payment(envelope.eventId().toString(), expectedType, key, attempt.toString(), envelope.correlationId(),
                    amount, currency, paymentRef, terminal, hash, canonical);
        } catch (InvalidPaymentEvent invalid) { throw invalid; }
        catch (Exception invalid) { throw new InvalidPaymentEvent(); }
    }

    private <T> T decode(byte[] bytes, Class<T> type) {
        T value = json.readerFor(type).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(bytes);
        if (value == null || !validator.validate(value).isEmpty()) throw new InvalidPaymentEvent();
        return value;
    }

    public record Envelope(@NotNull UUID eventId, @NotBlank String type, int schemaVersion, @NotNull Instant occurredAt,
            @NotNull UUID aggregateId, @NotBlank @Size(max = 64) String correlationId, @NotNull JsonNode payload) {}
    public record Succeeded(@NotBlank String bookingReference, @NotNull UUID paymentAttemptId,
            @NotNull @DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal paidAmount,
            @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotBlank @Size(max = 128) String paymentReference, @NotNull Instant paidAt) {}
    public record Failed(@NotBlank String bookingReference, @NotNull UUID paymentAttemptId,
            @NotNull Boolean terminal, @NotBlank @Size(max = 64) String failureCode) {}
    public record Payment(String id, String type, String reference, String attempt, String correlation,
            BigDecimal amount, String currency, String paymentReference, boolean terminal, String hash, String json) {}
}
