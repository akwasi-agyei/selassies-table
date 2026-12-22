package com.selassies.table;

import com.selassies.table.repository.ReservationRepository;
import com.selassies.table.repository.ReservationRepository.Action;
import com.selassies.table.repository.ReservationRepository.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BookingApiTest {
    private static final String PATH = "/api/tables/{tableId}/reservations";
    private static final String KEY = "Idempotency-Key";
    private static final String BODY = """
            {"date":"2027-06-18","time":"19:30","partySize":3,"guestName":"Demo Guest","phone":"0200000000"}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private ReservationRepository reservations;

    private ResultActions book(String table, String key, String body) throws Exception {
        return mvc.perform(post(PATH, table).header(KEY, key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void retryReturnsOriginalConfirmationAndCreatesOnlyOneBooking() throws Exception {
        var first = book("3", "first", BODY).andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/reservations/3"))
                .andExpect(jsonPath("$.id").value(3)).andReturn().getResponse();
        book("3", "first", BODY).andExpect(status().isOk())
                .andExpect(header().string("Location", first.getHeader("Location")))
                .andExpect(content().string(first.getContentAsString()));
        mvc.perform(get("/api/reservations").param("date", "2027-06-18"))
                .andExpect(jsonPath("$.length()").value(1));
        assertThat(reservations.historyFor(3L)).hasSize(1);
    }

    @Test
    void distinguishesKeyMisuseFromAnOccupiedSlot() throws Exception {
        book("3", "first", BODY).andExpect(status().isCreated());
        book("3", "first", BODY.replace("19:30", "20:00")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Idempotency-Key already used for a different booking"));
        book("4", "first", BODY).andExpect(status().isConflict());
        book("3", "second", BODY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Table is already reserved for this slot"));
        book("2", "second", BODY.replace("2027-06-18", "2026-12-12").replace("19:30", "19:00"))
                .andExpect(status().isConflict());
        assertThat(reservations.findAll()).hasSize(3);
        book("4", "second", BODY).andExpect(status().isCreated());
    }

    @Test
    void rejectsOversizedPartyAndAcceptsExactCapacityWithSameKey() throws Exception {
        book("1", "capacity", BODY).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.partySize").value("Table seats at most 2"));
        assertThat(reservations.findReceipt("capacity")).isEmpty();
        book("1", "capacity", BODY.replace(":3,", ":2,")).andExpect(status().isCreated());
    }

    @Test
    void rejectsInvalidInputWithoutSaving() throws Exception {
        book("99", "invalid", BODY).andExpect(status().isNotFound()).andExpect(jsonPath("$.fields").isEmpty());
        book("abc", "invalid", BODY).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.tableId").exists());
        mvc.perform(post(PATH, 3).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        book("3", "bad key", BODY).andExpect(status().isBadRequest());
        book("3", "invalid", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").exists()).andExpect(jsonPath("$.fields.time").exists())
                .andExpect(jsonPath("$.fields.partySize").exists()).andExpect(jsonPath("$.fields.phone").exists())
                .andExpect(jsonPath("$.fields.guestName").exists());
        book("3", "invalid", BODY.replace("19:30", "bad")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.time").exists());
        book("3", "invalid", "{").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.body").exists());
        assertThat(reservations.findAll()).hasSize(2);
    }

    @Test
    void lateRetryPreservesHistoryWithoutRestoringCancelledBooking() throws Exception {
        var original = book("3", "original", BODY).andExpect(status().isCreated()).andReturn().getResponse();
        String changed = BODY.replace("{", "{\"tableId\":3,").replace("19:30", "20:00");
        mvc.perform(put("/api/reservations/3").contentType(MediaType.APPLICATION_JSON).content(changed))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/reservations/3")).andExpect(status().isNoContent());
        book("3", "original", BODY).andExpect(status().isOk())
                .andExpect(content().string(original.getContentAsString()));
        mvc.perform(get("/api/reservations/3")).andExpect(status().isNotFound());
        var history = reservations.historyFor(3L);
        assertThat(history).extracting(Event::action).containsExactly(Action.CREATED, Action.UPDATED, Action.CANCELLED);
        assertThat(history).extracting(e -> e.snapshot().getTime().toString()).containsExactly("19:30", "20:00", "20:00");
        book("3", "new", BODY.replace("19:30", "20:00")).andExpect(status().isCreated());
    }

    @ParameterizedTest
    @ValueSource(strings = {"first", "other"})
    void simultaneousRequestsCreateOnlyOneReservation(String secondKey) throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = List.of("first", secondKey).stream().map(key -> pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return book("3", key, BODY).andReturn().getResponse().getStatus();
            })).toList();
            assertThat(List.of(results.getFirst().get(10, TimeUnit.SECONDS),
                    results.getLast().get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, secondKey.equals("first") ? 200 : 409);
        }
        assertThat(reservations.findByDate(LocalDate.of(2027, 6, 18))).hasSize(1);
        assertThat(reservations.historyFor(3L)).hasSize(1);
    }
}
