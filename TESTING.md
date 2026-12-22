# Reservation API test note

Run `mvn test` at the repository root with JDK 21. The local run with Maven
3.10.1 passed all 20 cases with no failures, errors or skips. The 13 starter
tests remain unchanged. Each MockMvc case starts with the starter fixtures.

The seven new cases in BookingApiTest cover creation and replay, conflicting
keys and occupied slots, capacity boundaries, input errors and unknown tables,
edits followed by cancellation and a late retry, and two concurrent scenarios.

The replay test checks the exact response body and Location, counts the active
bookings for the date and checks the creation history. The cancellation test
checks the snapshots in order and confirms that a late retry leaves the
reservation cancelled. Concurrent requests start at a barrier. With one key
they return 201 and 200. With different keys they return 201 and 409. Both
cases leave one booking and one creation event.

The tests simulate a dropped response by resending the request. They do not
simulate a network outage, sustained load, multiple servers or a race with a
table edit. History and retry protection do not survive a process restart.
The generated Swagger UI was checked locally. The submitted OpenAPI file
also documents the legacy creation and deletion statuses that the starter's
generated description omitted.
