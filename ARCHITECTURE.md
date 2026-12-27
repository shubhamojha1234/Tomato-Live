# Tomato Live architecture

One Spring Boot service contains the order API, location ingestion, dispatch worker and SSE gateway. The React storefront is hosted separately. The evaluation API uses its own HTTPS origin.

```mermaid
flowchart LR
    UI[React storefront] --> API[Spring Boot API]
    Grader[Evaluation client] --> API
    Kitchen[Restaurant] --> API
    Rider[Rider] --> API
    API -->|Orders and dispatch events| PG[(PostgreSQL and PostGIS)]
    API -->|Location and heartbeat| Redis[(Redis GEO)]
    PG -->|Due jobs| Relay[Outbox relay]
    Relay --> MQ[RabbitMQ]
    MQ --> Worker[Dispatch worker]
    Worker -->|Nearest riders| Redis
    Worker -->|Lock and reserve| PG
    Mock[Mock payment provider] -->|Signed webhook| API
    PG --> Stream[Tracking and ETA]
    Redis --> Stream
    Stream -->|SSE| UI
    API --> Tools[Authorized support tools]
    Tools --> PG
    Tools --> Redis
```

## Data model

- A user has one role. Customer, restaurant and rider records reference user IDs. Each order belongs to a customer and restaurant, with items and ordered status history.
- A customer and idempotency key identify a checkout request. Its digest distinguishes a retry from a different payload. Payment records and unique webhook event IDs prevent double processing.
- Each delivery job references an order. Offers reference an order, a rider, and a deadline. Partial unique indexes allow at most one open and one accepted offer per order. A delivery uses the order ID as its primary key. Rider counters track active deliveries and reserved offers.
- Redis stores current coordinates and heartbeat times. PostgreSQL stores a periodically refreshed location per rider. Support conversations and delay classifications reference orders.

See the [schema and indexes](backend/src/main/resources/db/migration/V1__core.sql) and [later migrations](backend/src/main/resources/db/migration).

## Request flow and concurrency

1. [Order creation and status changes](backend/src/main/java/live/tomato/Orders.java) check role, ownership and state. The restaurant must wait for payment success. Delivery orders progressing to READY record a dispatch event in the database transaction. Scheduled delivery respects its due time. Pickup orders bypass rider dispatch.
2. The [relay and worker](backend/src/main/java/live/tomato/Dispatch.java) use RabbitMQ outside the HTTP handler. The worker locks the order, checks for an assignment or open offer, finds nearby candidates, and locks an eligible rider before reserving capacity. It rechecks availability under the lock.
3. Acceptance checks rider identity, order state, open offer and database time. An expired offer cannot be claimed. A retry releases stale reservations and tries another eligible rider. A successful claim moves a reservation to active load and records one delivery.
4. [Location ingestion](backend/src/main/java/live/tomato/Locations.java) updates Redis GEO, the last-seen index and an expiring position in a Lua script. A silent rider becomes ineligible after 60 seconds. The API samples durable locations at about 30-second intervals. [Tracking](backend/src/main/java/live/tomato/Tracking.java) sends authorized customers changed snapshots and ETA via SSE.
5. [Order support](backend/src/main/java/live/tomato/Support.java) checks ownership before using the order tools. The five calls are `getOrderDetails`, `getPaymentStatus`, `getOrderStatusHistory`, `getRiderLocation` and `getDeliveryETA`. Operations can inspect classified delays. A missing reason is left unknown.

## Trade-offs and remaining risks

- A database outbox survives a broker outage but adds polling latency. Jobs can repeat, so row locks, state checks and constraints are essential.
- Redis keeps frequent writes away from the order tables. A Redis outage can remove live eligibility until riders ping again. Durable snapshots can lag and cannot prove a rider is online.
- SSE works for one-way tracking and the gateway shares reads across subscribers to an order. Each service instance polls watched orders. A larger deployment would need fan-out testing and shared events. ETA uses distance and speed estimates without live traffic.
- The [recorded test](docs/mandatory/README.md) documents a failed cold attempt and a successful tuned run. Hosted free-tier cold starts, queue latency and the official simulator remain separate risks. The evaluation fixture and public signing key belong only in an isolated test environment.
