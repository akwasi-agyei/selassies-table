package com.selassies.table.service;

import com.selassies.table.dto.BookingRequest;
import com.selassies.table.dto.ReservationRequest;
import com.selassies.table.dto.ReservationResponse;
import com.selassies.table.exception.BookingConflictException;
import com.selassies.table.exception.InvalidBookingException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.model.Reservation;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.regex.Pattern;

@Service
public class ReservationService {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_KEY_PATTERN = "[A-Za-z0-9_-]{1,128}";
    private static final Pattern VALID_KEY = Pattern.compile(IDEMPOTENCY_KEY_PATTERN);
    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;
    private final BookingWriteCoordinator writes;

    public ReservationService(ReservationRepository reservations, DiningTableRepository tables,
                              BookingWriteCoordinator writes) {
        this.reservations = reservations;
        this.tables = tables;
        this.writes = writes;
    }

    public List<ReservationResponse> list(LocalDate date) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream().map(ReservationService::toResponse).toList();
    }

    public ReservationResponse get(Long id) { return toResponse(find(id)); }

    public record BookingResult(ReservationResponse reservation, boolean replayed) {}

    public BookingResult book(Long tableId, String key, BookingRequest request) {
        validateBooking(tableId, key, request);
        return writes.write(() -> {
            var receipt = reservations.findReceipt(key);
            if (receipt.isPresent()) {
                return replayOrReject(receipt.get(), tableId, request);
            }

            checkAvailability(tableId, request);
            Reservation saved = reservations.save(new Reservation(null, tableId, request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            reservations.rememberReceipt(key, saved);
            return new BookingResult(toResponse(saved), false);
        });
    }

    private void validateBooking(Long tableId, String key, BookingRequest request) {
        if (tableId == null || tableId < 1) {
            throw new InvalidBookingException("tableId", "Supply a positive integer");
        }
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new InvalidBookingException(IDEMPOTENCY_KEY_HEADER,
                    "Supply one key of 1 to 128 letters, digits, underscores or hyphens");
        }
        if (!request.time().equals(request.time().truncatedTo(ChronoUnit.MINUTES))) {
            throw new InvalidBookingException("time", "Specify a whole minute, for example 19:30");
        }
    }

    private void logRejection(String reason, Long tableId, BookingRequest request) {
        log.warn("Booking rejected reason={} table={} date={} slot={}",
                reason, tableId, request.date(), request.time());
    }

    private void checkAvailability(Long tableId, BookingRequest request) {
        var table = tables.findById(tableId)
                .orElseThrow(() -> new NotFoundException("Table " + tableId + " not found"));
        if (request.partySize() > table.getSeats()) {
            logRejection("capacity", tableId, request);
            throw new InvalidBookingException("partySize", "Table seats at most " + table.getSeats());
        }
        boolean occupied = reservations.findByDate(request.date()).stream()
                .anyMatch(r -> r.getTableId().equals(tableId)
                        && r.getTime().truncatedTo(ChronoUnit.MINUTES).equals(request.time()));
        if (occupied) {
            logRejection("occupied", tableId, request);
            throw new BookingConflictException("Table is already reserved for this slot");
        }
    }

    private BookingResult replayOrReject(Reservation original, Long tableId, BookingRequest request) {
        var previous = new BookingRequest(original.getDate(), original.getTime(), original.getPartySize(),
                original.getGuestName(), original.getPhone());
        if (!original.getTableId().equals(tableId) || !previous.equals(request)) {
            logRejection("key mismatch", tableId, request);
            throw new BookingConflictException("Idempotency-Key already used for a different booking");
        }
        return new BookingResult(toResponse(original), true);
    }

    public ReservationResponse create(ReservationRequest request) {
        return writes.write(() -> {
            requireTable(request.tableId());
            Reservation saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        });
    }

    public ReservationResponse update(Long id, ReservationRequest request) {
        return writes.write(() -> {
            find(id);
            requireTable(request.tableId());
            Reservation saved = reservations.save(new Reservation(id, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        });
    }

    public void delete(Long id) {
        writes.write(() -> {
            find(id);
            reservations.deleteById(id);
        });
    }

    private Reservation find(Long id) {
        return reservations.findById(id).orElseThrow(() -> new NotFoundException("Reservation " + id + " not found"));
    }

    private void requireTable(Long tableId) {
        if (!tables.existsById(tableId)) {
            throw new NotFoundException("Table " + tableId + " not found");
        }
    }

    static ReservationResponse toResponse(Reservation r) {
        return new ReservationResponse(r.getId(), r.getTableId(), r.getDate(), r.getTime(),
                r.getPartySize(), r.getGuestName(), r.getPhone());
    }
}
