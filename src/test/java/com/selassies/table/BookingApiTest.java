package com.selassies.table;

import com.selassies.table.controller.BookingController;
import com.selassies.table.controller.ReservationController;
import com.selassies.table.controller.TableController;
import com.selassies.table.repository.DiningTableRepository;
import com.selassies.table.repository.ReservationRepository;
import com.selassies.table.repository.ReservationRepository.Action;
import com.selassies.table.repository.ReservationRepository.Event;
import com.selassies.table.service.BookingWriteCoordinator;
import com.selassies.table.service.ReservationService;
import com.selassies.table.service.TableService;
import com.selassies.table.web.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BookingApiTest {
    private static final String PATH = "/api/tables/{tableId}/reservations";
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String BODY = """
            {"date":"2027-06-18","time":"19:30","partySize":3,"guestName":"Demo Guest","phone":"0000000000"}
            """;

    private final ObjectMapper mapper = new ObjectMapper();
    private final ReservationRepository reservations = new ReservationRepository();
    private MockMvc mvc;

    @BeforeEach
    void setUpApi() {
        var tables = new DiningTableRepository();
        var writes = new BookingWriteCoordinator();
        var service = new ReservationService(reservations, tables, writes);
        mvc = MockMvcBuilders.standaloneSetup(new BookingController(service),
                        new ReservationController(service), new TableController(new TableService(tables, writes)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private ObjectNode booking() {
        return (ObjectNode) mapper.readTree(BODY);
    }

    private void assertRejected(ObjectNode input, String field) throws Exception {
        book("3", "invalid", input.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields." + field).exists())
                .andExpect(jsonPath("$.status").value(400));
        assertThat(reservations.findReceipt("invalid")).isEmpty();
        assertThat(reservations.findAll()).hasSize(2);
    }

    private ResultActions book(String table, String key, String body) throws Exception {
        return mvc.perform(post(PATH, table).header(IDEMPOTENCY_KEY_HEADER, key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void retryReturnsOriginalConfirmationAndCreatesOnlyOneBooking() throws Exception {
        var result = book("3", "first", BODY).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3)).andReturn();
        var first = result.getResponse();
        var base = ServletUriComponentsBuilder.fromContextPath(result.getRequest()).build().toUriString();
        assertThat(first.getHeader("Location")).isEqualTo(base + "/api/reservations/3");
        book("3", "first", BODY).andExpect(status().isOk())
                .andExpect(header().string("Location", first.getHeader("Location")))
                .andExpect(content().string(first.getContentAsString()));
        mvc.perform(get("/api/reservations").param("date", "2027-06-18"))
                .andExpect(jsonPath("$.length()").value(1));
        assertThat(reservations.historyFor(3L)).hasSize(1);
    }

    @Test
    void refusesChangedInputForAnExistingKey() throws Exception {
        book("3", "first", BODY).andExpect(status().isCreated());
        book("3", "first", booking().put("time", "20:00").toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Idempotency-Key already used for a different booking"));
        book("4", "first", BODY).andExpect(status().isConflict());
        assertThat(reservations.findAll()).hasSize(3);
    }

    @Test
    void occupiedSlotLeavesKeyFreeForAnotherTable() throws Exception {
        book("3", "first", BODY).andExpect(status().isCreated());
        book("3", "second", BODY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Table is already reserved for this slot"));
        book("4", "second", BODY).andExpect(status().isCreated());
    }

    @Test
    void legacyReservationOccupiesItsWholeMinute() throws Exception {
        var legacy = booking().put("tableId", 3).put("time", "19:30:45.123");
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(legacy.toString()))
                .andExpect(status().isCreated());
        book("3", "same-minute", BODY).andExpect(status().isConflict());
        book("3", "next-minute", booking().put("time", "19:31").toString()).andExpect(status().isCreated());
    }

    @Test
    void sameTimeOnAnotherDateIsFree() throws Exception {
        book("3", "first", BODY).andExpect(status().isCreated());
        book("3", "next-day", booking().put("date", "2027-06-19").toString()).andExpect(status().isCreated());
    }

    @Test
    void reorderedFieldsAndEquivalentTimeReplayTheOriginal() throws Exception {
        book("3", "first", BODY).andExpect(status().isCreated());
        String reordered = """
                {"phone":"0000000000","guestName":"Demo Guest","partySize":3,"time":"19:30:00","date":"2027-06-18"}
                """;
        book("3", "first", reordered).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(3));
        assertThat(reservations.historyFor(3L)).hasSize(1);
    }

    @Test
    void rejectsOversizedPartyAndAcceptsExactCapacityWithSameKey() throws Exception {
        book("1", "capacity", BODY).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.partySize").value("Table seats at most 2"));
        assertThat(reservations.findReceipt("capacity")).isEmpty();
        book("1", "capacity", booking().put("partySize", 2).toString()).andExpect(status().isCreated());
    }

    @Test
    void unknownTableDoesNotClaimTheKey() throws Exception {
        book("99", "invalid", BODY).andExpect(status().isNotFound()).andExpect(jsonPath("$.fields").isEmpty());
        assertThat(reservations.findReceipt("invalid")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "999999999999999999999999"})
    void rejectsInvalidTableId(String id) throws Exception {
        book(id, "invalid", BODY).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.tableId").exists());
    }

    @Test
    void requiresOneKey() throws Exception {
        mvc.perform(post(PATH, 3).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        mvc.perform(post(PATH, 3).header(IDEMPOTENCY_KEY_HEADER, "one", "two").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bad key", "!"})
    void rejectsMalformedKey(String key) throws Exception {
        book("3", key, BODY).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
    }

    @Test
    void listsAllMissingFields() throws Exception {
        book("3", "invalid", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").exists()).andExpect(jsonPath("$.fields.time").exists())
                .andExpect(jsonPath("$.fields.partySize").exists()).andExpect(jsonPath("$.fields.phone").exists())
                .andExpect(jsonPath("$.fields.guestName").exists());
    }

    @Test
    void malformedJsonIdentifiesBody() throws Exception {
        book("3", "invalid", "{").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.body").exists());
    }

    @Test
    void rejectsFractionalSizeInsteadOfTruncatingToCapacity() throws Exception {
        book("1", "capacity", booking().put("partySize", 2.9).toString())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.partySize").exists());
        book("1", "capacity", booking().put("partySize", 2).toString()).andExpect(status().isCreated());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsNonPositiveSize(int size) throws Exception {
        assertRejected(booking().put("partySize", size), "partySize");
    }

    @ParameterizedTest
    @ValueSource(strings = {"phone", "guestName"})
    void rejectsBlankContactFields(String field) throws Exception {
        assertRejected(booking().put(field, "  "), field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"letters", "000000", "0000000000000000", "++0000000"})
    void rejectsInvalidPhoneOnBothRoutes(String phone) throws Exception {
        var body = booking().put("phone", phone);
        assertRejected(body, "phone");
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body.put("tableId", 3).toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.phone").exists());
        assertThat(reservations.findAll()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000000", "+000000000000000"})
    void acceptsPhoneLengthBoundaries(String phone) throws Exception {
        book("3", "phone", booking().put("phone", phone).toString()).andExpect(status().isCreated());
    }

    @Test
    void invalidDateFilterReturnsFieldError() throws Exception {
        mvc.perform(get("/api/reservations").param("date", "not-a-date"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fields.date").exists());
    }

    @Test
    void malformedLegacyBodyReturnsFieldError() throws Exception {
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.body").exists());
    }

    @Test
    void rejectsImpossibleDate() throws Exception {
        assertRejected(booking().put("date", "2027-02-30"), "date");
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad", "19:30:01", "19:30:00.123456789"})
    void requiresWholeMinutes(String time) throws Exception {
        assertRejected(booking().put("time", time), "time");
    }

    @Test
    void replayAfterEditLeavesCurrentBookingUntouched() throws Exception {
        var first = book("3", "original", BODY).andExpect(status().isCreated()).andReturn().getResponse();
        editReservation();
        book("3", "original", BODY).andExpect(status().isOk()).andExpect(content().string(first.getContentAsString()));
        mvc.perform(get("/api/reservations/3")).andExpect(jsonPath("$.time").value("20:00:00"));
        assertThat(reservations.historyFor(3L)).hasSize(2);
    }

    private void editReservation() throws Exception {
        var changed = booking().put("tableId", 3).put("time", "20:00");
        mvc.perform(put("/api/reservations/3").contentType(MediaType.APPLICATION_JSON).content(changed.toString()))
                .andExpect(status().isOk());
    }

    @Test
    void lateRetryPreservesHistoryWithoutRestoringCancelledBooking() throws Exception {
        var original = book("3", "original", BODY).andExpect(status().isCreated()).andReturn().getResponse();
        editReservation();
        mvc.perform(delete("/api/reservations/3")).andExpect(status().isNoContent());
        book("3", "original", BODY).andExpect(status().isOk())
                .andExpect(content().string(original.getContentAsString()));
        mvc.perform(get("/api/reservations/3")).andExpect(status().isNotFound());
        var history = reservations.historyFor(3L);
        assertThat(history).extracting(Event::action).containsExactly(Action.CREATED, Action.UPDATED, Action.CANCELLED);
        assertThat(history).extracting(e -> e.snapshot().getTime().toString()).containsExactly("19:30", "20:00", "20:00");
        book("3", "new", booking().put("time", "20:00").toString()).andExpect(status().isCreated());
    }

    @Test
    void concurrentSeatChangeAndBookingRespectEitherWriteOrder() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var edit = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(put("/api/tables/3").contentType(MediaType.APPLICATION_JSON).content("""
                        {"label":"T3","seats":2,"area":"Main floor"}
                        """)).andReturn().getResponse().getStatus();
            });
            var booking = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return book("3", "race", BODY).andReturn().getResponse().getStatus();
            });
            assertThat(edit.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            int result = booking.get(10, TimeUnit.SECONDS);
            assertThat(result).isIn(201, 400);
            assertThat(reservations.findReceipt("race").isPresent()).isEqualTo(result == 201);
            assertThat(reservations.historyFor(3L)).hasSize(result == 201 ? 1 : 0);
            book("3", "race", BODY).andExpect(status().is(result == 201 ? 200 : 400));
        }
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
