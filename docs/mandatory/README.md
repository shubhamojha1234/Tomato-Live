# AccioJob mandatory checks · 25 December 2026

These checks use the existing Tomato Live concierge build. The backend JAR had SHA-256 `a93566ace31f3c4046f7083e740b95cd6206daf5d590ab5273d8f40cd9d336b9` both in the preview and on the isolated test server. All 15 served frontend files matched the existing production build. The preview reported UP and LOCAL_TEST. The private preview, existing databases and backup files were excluded from the test workload.

## Evaluation contract

The [focused HTTP checks](../../scripts/mandatory_checks.py) use synthetic actors against a loopback instance. [Measured responses](checks.json) include the observed order ID, event counts, timestamps represented as durations, status transitions, location results and support answers. The [saved test summary](surefire.json) contains the 36 passing tests extracted from the existing build’s two Surefire XML files. It records the earlier suite and excludes local paths, credentials and environment settings.

- **API and auth.** Unauthenticated orders returned 401. Wrong role and another customer's order, tracking and support returned 403. Bad coordinates and a missing checkout key returned 400. Negative tests checked the nested error code and message. The admin dashboard API returned 200 to the isolated demo admin. On the private service, /docs served Swagger UI and /v3/api-docs matched [the snapshot](../openapi.json) with 92 paths, 103 operations and 853 resolved references. The order key and webhook signature are marked required and tracking is text/event-stream.
- **Order integrity.** Eight disallowed transitions returned 409. Twelve parallel checkout calls with a single key produced a single order ID. The same checkout returned that ID after delivery. Changing the payload returned 409. Twelve simultaneous accepts for one offer yielded one success and eleven 409s. The separate assignmentRace test also raced ten dispatch workers. The expirationAndRotation test checked rejection and re-offer.
- **Location.** A 100-rider burst with 32 concurrent HTTP calls completed 2,000 updates in 26.469 seconds, 75.56/s. Round-trip p50 was 271.26 ms, p95 1,291.57 ms and max 2,375.93 ms. No errors. The earlier failed run still had retry jobs active, so this is a loaded measurement. SQL counted 100 durable location rows in the burst's distinct area. A 56-second-old sample was allowed to age beyond 60 seconds. Its rider at 11 m and an explicitly offline rider at 22 m were skipped. Dispatch offered the nearest eligible rider at 111.1 m, then the next at 333.6 m while the first was full. Another eligible rider was about 1,112 m away. Too-old and future samples returned 400 and out-of-order updates returned 409.
- **Tracking.** Four SSE snapshots reported READY, PICKED_UP, a position change from latitude 13.001 to 13.009, then DELIVERED. ETA went from 6 to 4 to 1 to 0 minutes. The final location was null. ETA is an estimate using Haversine distance, a 1.25 road factor and 22 km/h.
- **Webhook.** Python signed the exact contest payload for /api/payments/webhook. A changed body and an expired signature returned 401. A signed wrong amount returned 400. The unpaid order stayed pending. Twelve concurrent submissions of one valid event gave one 200 and eleven 409s. Another replay gave 409 and an identical GET snapshot. SQL confirmed one order, PLACED entry, webhook event, successful payment and delivery for that checkout. All transactions were local tests.
- **AI support.** The local intent router and five data tools produced replies that matched the authenticated order in PLACED, READY, PICKED_UP and DELIVERED. The pending order had no ETA or confirmed delay cause. The saved support test separately checked a payment delay. No external model was used.

## Walkthrough

1. [Dispatch.match and Offers.decide](../../backend/src/main/java/live/tomato/Dispatch.java) lock the order, recheck assignment, lock an eligible rider, reserve capacity, then atomically convert the reservation to one delivery. See [OrderStore.lock](../../backend/src/main/java/live/tomato/Orders.java) and [V1](../../backend/src/main/resources/db/migration/V1__core.sql) for the capacity check, unique open and accepted offers and delivery primary key.
2. Offers.decide checks ownership, then the SQL update requires an OPEN offer and an expiry strictly after clock_timestamp() following lock acquisition. Zero updated rows returns 409, even if timeout cleanup is delayed. The worker releases expired reservations and retries another eligible rider.
3. [Locations](../../backend/src/main/java/live/tomato/Locations.java) updates Redis GEO, the last-seen sorted set and expiring GPS value in one script. GEO search sorts by distance. Dispatch checks current GPS, online status, capacity, recent attempts and route compatibility. The normal PostGIS snapshot interval is 30 seconds with one upsert per rider. Initial and reconnect writes can also refresh the snapshot. JWT validation still reads PostgreSQL.

## Dispatch under concurrency

**Internal result only.** The workspace contained the assignment text and the [project simulator](../../scripts/simulate_dispatch.py). No AccioJob executable, grader URL or downloadable runner was supplied. The official grader result is outstanding.

The workload ran through the actual HTTP API, PostgreSQL/PostGIS, Redis and RabbitMQ on a two-CPU Cloud instance. We used the saved JAR on a separate loopback port, fresh schemas in a test database, separate Redis database numbers, distinct queues and new synthetic actors. The original checkout, status, location, offer and webhook services handled all simulator operations. The 120-second limit, 65-second creation schedule, 32-connection HTTP client, four dispatch consumers and application business rules stayed the same.

1. The [first attempt](internal-cold.json) stopped early at 86.71 seconds, with 142 confirmed assignments and 82 deliveries. The client reported four errors with empty exception messages. These are consistent with HTTP timeouts, but the simulator did not retain exception types. There were no observed double assignments. Compiler work and CPU throttling were substantial. This attempt failed the workload target.
2. For the [rerun](internal.json) we limited Java 21 compilation and heap overhead with `-Xmx700m -XX:TieredStopAtLevel=1 -XX:+UseSerialGC`. The evaluation configuration generates those flags for new setups. This was a runtime change. The app JAR, client and workload were unchanged. The rerun used an empty schema and a separate dispatch queue. It delivered 300 of 300 orders with 100 riders in 99.50 seconds. Zero duplicate assignments, state mismatches, capacity breaches or client errors were observed. Three deliberately timed-out offers got HTTP 409 on acceptance after 31 seconds. Riders rejected 18 other offers. The run recorded 1,931 successful GPS updates. Rider load peaked at two.
3. The [capacity audit](audit.csv) independently found 300 completed deliveries, zero anomalies, zero remaining load and no pending jobs. The [claim audit](claims.csv) found 300 unique order IDs, zero rider or accepted-offer mismatches and exactly one successful charge per order. SQL timestamps put first-to-last creation at 69.069 seconds and first creation to last completion at 96.762 seconds.

Timings exclude actor creation and final read-back. The simulator starts the clock before first pings, accelerates travel to five seconds and includes offer polling. READY to first observed offer measured 7.869 seconds at p50 and 14.681 at p95. Successful acceptance took 9.234 seconds at p50 and 16.438 at p95. A replacement offer can be accepted more than 30 seconds after READY. Each individual offer has its own 30-second deadline. These figures do not establish a production throughput or latency guarantee.

## Reproduction and access

Use a fresh isolated checkout with free local ports, a unique Compose project, Docker Compose v2, BuildKit and Python 3.11 or newer. These commands are for a tester reproducing the run. They create real test records. Never point the workload at a shared preview or a production database. Keep the demo profile restricted to a private machine.

```sh
export COMPOSE_PROJECT_NAME=tomato_mandatory_test
python3 scripts/configure.py --demo --eval
docker compose config -q
docker compose up --build --wait
curl -fsS http://localhost:3000/actuator/health
curl -fsS http://localhost:3000/api/config
python3 -m venv .venv
. .venv/bin/activate
pip install -r scripts/requirements.txt
set -a
. ./.env
set +a
python scripts/simulate_dispatch.py --base http://localhost:3000/api --riders 100 --orders 300 --spread 65 --timeout 120 --output run.json
docker compose exec -T db psql -U tomato -d tomato --csv < scripts/audit.sql
docker compose exec -T db psql -U tomato -d tomato --csv < docs/mandatory/claims.sql
python scripts/mandatory_checks.py --isolated --base http://localhost:3000/api --output checks.json
```

Run the audits immediately after the workload, before any extra orders are created. The focused checks add a separate pair of synthetic orders. For separate read-only verification of the one repeated checkout, use its order ID from checks.json to count matching order rows, PLACED entries in order_history, webhook_events, SUCCEEDED rows in payments and deliveries. Each count should be one.

The settings generator, mode 0600, protection against overwriting .env, resolved Compose services and effective Java flags were checked for both private demo evaluation and evaluation-only setups. A regular setup kept its private secret and default JVM settings. The existing five-service preview was checked independently. A clean Docker image build was not performed. The workload ran directly against the Java API. The normal Compose setup above also includes Nginx. Timing can differ by hardware and host load.

The owner-only preview returned HTTP 401 without credentials. No Git remote or matching installed GitHub repository was found. To meet the brief, use a public GitHub repository created after the brief unlocked. Share only source and docs, excluding .env, local overrides, database contents and credentials. Use a separate disposable evaluation deployment with HTTPS, SSE forwarding, FRONTEND_URL set to its origin, EVAL_ENABLED=true, DEMO_ENABLED=false, the contest test signing secret from the brief and both Stripe keys blank. Keep data services private. This evaluation profile has an unauthenticated actor endpoint and a known test signing key. Remove evaluator access after grading. In a signed-out browser verify the app root, /docs, /v3/api-docs and repository, then check an anonymous clone. No public release, Git push or submission was performed.

After testing, checksums matched for all 334 preview orders, 300 earlier simulator orders, 357 earlier test orders, six existing database backups and eight existing ZIPs. Both private test-server processes were stopped. Test schemas were kept separate from all original order tables.
