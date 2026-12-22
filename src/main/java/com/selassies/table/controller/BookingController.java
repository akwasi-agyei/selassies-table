package com.selassies.table.controller;

import com.selassies.table.dto.BookingRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import static com.selassies.table.service.ReservationService.IDEMPOTENCY_KEY_HEADER;
import static com.selassies.table.service.ReservationService.IDEMPOTENCY_KEY_PATTERN;

@RestController
public class BookingController {
    private final ReservationService service;

    public BookingController(ReservationService service) {
        this.service = service;
    }

    @PostMapping("/api/tables/{tableId}/reservations")
    @Operation(summary = "Reserve a table for a local date and whole minute",
            description = "Use one random key per booking. Repeat the same input and key to recover the "
                    + "original confirmation, even after edits or cancellation. Keys reset on restart.")
    @BookingResponses
    public ResponseEntity<ReservationResponse> book(
            @Parameter(description = "Positive table ID")
            @PathVariable Long tableId,
            @Parameter(required = true, schema = @Schema(pattern = "^" + IDEMPOTENCY_KEY_PATTERN + "$"))
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String key,
            @Valid @RequestBody BookingRequest request) {
        var result = service.book(tableId, key, request);
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/reservations/{id}").buildAndExpand(result.reservation().id()).toUri();
        return ResponseEntity.status(result.replayed() ? 200 : 201).location(location).body(result.reservation());
    }
}
