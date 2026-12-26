See [scheduled delivery](scheduled-delivery.md#verification), [storefront](storefront.md) and [checkout, order support and pickup](sprint.md) for the later test runs. This report describes the original baseline.

# Verification and handoff

## Evidence

The release was built on Linux with Java 21, Maven 3.9, Node 24 and Docker Compose v2. The [19 JUnit outcomes](tests.json) were extracted from Maven Surefire XML after a successful package run. There were 18 Spring Boot HTTP integration tests and one Mockito unit test, with zero failures, errors or skips. The run used fresh Testcontainers for PostgreSQL 16 with PostGIS 3.5, Redis 7 and RabbitMQ 4. The Cloud Docker daemon uses a copy-heavy storage driver. To fit its disk, the same PostGIS Alpine filesystem was exported and reimported as a single local layer, selected with TEST_POSTGIS_IMAGE. The project defaults to the official multi-layer image.

The Vite production build succeeded. Docker Compose ran all five services using the Dockerfiles' prebuilt option, with the host-built JAR and web assets. The full Docker source compilation stages were not run on this small disk. The API health endpoint returned UP. Swagger UI and the [OpenAPI snapshot](openapi.json) were retrieved through Nginx. The snapshot describes 34 operations across 30 paths. The schema-reference test checks for missing definitions.

Both [the browser workflow](../scripts/browser_flow.py) and [catalog HTTP checks](../scripts/catalog_flow.py) passed against the running containers. A customer searched, added two items, paid, asked for support, watched the order move through the kitchen and rider states and left a review. The other accounts used separate browser contexts. The admin view loaded. A Playwright sweep at 360, 390, 768, 1280 and 1440 CSS pixels showed 12 listed kitchens without document-level horizontal overflow. See [desktop](storefront.png) and [mobile](mobile.png).

## Requirement matrix

Java file names below are relative to [the main package](../backend/src/main/java/live/tomato/). Integration test names refer to [ApiTest](../backend/src/test/java/live/tomato/ApiTest.java) and [ToolTest](../backend/src/test/java/live/tomato/ToolTest.java).

| ID | Status and implementation | Tests and observed result | Boundary |
| --- | --- | --- | --- |
| M1 | Verified. Security.java, Account.java, AuthApi.java, Problem.java and ApiDocs.java implement BCrypt, signed JWTs, account versions, role checks, validation, fixture access and JSON errors | auth, evaluation, documentation and acrossOrdersAndAccounts passed. Catalog checks confirmed an unrelated kitchen cannot modify a menu item | Logout invalidates all account sessions. Public admin registration is disabled. Demo access must be isolated |
| M2 | Verified. Orders.java, Catalog.java and V1__core.sql guard transitions, totals, history, cancellations and unique keys | idempotent returned one ID for 12 concurrent submissions. lifecycle, tracking and assignmentRace passed through cancellation and delivery | Idempotency compares parsed fields. Financial records are mock transactions in INR |
| M3 | Verified. Locations.java uses Redis GEO, timestamp ordering and expiring GPS data, plus bounded PostGIS snapshots | staleAndCapacity rejected stale pings and expired a nearly 60-second-old location. The container run ingested 1,400 pings | The database snapshot may lag. A Redis outage interrupts location matching. Redis GEO limits the supported latitude range |
| M4 | Verified. Dispatch.java, Orders.java and V1__core.sql use durable jobs, RabbitMQ, ordered row locks, slot reservations and SQL uniqueness | assignmentRace, expirationAndRotation, staleAndCapacity and revokedAndFullRider passed. Three real expired offers received 409 on late acceptance | Lock contention can skip a busy nearby rider. No process-kill or network-partition test |
| M5 | Verified. Tracking.java and frontend/src/live.jsx use SSE, a live position and distance-based ETA | tracking verified access denial, changed coordinates, reduced ETA, pickup and delivery events. noLiveCoordinatesAfterDelivery verified privacy after completion. Browser test passed | Snapshots refresh every 600 ms per watched order. Road speeds are estimates. Large fan-out remains untested |
| M6 | Verified. Payments.java verifies the original body, timestamp, constant-time HMAC, amount, event ID and payment state | payments and acrossOrdersAndAccounts accepted authentic callbacks and rejected altered bytes, incorrect amount, stale signatures, unknown orders and replays. Independent Python signatures worked | Mock payment and refund only. The public evaluation key provides no production authenticity |
| M7 | Verified locally. Support.java and Tracking.java use authenticated data tools, local intent matching and persisted delay categories | support verified another customer's denial, pending payment, unavailable ETA, payment delay and READY state. Browser test checked the paid response | Live OpenAI intent routing was not tested because no API key was supplied. Traffic is a possible explanation only |
| G1 | Verified. ApiTest.java deliberately races dispatch, HTTP claims and competing orders | Ten parallel worker invocations and twelve parallel acceptances produced one successful claim. All other claims returned 409 | Single database deployment with four consumers |
| G2 | Verified. scripts/simulate_dispatch.py plus read-only scripts/audit.sql | Two 300-order runs delivered 100% with zero detected ownership, capacity or state violations. See below | A short synthetic workload cannot establish 24-hour production capacity |
| G3 | Verified for implemented heuristics. Dispatch.java, Security.java and Operations.java support route grouping, demand-aware bounds, throttling, failure queues and metrics | compatibleBatch, distantBatchNotEligible, demandWidensBatchWithinBounds, rateLimit and failedWorkGoesToDeadLetterQueue passed. Browser verified admin access | Surge uses a queue-to-local-slots comparison. Batching bounds detours geometrically. No road-network optimization or regional forecasting |

## Measured dispatch performance

| Metric | [Direct HTTP](simulation-direct.json) | [Container stack through Nginx](simulation.json) |
| --- | ---: | ---: |
| Riders / restaurant actors / customer actors | 100 / 10 / 50 | 100 / 10 / 50 |
| Created, assigned and delivered | 300 each | 300 each |
| Elapsed workload time | 71.86 s | 71.36 s |
| Observed READY to first offer, p50 / p95 | 2.352 / 4.828 s | 1.906 / 4.055 s |
| Observed READY to successful claim, p50 / p95 | 2.890 / 6.210 s | 2.374 / 5.035 s |
| Maximum successful claim delay, including timeouts | 35.823 s | 32.888 s |
| Declines / expired / late claims rejected | 18 / 3 / 3 | 18 / 3 / 3 |
| Double claims / capacity violations / inconsistent states | 0 / 0 / 0 | 0 / 0 / 0 |
| Peak observed rider load | 2 | 2 |

Timing starts after actor setup and ends before the final read-back audit. Latencies include HTTP requests, scheduling and offer polling. Deliveries use accelerated five-second trips and nearby destinations. Each signed event is generated in Python. No database writes are performed by the simulator. A second, independent read-only [SQL audit](../scripts/audit.sql) reconstructed per-rider load from assignment and completion timestamps in the container deployment. [Audit output](audit.csv) confirms 300 completed fixture orders, zero claim-count anomalies, zero over-capacity intervals, no residual work and no remaining load.

To reproduce that audit on a dedicated fixture database, run the following from the root.

```sh
docker compose exec -T db psql -U tomato -d tomato --csv < scripts/audit.sql
```

The private Cloud preview includes the simulated workload and two completed demo purchases from browser tests. The downloadable source contains migrations and synthetic menu data, no database volumes, no personal configuration and no real signing credentials. The owner-only preview is unsuitable as an unauthenticated contest grading URL. Public repository creation and contest submission are outside the verified results.
