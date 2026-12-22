| URI | Method | Status | What the booking app learns |
| --- | --- | --- | --- |
| `/api/tables/{tableId}/reservations` | POST | 201 Created | The booking succeeded. The response contains the reservation and its address in the Location header. |
| `/api/tables/{tableId}/reservations` | POST | 200 OK | This request already succeeded. The app receives the original confirmation again. |
| `/api/tables/{tableId}/reservations` | POST | 400 Bad Request | A field or header needs correction, or the party exceeds the table’s capacity. |
| `/api/tables/{tableId}/reservations` | POST | 404 Not Found | The selected table does not exist. |
| `/api/tables/{tableId}/reservations` | POST | 409 Conflict | Another booking occupies this slot. Choose another table or time. |
| `/api/tables/{tableId}/reservations` | POST | 409 Conflict | This key belongs to a different successful request. Check the original booking before starting a new one. |
| `/api/reservations/{id}` | GET | 200 OK | The app receives the reservation as it stands today, including any edits. |
| `/api/reservations/{id}` | GET | 404 Not Found | The reservation never existed or has been cancelled. |

# Reserving a table when the connection drops

A diner taps **Reserve**. The restaurant saves the booking, but the app times out before receiving confirmation. If the app tries again, a simple availability check would say the table is taken. The diner still wouldn’t know whether they got it. We need to distinguish a second delivery of the same request from a competing booking.

## Why these URIs?

**New — `POST /api/tables/{tableId}/reservations`.** This is the only new endpoint. The diner chooses a table, so its ID belongs in the path and appears only once. The app posts to that table’s collection of reservations because the server assigns the new reservation ID. Keeping this route separate lets us require a retry key without breaking clients that use the existing `POST /api/reservations` without one.

**Existing — `GET /api/reservations/{id}`.** Once booked, the reservation has its own ID. Returning this address in `Location` lets the app check the booking even if staff later move it to another table. Both creation routes share the same records, so existing list, edit and cancellation operations continue to work.

**Legacy slot rules.** If a legacy booking at 19:30:45 exists first, the new route rejects 19:30 for the same table and date. In reverse order, legacy POST and PUT still allow an overlap. They retain their original slot rules for compatibility. The new route blocks further attempts until all bookings for that minute are removed or moved.

## One booking, two attempts

The app generates a random `Idempotency-Key` once per intended booking and keeps it for every retry. This lab assumes one trusted booking app and has no authenticated client identity. Keys are global. Someone who knows a key can probe its use or replay a matching request. A multi-client deployment should authenticate callers and scope each key to its owner. A retry key alone provides no authorization.

```http
POST /api/tables/3/reservations
Content-Type: application/json
Idempotency-Key: <client-generated-uuid>

{"date":"2027-06-18","time":"19:30","partySize":3,"guestName":"Demo Guest","phone":"0000000000"}
```

1. **Validate the input.** Require a positive table ID, a date and time, a positive JSON integer party size, a nonblank guest name, a phone with 7–15 digits and an optional leading `+`, and one case-sensitive key of 1–128 ASCII letters, digits, underscores or hyphens.
2. **First attempt.** For an unused key, check that table 3 exists, seats three and is free. A slot is one table, restaurant-local date and start minute. Accept 19:30 or 19:30:00. Reject nonzero seconds and fractions with 400 so callers cannot bypass occupancy by shifting a timestamp slightly. An existing 19:30:45 booking blocks 19:30. The brief specifies no dining duration.
3. **Save before replying.** Suppose the server assigns reservation 42. It stores the booking, a dated creation event and a receipt linking the key to the request and response in memory before releasing the shared write lock. It returns **201** with the reservation and `Location: /api/reservations/42`. Failed attempts leave the key available.
4. **Retry after timeout.** After validation, look up the key across all tables **before checking availability**. Compare the table ID and all five parsed body fields. JSON property order is irrelevant. A match returns **200** with the same body and Location. There is still one booking, one creation event and one receipt. Changed input gets a distinct **409** key-reuse message.

In a single running server, the write coordinator serializes table and reservation changes from lookup through the final write. This prevents simultaneous requests from both seeing a free slot. Errors use the existing `ApiError` format with `timestamp`, `status`, `error`, `message` and `fields`. A 400 identifies corrections such as the seat limit in `fields.partySize`. A 404 or 409 leaves `fields` empty.

## After a change or cancellation

Keep each original confirmation and a dated snapshot of every creation, edit and cancellation in the starter’s in-memory repository. Staff can reconstruct changes during the current run. **Restarting the application resets bookings, history and retry keys.** The lab therefore cannot guarantee recovery after restart. A deployed restaurant would need durable shared storage for all three. Cancellation frees the slot. Replaying the original request still returns the original confirmation. It cannot reopen the booking. In this example, `GET /api/reservations/42` now returns **404**.

**Future only — `POST /api/tables/{tableId}/waitlist-entries`.** A diner who receives a slot conflict could explicitly join a separate queue for that table and time. When the slot opens, the next diner could accept an offer through the same reservation checks. Today’s clients would continue to receive 409 without being enrolled automatically.
