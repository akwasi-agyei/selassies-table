package com.selassies.table.controller;

import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.web.GlobalExceptionHandler.ApiError;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@ApiResponse(responseCode = "201", description = "Reservation created",
        headers = @Header(name = "Location", schema = @Schema(type = "string", format = "uri")),
        content = @Content(schema = @Schema(implementation = ReservationResponse.class)))
@ApiResponse(responseCode = "200", description = "Original confirmation replayed",
        headers = @Header(name = "Location", schema = @Schema(type = "string", format = "uri")),
        content = @Content(schema = @Schema(implementation = ReservationResponse.class)))
@ApiResponse(responseCode = "400", description = "Invalid input or party larger than the table. See fields.",
        content = @Content(schema = @Schema(implementation = ApiError.class)))
@ApiResponse(responseCode = "404", description = "Unknown table",
        content = @Content(schema = @Schema(implementation = ApiError.class)))
@ApiResponse(responseCode = "409", description = "Slot occupied or key reused for different input",
        content = @Content(schema = @Schema(implementation = ApiError.class)))
@interface BookingResponses {}
