package com.selassies.table.controller;

import com.selassies.table.dto.BookingRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.InvalidBookingException;
import com.selassies.table.service.ReservationService;
import com.selassies.table.web.GlobalExceptionHandler.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.regex.Pattern;

@RestController
public class BookingController {
    private static final String KEY = "Idempotency-Key";
    private static final String KEY_FORMAT = "[A-Za-z0-9_-]{1,128}";
    private final ReservationService service;

    public BookingController(ReservationService service) {
        this.service = service;
    }

    @PostMapping("/api/tables/{tableId}/reservations")
    @Operation(summary = "Reserve an exact local date and time at a table",
            description = "Use one random key per booking. Repeat the same input and key to recover the "
                    + "original confirmation, even after edits or cancellation. Keys reset on restart.")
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
    public ResponseEntity<ReservationResponse> book(
            @Parameter(schema = @Schema(type = "integer", format = "int64", minimum = "1"))
            @PathVariable String tableId,
            @Parameter(required = true, schema = @Schema(pattern = "^" + KEY_FORMAT + "$"))
            @RequestHeader(value = KEY, required = false) String key,
            @Valid @RequestBody BookingRequest request) {
        if (key == null || !Pattern.matches(KEY_FORMAT, key)) {
            throw new InvalidBookingException(KEY, "Supply one key of 1–128 letters, digits, underscores or hyphens");
        }
        var result = service.book(positiveId(tableId), key, request);
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/reservations/{id}").buildAndExpand(result.reservation().id()).toUri();
        return ResponseEntity.status(result.replayed() ? 200 : 201).location(location).body(result.reservation());
    }

    private long positiveId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // Both malformed and out-of-range IDs use the same field error.
        }
        throw new InvalidBookingException("tableId", "Supply a positive integer");
    }
}
