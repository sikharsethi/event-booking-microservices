# Live Event Ticket Booking System

A microservices backend for booking seats at live events (concerts, shows). It focuses on the hard parts of ticketing: **two users clicking the same seat at the same time**, **payments that time out and get retried**, and **services that fail independently**.

Built with Java 21, Spring Boot 4, PostgreSQL, Redis and Apache Kafka.

## Architecture

```mermaid
flowchart LR
    Client(["Client"])
    Booking["Booking Service<br/>:8082"]
    Catalog["Catalog Service<br/>:8081"]
    Payment["Payment Service<br/>:8083"]
    Notification["Notification Service<br/>:8084"]
    Redis[("Redis<br/>seat locks")]
    Kafka{{"Kafka<br/>booking-events"}}
    CatalogDB[("catalog_db")]
    BookingDB[("booking_db")]
    PaymentDB[("payment_db")]
    NotificationDB[("notification_db")]

    Client --> Booking
    Client --> Catalog
    Booking -- "validate seat, price snapshot" --> Catalog
    Booking -- "charge, lookup" --> Payment
    Booking -- "SET NX EX lock" --> Redis
    Booking -- "BookingConfirmedEvent" --> Kafka
    Kafka -- "consume" --> Notification
    Catalog --- CatalogDB
    Booking --- BookingDB
    Payment --- PaymentDB
    Notification --- NotificationDB
```

| Service | Port | Database | Responsibility |
|---|---|---|---|
| Catalog | 8081 | `catalog_db` | Events and seats (source of truth for what exists and its price) |
| Booking | 8082 | `booking_db` | Seat locking, booking lifecycle, payment orchestration, event publishing |
| Payment | 8083 | `payment_db` | Mock payment gateway, idempotent by booking |
| Notification | 8084 | `notification_db` | Consumes booking events and records notifications |

## Booking flow

```mermaid
sequenceDiagram
    participant U as User
    participant B as Booking
    participant C as Catalog
    participant R as Redis
    participant P as Payment
    participant K as Kafka
    participant N as Notification

    U->>B: POST /bookings/lock
    B->>C: GET seat (validate, price, event name, venue)
    B->>R: SET seat key NX EX 300
    B-->>U: PENDING booking (5 minute window)
    U->>B: POST /bookings/{id}/pay
    B->>P: POST /payments (idempotent by bookingId)
    P-->>B: SUCCESS
    B->>B: mark CONFIRMED (optimistic lock)
    B->>K: booking confirmed (key = bookingId)
    B-->>U: CONFIRMED
    K->>N: consume event
    N->>N: dedupe by messageId, notify user
```

A booking moves through `PENDING -> CONFIRMED`, or `PENDING -> EXPIRED / CANCELLED`.

## Key design decisions

**Seat locking**
- A seat lock is a single atomic Redis command, `SET key NX EX 300`. A read-then-write version has a check-then-act race where two users both see the seat as free.
- The TTL is the real safety net: if a process crashes mid-booking, the lock still frees itself.
- Releasing a lock runs as a Lua script that deletes the key only if the caller owns it, so one user can never release another user's lock.
- Redis is only a short-lived mutex. Once a booking is confirmed, a **partial unique index** on `(event_id, seat_id) WHERE status = 'CONFIRMED'` guarantees a seat cannot be sold twice, even after the Redis lock expires.

**Service boundaries**
- Database per service. Bookings store plain `eventId` / `seatId` values, with no cross-service foreign keys.
- Event name, venue, seat number and price are **snapshotted into the booking at lock time**. The confirmation path therefore has no runtime dependency on Catalog.

**Failure handling**
- Catalog and Payment calls use connect and read timeouts. A downstream outage returns `503`, not a generic `500` or a hung request.
- If the database save fails after a lock is taken, the lock is released (compensation).
- If payment succeeds but the confirmation cannot be saved, the lock is **not** released. The API returns `202` and the reconciliation job finishes the work.

**Payments and idempotency**
- `booking_id` is unique in the payments table. Retrying a payment returns the original result, so a client timeout cannot cause a double charge. A `FAILED` payment can be retried.

**Consistency under concurrency**
- Pay and the expiry job can touch the same booking at the same moment. Optimistic locking (`@Version`) turns a silent lost update into a detectable conflict. Rule: a successful payment wins.
- The expiry job is payment-aware. Before expiring a booking it asks Payment whether the booking was paid. If the answer is unclear (Payment down), it leaves the booking `PENDING` and retries.

**Events (Kafka)**
- Topic `booking-events`, 3 partitions, key = `bookingId`, so all events of one booking stay ordered within a partition.
- At-least-once delivery. The consumer deduplicates on `messageId` (derived from the booking id, so retries produce the same id), and a unique constraint backs it up.
- `auto-offset-reset=earliest`, so a consumer group never skips messages that were published while it was down.
- If Notification is down, bookings still succeed. The consumer resumes from its committed offset when it returns.

## Run locally

Prerequisites: JDK 21 and Docker.

```bash
# 1. Start PostgreSQL, Redis, Kafka and Zookeeper
docker compose up -d

# 2. Start each service in its own terminal (use .\mvnw on Windows)
cd catalog-service && ./mvnw spring-boot:run
cd booking-service && ./mvnw spring-boot:run
cd payment-service && ./mvnw spring-boot:run
cd notification-service && ./mvnw spring-boot:run
```

`init-db.sql` creates the four databases on first start. Credentials in this repo are for local development only.

## API examples

| Method | Endpoint | Service |
|---|---|---|
| POST | `/events` | Catalog |
| GET | `/events` | Catalog |
| GET | `/events/{eventId}/seats` | Catalog |
| GET | `/events/{eventId}/seats/{seatId}` | Catalog |
| POST | `/bookings/lock` | Booking |
| POST | `/bookings/{id}/pay` | Booking |
| POST | `/payments` | Payment |
| GET | `/payments/booking/{bookingId}` | Payment |

```bash
# Create an event with 10 seats
curl -X POST http://localhost:8081/events -H "Content-Type: application/json" -d '{
  "name": "Coldplay Concert", "venue": "DY Patil Stadium, Mumbai",
  "eventDateTime": "2027-03-15T19:00:00", "totalSeats": 10, "ticketPrice": 2500 }'

# Lock a seat (409 if someone else holds it)
curl -X POST http://localhost:8082/bookings/lock -H "Content-Type: application/json" \
  -d '{ "eventId": 1, "seatId": 1, "userId": 101 }'

# Pay within 5 minutes
curl -X POST http://localhost:8082/bookings/1/pay -H "Content-Type: application/json" \
  -d '{ "userId": 101 }'
```

| Status | Meaning |
|---|---|
| 200 | Success |
| 202 | Payment received, confirmation in progress |
| 402 | Payment failed, retry until the lock expires |
| 403 | Booking belongs to another user |
| 404 | Event, seat or booking not found |
| 409 | Seat already locked or booked, or booking not payable |
| 503 | A downstream service is unavailable |

## Known limitations

This is a learning project, and these are the gaps I know about:

- **No authentication.** `userId` is sent in the request body. A real system would take it from a token.
- **Payment is a mock.** There is no refund flow. If a paid booking cannot be confirmed because the seat was taken, the system logs `REFUND NEEDED` and cancels the booking.
- **Dual write.** The Kafka event is sent right after the database commit, so a crash in between loses the event. A transactional outbox would close this gap.
- **Catalog seat status is not updated** when a seat is booked. Booking's database is the source of truth for availability.
- **No circuit breaker or retry library.** Resilience is limited to timeouts and idempotent operations.
- **No automated test suite yet.** Behaviour was verified manually, including the failure scenarios above.
- **Single Kafka broker, replication factor 1**, and Docker Compose for local use only.