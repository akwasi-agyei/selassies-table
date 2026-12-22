# Reservation API test note

Run `mvn clean verify` in the project root with JDK 21. The local build with
Maven 3.10.1 passed 54 cases with no failures, errors or skips. The same
command runs on pushes and pull requests through GitHub Actions.

| Suite | Cases | Evidence |
| --- | ---: | --- |
| ReservationApiTest | 8 | Original CRUD behaviour, date filtering and errors |
| TableApiTest | 5 | Original table operations and validation |
| BookingApiTest | 40 | Retry safety, validation, capacity, conflicts, history and concurrency |
| OpenApiContractTest | 1 | Generated response codes, error schemas, Location headers and agreement with openapi.json |

## What the checks prove

The original 13 tests are unchanged. Each booking case uses standalone MockMvc with
fresh repositories, the real services and the shared exception handler.
The original tests and the OpenAPI check still exercise the Spring context. A simulated lost response leads to the same ID, body
and Location, with one active booking and one creation event. Changing JSON
property order still replays the receipt. Edits and cancellations remain in
history, and a late retry cannot overwrite the current state.

The fractional-size regression sends 2.9 to a two-seat table, checks the
field error, then books two seats with the same key. Other cases cover
invalid keys, repeated headers, phone format and length on both routes,
malformed JSON, invalid date filters, blank contact details, time
precision and an existing booking with seconds in the same minute.

Concurrent calls start at a barrier. Identical keys yield 201 and 200.
Different keys for the same slot yield 201 and 409. Each pair leaves one
booking. A concurrent seat reduction can precede the booking or follow it.
The test verifies the receipt, history and retry outcome for the observed order.

## Checking an API change

The contract test compares the generated JSON in memory with the submitted
file. It checks table ID type, error schemas, status codes and Location headers.
Only the explicit [Maven export step](README.md#updating-the-api-description)
creates `target/openapi.json`. Review the export before replacing the submission.

## Limits

MockMvc simulates a retry by sending another request. It does not reproduce
an actual network failure. The concurrency tests sample possible schedules.
They do not establish performance under sustained load or correctness across
multiple instances. All data and retry keys reset when the process stops.
