# Selassie's Table: Reservations API

This Spring Boot 4.1 API manages restaurant tables and reservations. A diner
can safely retry a booking after a timeout, and staff can still use the original
CRUD endpoints. The lab uses a single running instance with in-memory storage.
Restarting restores the starter fixtures and clears all changes and retry keys.

## Running it

Use JDK 21 and Maven (tested with 3.10.1). Run commands from the repository root.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn clean verify         # run separately to test and package the API
```

The API description is at `http://localhost:8080/swagger-ui.html`.

### Updating the API description

`mvn clean verify` checks the running contract against `openapi.json` without
rewriting it. After an intentional contract change, start the updated API
with `mvn spring-boot:run`. In a second terminal, run
`mvn org.springdoc:springdoc-openapi-maven-plugin:generate`. This fetches
`/v3/api-docs` from the local server on port 8080 into `target/openapi.json`.
For a different port, append `-Dopenapi.port=9090` with the actual port.
Review the differences, copy the approved export to the repository root,
stop the server and run `mvn clean verify` again.

## Endpoints

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/tables` | List the tables |
| GET | `/api/tables/{id}` | Fetch one table |
| POST | `/api/tables` | Add a table |
| POST | `/api/tables/{tableId}/reservations` | Reserve with retry protection |
| PUT | `/api/tables/{id}` | Change a table |
| DELETE | `/api/tables/{id}` | Remove a table |
| GET | `/api/reservations` | List reservations (optional `?date=YYYY-MM-DD`) |
| GET | `/api/reservations/{id}` | Fetch one reservation |
| POST | `/api/reservations` | Make a reservation |
| PUT | `/api/reservations/{id}` | Change a reservation |
| DELETE | `/api/reservations/{id}` | Cancel a reservation |

## Retry-safe reservations

Use `POST /api/tables/{tableId}/reservations` for new bookings. The existing
`POST /api/reservations` still works without a key and retains its original
slot rules. It can still create overlaps. The new endpoint checks active bookings
from both routes. Choose a whole minute in restaurant local time. An existing
reservation at 19:30:45 blocks 19:30 for that table and date. New bookings
reject nonzero seconds and fractions. Send partySize as a positive JSON
integer. A value like 2.9 returns 400 and leaves the key and slot available.

Both reservation request formats require 7 to 15 phone digits with an optional
leading `+`. Clients that previously sent spaces, punctuation or arbitrary text
must send digits in this format. A rejected phone returns 400 with `fields.phone`.
Malformed IDs, invalid date filters and malformed JSON also use the shared
field-level error response.

Run this twice against a fresh server to simulate losing a confirmation.

```bash
curl -i http://localhost:8080/api/tables/3/reservations \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-booking' \
  -d '{"date":"2027-06-18","time":"19:30","partySize":3,"guestName":"Demo Guest","phone":"0000000000"}'
```

The first response is 201. Repeating it gives 200 with the same reservation
and Location. A different key for that occupied slot gives 409. For a real
client, generate a fresh random key for each booking and retain it on timeout.

### Why the service checks the key first

After a timeout, checking availability first would reject a diner's own
successful booking. The service looks up the original confirmation first.
It compares the parsed details and table ID so reordering JSON properties
does not change the result. Both services use one shared
`BookingWriteCoordinator` for writes. A seat change or deletion therefore cannot slip
between the capacity check and saving a reservation. If a booking succeeds
before a seat change, a retry still returns the original confirmation.
Serializing writes limits throughput but keeps the decision atomic within
one application instance.

The repository keeps timestamped snapshots on each creation, edit and
cancellation. The original confirmation stays separate from the active
booking. A late retry cannot undo an edit or cancellation. Memory use grows
with booking activity and the history lasts only for the current process.
A receipt references the original snapshot. Expiring it could turn a late retry
into a second booking after cancellation. For that reason the lab retains all
receipts and events for the run. Recovering after restart or bounding memory
without losing history would require durable storage outside this lab.

### Additional improvement

A free table may still be too small. The new endpoint checks the selected
table's seat count and reports the limit in `fields.partySize` with HTTP 400.
The app can suggest another table before the guests arrive. A rejected
request leaves the slot and key available.

See [the design](DESIGN.md) for the status codes and future waitlist,
[the checked API contract](openapi.json) for the request and response schemas,
and [the test note](TESTING.md) for verification and limitations.
