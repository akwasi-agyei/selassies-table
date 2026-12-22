package com.selassies.table.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;
import java.time.LocalTime;

public record ReservationRequest(
        @NotNull Long tableId,
        @NotNull LocalDate date,
        @NotNull LocalTime time,
        @Min(1) int partySize,
        @NotBlank String guestName,
        @NotBlank
        @Pattern(regexp = ReservationFields.PHONE_PATTERN, message = ReservationFields.PHONE_MESSAGE)
        String phone) {
}
