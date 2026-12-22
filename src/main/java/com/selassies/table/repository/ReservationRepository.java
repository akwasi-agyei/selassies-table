package com.selassies.table.repository;

import com.selassies.table.model.Reservation;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ReservationRepository {

    public enum Action { CREATED, UPDATED, CANCELLED }
    public record Event(Instant timestamp, Action action, Reservation snapshot) {}

    // All mutable state uses the repository monitor. Retain events and receipts for this run
    // so a late retry cannot recreate a cancelled reservation.
    private final Map<Long, Reservation> store = new HashMap<>();
    private final List<Event> history = new ArrayList<>();
    private final Map<String, Reservation> receipts = new HashMap<>();
    private long sequence;

    public ReservationRepository() {
        save(new Reservation(null, 2L, LocalDate.of(2026, 12, 12), LocalTime.of(19, 0), 4, "Ama Owusu", "0000000000"));
        save(new Reservation(null, 1L, LocalDate.of(2026, 12, 12), LocalTime.of(20, 0), 2, "Kofi Mensah", "0000000001"));
    }

    public synchronized List<Reservation> findAll() {
        return store.values().stream().sorted(Comparator.comparing(Reservation::getId)).toList();
    }

    public synchronized List<Reservation> findByDate(LocalDate date) {
        return store.values().stream()
                .filter(reservation -> reservation.getDate().equals(date))
                .sorted(Comparator.comparing(Reservation::getId))
                .toList();
    }

    public synchronized Optional<Reservation> findById(Long id) { return Optional.ofNullable(store.get(id)); }

    public synchronized List<Event> historyFor(Long id) {
        return history.stream().filter(event -> event.snapshot().getId().equals(id)).toList();
    }

    public synchronized Optional<Reservation> findReceipt(String key) {
        return Optional.ofNullable(receipts.get(key));
    }

    public synchronized void rememberReceipt(String key, Reservation original) {
        receipts.put(key, original);
    }

    public synchronized Reservation save(Reservation r) {
        Long id = r.getId() != null ? r.getId() : ++sequence;
        Reservation saved = new Reservation(id, r.getTableId(), r.getDate(), r.getTime(),
                r.getPartySize(), r.getGuestName(), r.getPhone());
        Action action = r.getId() == null ? Action.CREATED : Action.UPDATED;
        history.add(new Event(Instant.now(), action, saved));
        store.put(id, saved);
        return saved;
    }

    public synchronized void deleteById(Long id) {
        Reservation removed = store.remove(id);
        if (removed != null) {
            history.add(new Event(Instant.now(), Action.CANCELLED, removed));
        }
    }
}
