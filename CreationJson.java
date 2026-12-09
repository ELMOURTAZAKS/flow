package com.ticketflow.booking_service.creation;

import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashSet;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("${booking.creation.enabled:false} or ${booking.kafka.payments.enabled:false}")
public class CreationJson {
    private final ObjectMapper mapper;
    private final Validator validator;

    public CreateBookingRequest request(JsonNode json) {
        final CreateBookingRequest request;
        try {
            request = mapper.readerFor(CreateBookingRequest.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(json);
        } catch (RuntimeException invalid) {
            throw new CreationProblem(400, "invalid_request");
        }
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new CreationProblem(400, "invalid_request");
        }
        var tiers = new HashSet<Long>();
        for (var line : request.lines()) {
            if (!tiers.add(line.ticketTierId())) {
                throw new CreationProblem(400, "duplicate_tier");
            }
        }
        return new CreateBookingRequest(request.eventId(),
                request.lines().stream().sorted(Comparator.comparing(CreateBookingRequest.Line::ticketTierId)).toList());
    }

    public CreateBookingRequest storedRequest(String value) {
        return mapper.readValue(value, CreateBookingRequest.class);
    }
    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }
    public String hash(CreateBookingRequest request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(("v1\n" + write(request)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
