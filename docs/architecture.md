# Tomato Live engineering plan

The starting workspace contained only the assignment. Build and check the backend before creating the storefront. One Spring Boot service runs HTTP, a durable scheduler, Rabbit consumers and the SSE gateway. Vite supplies static assets. Redis is ephemeral. Postgres owns the business state.

## Sequence and contracts
1. M1 and data integrity. Flyway, constraints, secure JWT sessions, validation, roles, catalog, customer, cart, POST /api/eval/actors behind EVAL_ENABLED. Actor IDs equal account IDs. No public admin enrollment. Test migrations, registration and ownership.
2. M2 and M6. POST /api/orders with Idempotency-Key, GET /api/orders/{id}, POST /api/orders/{id}/status, POST /api/payments/webhook. Price from menu in INR, snapshot each item. Test concurrency, payment gate, replay, cancellation.
3. M3 and M4. POST /api/riders/{id}/location, GET /api/riders/{id}/offers, POST /api/riders/{id}/offers/{offerId}/accept and reject. Test matching, expiry and simultaneous claims against real infrastructure (G1).
4. M5 and M7. Authorized GET /api/orders/{id}/track via SSE, distance ETA, POST /api/support/ask using order tools, delay analytics. Verify live updates and isolation. Add G3 batching, surge, limiting, dead letters and monitoring.
5. G2. Drive moving riders and paid orders through HTTP in scripts/simulate_dispatch.py. Count successful claims, conflicts, double assignments, capacity and latency. Record actual runs.
6. React customer, kitchen, rider and operations apps. Verify real checkout through delivery, account permissions, responsive layout. Package Docker Compose, /docs, README, traceability and measured limitations.

## Relational model
users → customers / restaurants / riders (one-to-one). restaurants → restaurant_addresses and menu_categories → menu_items. customers → carts → cart_items. orders reference customer, restaurant and delivery point, own immutable order_items, status history, payments and dispatch_events. Customer-scoped idempotency_records bind a request digest to one order. webhook_events have globally unique IDs. rider_locations hold a bounded latest snapshot. rider_offers have deadlines and one partial unique open slot per order. deliveries use order_id as the primary key. support_conversations and delay_classifications link to authorized orders. Index the work queue by due time, orders by actor, offers by rider, and geography with GiST.

## Transitions and failure modes
A customer places an unpaid PLACED order. A verified payment unlocks restaurant ACCEPTED then READY. Only its assigned rider can advance READY → PICKED_UP → DELIVERED. Customer cancellation ends at acceptance. Kitchen or admin may cancel through READY before pickup. Close any outstanding offer and release reserved load in the same transaction. Simulate a refund for a paid cancellation.

* Concurrent creates serialize by customer and key. A changed body conflicts. The order, initial history, pending payment and key commit together.
* Verify the raw webhook bytes and timestamp before parsing. Lock the order, compare amount and consume the event ID transactionally. Competing callbacks or cancellations see the committed result.
* READY commits a due dispatch job. A scheduled relay publishes due work to RabbitMQ with a renewable recovery deadline. Worker locks the order and rechecks state, delivery and open offer on every message. Redelivery, relay failure and a crash after publish must be harmless.
* Redis GEO returns nearest candidates within radius. Recheck heartbeat freshness and rider capacity under lock. Reserve one slot per pending offer to avoid a burst overwhelming the nearest rider. Recheck the database clock after locking at acceptance. A unique delivery, conditional capacity update, and transaction prevent two owners or excess load. All competing state changes lock order before rider. Rejected or expired offers rotate to other riders first. Back off when no match is available.
* Stream authoritative snapshots with event IDs, fresh ETA and heartbeats. Reconnect by fetching current truth and history. Use an optional AI intent router with a deterministic fallback. Only server tools supply facts.
