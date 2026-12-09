package com.ticketflow.booking_service.creation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateBookingRequest(@NotNull @Positive Long eventId,
        @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Line> lines) {
    public record Line(@NotNull @Positive Long ticketTierId, @Min(1) @Max(100) int quantity) {}
}
