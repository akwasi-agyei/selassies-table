package com.selassies.table.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;

public record BookingRequest(
        @NotNull LocalDate date,
        @NotNull LocalTime time,
        @NotNull @Min(1) Integer partySize,
        @NotBlank String guestName,
        @NotBlank String phone) {
}
