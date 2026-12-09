package com.ticketflow.booking_service.creation;

import com.ticketflow.booking_service.web.CorrelationIdFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import tools.jackson.databind.JsonNode;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "booking.creation.enabled", havingValue = "true")
public class CreationController {
    private final BookingCreationService creation;
    private final CreationJson json;

    @PostMapping("/api/v1/bookings")
    public ResponseEntity<String> create(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) String correlation,
            @RequestBody JsonNode body) {
        CreationResult result = creation.create(jwt.getSubject(), key, json.request(body), correlation);
        if (result.code() != null) {
            throw new CreationProblem(result.status(), result.code());
        }
        return ResponseEntity.status(result.status()).contentType(MediaType.APPLICATION_JSON).body(result.body());
    }
}
