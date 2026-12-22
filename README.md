# Selassie's Table: Reservations API

Starter repository for the **Spring Web Fundamentals** applied lab. Read the lab
brief alongside this repository; it explains the business, what you must deliver,
and how your work is assessed.

## What this is

The working, layered Spring Boot API (Spring Boot 4.1, JDK 21) that Selassie's Table's
booking app uses today: controller, service and repository layers, request and response
DTOs with validation, and a global error handler. It stores data in memory. Restarting restores the starter fixtures and clears reservation history and retry keys. Run a single instance for the lab.

## Running it

Needs JDK 21 and Maven.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn test                 # runs the existing tests
```

The API description is at `http://localhost:8080/swagger-ui.html`.

## The endpoints today

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/tables` | List the tables |
| GET | `/api/tables/{id}` | Fetch one table |
| POST | `/api/tables` | Add a table |
| PUT | `/api/tables/{id}` | Change a table |
| DELETE | `/api/tables/{id}` | Remove a table |
| GET | `/api/reservations` | List reservations (optional `?date=YYYY-MM-DD`) |
| GET | `/api/reservations/{id}` | Fetch one reservation |
| POST | `/api/reservations` | Make a reservation |
| PUT | `/api/reservations/{id}` | Change a reservation |
| DELETE | `/api/reservations/{id}` | Cancel a reservation |

The booking app depends on these endpoints, and the existing tests describe how they
behave today. Both must still hold when you are done.

## What to hand in

See the lab brief. You will talk through your work in a live review.

## Retry-safe reservations

Use `POST /api/tables/{tableId}/reservations` for new bookings. The existing
`POST /api/reservations` still works without a key and retains its original
rules. It can still create overlaps. The new endpoint checks active bookings
from both routes.

Run this twice against a fresh server to simulate losing a confirmation.

```bash
curl -i http://localhost:8080/api/tables/3/reservations \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-booking' \
  -d '{"date":"2027-06-18","time":"19:30","partySize":3,"guestName":"Demo Guest","phone":"0200000000"}'
```

The first response is 201. Repeating it gives 200 with the same reservation
and Location. A different key for that occupied slot gives 409. For a real
client, generate a fresh random key for each booking and retain it on timeout.

### Why the service checks the key first

After a timeout, checking availability first would reject a diner's own
successful booking. The service looks up the original confirmation first.
It compares the parsed details and table ID so reordering JSON properties
does not change the result. It serializes reservation writes on one service
instance. This trades some throughput for a simple guarantee that two
simultaneous requests cannot both pass the availability check.

The repository keeps timestamped snapshots on each creation, edit and
cancellation. The original confirmation stays separate from the active
booking. A late retry cannot undo an edit or cancellation. Memory use grows
with booking activity and the history lasts only for the current process.

### Additional improvement

A free table may still be too small. The new endpoint checks the selected
table's seat count and reports the limit in `fields.partySize` with HTTP 400.
The app can suggest another table before the guests arrive. A rejected
request leaves the slot and key available.

See [the design](DESIGN.md) for the status codes and future waitlist,
[the checked API contract](openapi.json) for the request and response schemas,
and [the test note](TESTING.md) for verification and limitations.
