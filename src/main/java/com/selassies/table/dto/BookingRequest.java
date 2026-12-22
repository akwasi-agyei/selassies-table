package com.selassies.table.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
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
        @NotBlank String phone) {

    // Keep the original endpoints' number binding unchanged.
    public static final class PartySizeDeserializer extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Integer.class, "Expected an integer party size");
            }
            return parser.getIntValue();
        }
    }
}
