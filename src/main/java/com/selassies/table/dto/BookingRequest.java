package com.selassies.table.dto;

import com.selassies.table.web.json.PartySizeDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.LocalDate;
import java.time.LocalTime;

public record BookingRequest(
        @NotNull LocalDate date,
        @Schema(description = "Restaurant local time on a whole minute", example = "19:30")
        @NotNull LocalTime time,
        @JsonDeserialize(using = PartySizeDeserializer.class)
        @NotNull @Min(1) Integer partySize,
        @NotBlank String guestName,
        @NotBlank
        @Pattern(regexp = ReservationFields.PHONE_PATTERN, message = ReservationFields.PHONE_MESSAGE)
        String phone) {}
