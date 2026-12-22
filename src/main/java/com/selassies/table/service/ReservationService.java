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
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class ReservationService {

    private final ReservationRepository reservations;
    private final DiningTableRepository tables;

    public ReservationService(ReservationRepository reservations, DiningTableRepository tables) {
        this.reservations = reservations;
        this.tables = tables;
    }

    public List<ReservationResponse> list(LocalDate date) {
        List<Reservation> found = date == null ? reservations.findAll() : reservations.findByDate(date);
        return found.stream().map(ReservationService::toResponse).toList();
    }

    public ReservationResponse get(Long id) { return toResponse(find(id)); }

    public record BookingResult(ReservationResponse reservation, boolean replayed) {}

    // Both services lock the same table repository through each check and write.
    public BookingResult book(Long tableId, String key, BookingRequest request) {
        synchronized (tables) {
            if (!request.time().equals(request.time().truncatedTo(ChronoUnit.MINUTES))) {
                throw new InvalidBookingException("time", "Specify a whole minute, for example 19:30");
            }
            var receipt = reservations.findReceipt(key);
            if (receipt.isPresent()) {
                return replay(receipt.get(), tableId, request);
            }

            checkAvailability(tableId, request);
            Reservation saved = reservations.save(new Reservation(null, tableId, request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            reservations.rememberReceipt(key, saved);
            return new BookingResult(toResponse(saved), false);
        }
    }

    private void checkAvailability(Long tableId, BookingRequest request) {
        var table = tables.findById(tableId)
                .orElseThrow(() -> new NotFoundException("Table " + tableId + " not found"));
        if (request.partySize() > table.getSeats()) {
            throw new InvalidBookingException("partySize", "Table seats at most " + table.getSeats());
        }
        boolean occupied = reservations.findByDate(request.date()).stream()
                .anyMatch(r -> r.getTableId().equals(tableId)
                        && r.getTime().truncatedTo(ChronoUnit.MINUTES).equals(request.time()));
        if (occupied) {
            throw new BookingConflictException("Table is already reserved for this slot");
        }
    }

    private BookingResult replay(Reservation original, Long tableId, BookingRequest request) {
        var previous = new BookingRequest(original.getDate(), original.getTime(), original.getPartySize(),
                original.getGuestName(), original.getPhone());
        if (!original.getTableId().equals(tableId) || !previous.equals(request)) {
            throw new BookingConflictException("Idempotency-Key already used for a different booking");
        }
        return new BookingResult(toResponse(original), true);
    }

    public ReservationResponse create(ReservationRequest request) {
        synchronized (tables) {
            requireTable(request.tableId());
            Reservation saved = reservations.save(new Reservation(null, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        }
    }

    public ReservationResponse update(Long id, ReservationRequest request) {
        synchronized (tables) {
            find(id);
            requireTable(request.tableId());
            Reservation saved = reservations.save(new Reservation(id, request.tableId(), request.date(),
                    request.time(), request.partySize(), request.guestName(), request.phone()));
            return toResponse(saved);
        }
    }

    public void delete(Long id) {
        synchronized (tables) {
            find(id);
            reservations.deleteById(id);
        }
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
