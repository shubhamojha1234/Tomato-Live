# Tomato Live

Order food in Bengaluru for immediate delivery, scheduled delivery or scheduled pickup, run the kitchen queue, accept rider offers and track deliveries on a live map. Test payments and refunds, ask the support assistant a question, or open an order ticket for the operations team.

[Ask Tomato](docs/ask-tomato.md) · [Private preview walkthrough](docs/preview-guide.md) · [Feature checklist and test results](docs/feature-checklist.md)

[Scheduled delivery](docs/scheduled-delivery.md) · [Order Again, Veg Mode and collections](docs/storefront.md) · [Test payments, order support and pickup](docs/sprint.md)

[HTTP reference](docs/api.md) · [Design and implementation plan](docs/architecture.md) · [Requirements and test evidence](docs/verification.md) · [Simulation output](docs/simulation.json)

[Latest mandatory checks, internal simulator results and walkthrough](docs/mandatory/README.md)

![Tomato Live storefront](docs/storefront.png)

## Round 2 evaluation

- [Backend API documentation](https://tomato-live-m9um.onrender.com/docs) · [OpenAPI JSON](https://tomato-live-m9um.onrender.com/v3/api-docs) · [Health](https://tomato-live-m9um.onrender.com/actuator/health)
- [Customer storefront](https://tomato-live-web-sjqt.onrender.com/) · [Architecture and data model](ARCHITECTURE.md) · [Environment template](.env.example)

Use `https://tomato-live-m9um.onrender.com` as the base for all `/api/...` calls. The backend may take several minutes to start after inactivity. Check that health reports `UP` before running a test. The storefront is a separate static site. Only use synthetic data and mock payments.

### Test access

The evaluator can create isolated accounts on a test deployment with `EVAL_ENABLED=true`. Running the following example creates two riders, one restaurant and one customer. Keep the returned tokens private. Use each actor's own token as `Authorization: Bearer <token>` for its operations. Send a unique `Idempotency-Key` on each new checkout and reuse that key only for an identical retry.

```sh
curl -fsS https://tomato-live-m9um.onrender.com/api/eval/actors \
  -H 'Content-Type: application/json' \
  -d '{"riders":2,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}'
```

The public site disables one-click demo logins. For a local demo, use the setup below, then select **Sign in → Try a demo account**. The four roles are customer, restaurant, rider and admin. Admin access is available in the private demo only. The evaluation hook cannot issue an admin token. No shared passwords are needed.

### Feature status

| Area | Implementation and evidence |
| --- | --- |
| M1 and M2 | JWT roles, validation, ownership, legal status transitions, cancellation and idempotent checkout. See [API tests](backend/src/test/java/live/tomato/ApiTest.java). |
| M3 and M4 | Redis GEO, 60-second freshness, queued dispatch, 30-second offers and capacity checks. The [internal simulation](docs/mandatory/internal.json) completed 300 deliveries with 100 riders in 99.5 seconds with zero double assignments. This was an earlier local run on two CPUs. The official grader and hosted load result are unknown. |
| M5 and M6 | Authorized SSE tracking, changing ETA, signed mock payment events and replay rejection. See the [HTTP checks](docs/mandatory/checks.json). Payments are in test mode. |
| M7 | Authorized order, payment, history, location and ETA tools provide facts. A local intent router works without a model key. External model routing is optional and has not been verified on the hosted instance. |
| Additional work | See [feature status](docs/feature-checklist.md) for tested flows, prototypes and remaining limits. Older test notes describe their own environments. |

The rider inbox returns only `offer_id` and `order_id` per open offer by default. The dashboard requests `?details=true` for its countdown, addresses and map. Both modes return `{"offers":[]}` when empty. See the [HTTP reference](docs/api.md).

### Hosted smoke test on 27 December 2026

A single synthetic delivery on revision `0f0530f` used the evaluation actors and signed mock webhook. Retrying the same checkout left one order. The first offer went to the rider 111.3 m away. After expiry, acceptance returned HTTP 409 and the rider 333.8 m away accepted the next offer. The SSE stream showed ETA values of 8, 5, 1 and 0 minutes. Support reported a missing rider location when location updates stopped and confirmed delivery after the final transition. The hosted simulation at 100 riders and 300 orders remains unverified.

### AI usage log

| Tool | Assistance | Verification and limits |
| --- | --- | --- |
| ChatGPT and Codex | Helped implement and review the application, prepare test scripts, inspect deployment errors, check API contracts and draft documentation. | Local Java tests, frontend builds, HTTP checks and manual deployment checks informed the review. The internal simulator cannot determine the official score. |
| Antigravity | Updated the rider offers response, the dashboard request, OpenAPI schemas, tests and Vite configuration. Assisted with applying the reviewed changes. | Compared the eight changed files with the reviewed patch. Checked the served script and OpenAPI contract. |
| Runtime support assistant | The optional model can select an intent. The backend retrieves permitted order details and constructs the reply. | Local routing and tool-backed responses were tested. A missing delay reason stays unconfirmed. |

## Start a private demo

Install Docker Engine with the Compose v2 plugin, BuildKit and Python 3. Use a new checkout with the root of this project as your working directory. Allow space for build images, PostgreSQL and RabbitMQ. Ports 3000, 5432, 6379 and 5672 should be free.

```sh
python3 scripts/configure.py --demo --eval
docker compose up --build -d
docker compose ps
curl -fsS http://localhost:3000/actuator/health
```

The first build downloads Java and JavaScript dependencies. Wait for the API health check and web service. Open [Tomato Live](http://localhost:3000) or [Swagger UI](http://localhost:3000/docs). Stop with `docker compose down`. Named database and broker volumes survive. Preserve the same .env across restarts. The configuration script refuses to overwrite it.

For a fresh, isolated evaluator instance use `python3 scripts/configure.py --eval` without `--demo`. This keeps demo role switching off. The generated evaluation file includes the short-run JVM settings tested on two CPUs. Regular configurations keep the JVM defaults. Set FRONTEND_URL to the final origin. Keep Stripe keys empty for the contest webhook. Use a separate Compose project, private data services and disposable volumes. See the [evaluation procedure](docs/mandatory/README.md#reproduction-and-access).

**The demo and evaluation flags deliberately grant broad access.** Run this setup only in an isolated environment. The demo flag allows passwordless role switching, including administrator access. The evaluation flag enables an unauthenticated actor factory and the configure script selects the contest's public signing secret. The local preview contains synthetic customers, GPS points and orders.

For normal operation run `python3 scripts/configure.py` without flags. It generates private random credentials including a different webhook secret. Review .env.example for every setting. Do not copy its placeholder passwords into a deployment. The official Stripe Java SDK uses a local simulator by default. Optional Stripe test credentials enable sandbox requests. The application accepts only predefined test methods and rejects live keys.

## Five-minute walkthrough

1. On the storefront, click **Sign in → Try a demo account → Customer**. Open Meghana Foods, add a dish, select a delivery address, place the order and click Pay. The order detail page stays open for tracking. Try asking support about payment.
2. Open a separate tab at the app root and use **Demo accounts** in the footer. Select the matching restaurant in the dropdown and click **Restaurant**. Accept the paid order. Open Manage menu to edit dishes or availability.
3. In another tab, choose **Rider**. The default manual location is within the pickup radius. Choose **Go online**. Return to the kitchen and mark the order ready. A delivery offer with a 30-second timer appears for the rider.
4. Accept it and mark pickup. Change the manual pin toward the delivery address, or use device GPS with permission. The customer sees the rider, ETA and order progress. Mark delivered and submit a review. Go offline when done.
5. Try **Admin** for payments, delays, rider load and completed deliveries. These values come from database queries. Each tab stores its own access token. Demo identities and their data are shared. Regular customers, restaurants and riders can instead register separate accounts.

## Architecture and integrity

```mermaid
flowchart LR
  UI[React and Leaflet] --> N[Nginx]
  N --> API[Spring Security and REST]
  API --> PG[(PostgreSQL and PostGIS)]
  API --> R[(Redis GEO and heartbeat)]
  PG -->|due jobs| Relay[Outbox relay]
  Relay --> MQ[RabbitMQ]
  MQ --> W[Dispatch worker]
  W --> R
  W --> PG
  PG --> SSE[Tracking and ETA]
  R --> SSE
  SSE -->|SSE through Nginx| UI
  API -->|test payment and refund| SDK[Stripe Java SDK]
  SDK --> Simulator[Local test responses]
  SDK --> Sandbox[Optional Stripe test account]
```

Spring Boot 3 runs MVC, Security, OAuth2 JWT validation, Spring Data JPA and Hibernate for accounts, explicit SQL with JdbcTemplate for locking and projections, Bean Validation, Spring AMQP, Flyway, Redis and Actuator. All modules share one transaction manager. Vite builds React with React Router, Axios, TanStack Query, Tailwind, Leaflet and local food artwork. Map tiles, navigation, the optional AI router and optional Stripe test account need external services. Nginx serves the built assets and forwards the API with buffering disabled.

The [schema](backend/src/main/resources/db/migration/V1__core.sql) enforces foreign keys, state and capacity checks, one delivery per order, one open offer, single-use webhook events, unique history stages and customer-scoped creation keys. [Seed data](backend/src/main/resources/db/migration/V2__catalog.sql) includes 12 kitchens and 48 menu lines. Coordinates use PostGIS geography and GiST indexes. The fixture kitchens remain hidden from discovery. See [the design](docs/architecture.md) for relationships and the intended phase sequence.

### State and payment

| From | To | Who and condition |
| --- | --- | --- |
| New | PLACED | Customer, unique idempotency key, one open kitchen and valid menu prices |
| PLACED | ACCEPTED | Owning kitchen, after successful payment |
| ACCEPTED | READY | Owning kitchen. Only delivery orders create dispatch jobs |
| READY | PICKED_UP | The rider with the accepted delivery offer |
| READY | DELIVERED | For scheduled pickup, the owning kitchen confirms collection |
| PICKED_UP | DELIVERED | That rider. Release capacity and credit INR 45 demo earnings |
| PLACED | CANCELLED | Customer, owning kitchen or admin |
| ACCEPTED or READY | CANCELLED | Owning kitchen or admin, plus the customer while waiting for scheduled dispatch. Release any reservation or assignment |

Other transitions, including duplicates, return 409 after access checks. Every transition records actor and time. An unpaid cancellation records VOID. For SDK payments, a paid cancellation queues a full test refund. The order separately shows the charge and refund outcomes. Creation takes a transaction-scoped advisory lock on customer and key, compares a SHA-256 digest of the parsed DTO and atomically persists prices, lines, history, pending payment and the unique key. The server applies 5% tax, rounded half-up, and INR 35 delivery below INR 499.

The original compatibility endpoint is available in local mode. Its mock provider signs the literal body bytes and POSTs to the same webhook as an external provider. Verification uses constant-time HMAC comparison and a 300-second clock window. Processing locks the order and checks amount, pending state, type and event uniqueness before appending a payment row in one transaction. See the [signing example](docs/api.md#payments). Payment success leaves an order PLACED until the restaurant accepts it.

### Dispatch walkthrough

1. Marking a delivery READY commits a due row. Immediate delivery is due now. [Scheduled delivery](docs/scheduled-delivery.md) waits until the window start minus estimated travel and three minutes for approach. A separate relay leases due jobs with SKIP LOCKED every 180 ms. It publishes order IDs to the durable `orders.ready` queue. A lost publication becomes eligible again after five seconds.
2. Four consumers lock orders individually and re-read the committed state. Duplicate messages keep the original open offer and its deadline. Finished or already assigned work exits. Stale, rejected or expired offers release their reservations.
3. A Lua script atomically updates Redis GEO, last-seen score and a 60-second expiring GPS key. The satellite timestamp is checked for staleness, future drift and out-of-order reports. A sweeper removes inactive riders. Only one PostGIS snapshot per rider is retained, normally refreshed every 30 seconds. Dispatch requires both the database availability flag and the live key. Redis loss requires the next rider ping.
4. Candidates are ranked by distance within RADIUS_KM. The worker ignores full riders and those recently tried for this order, locks eligible rows with SKIP LOCKED and reserves a slot. A busy row may temporarily yield to the next closest available rider. A compatible second delivery needs kitchens within 400 m and destinations within 750 m, before pickup. When global queued demand exceeds nearby free slots the destination bound widens to 1,200 m. This is a proximity heuristic.
5. Acceptance locks order then rider, checks authority, and conditionally updates the OPEN offer using PostgreSQL `clock_timestamp()` after waiting for locks. A late claim returns 409 even if the worker has not yet expired it. The transaction moves one reserved slot to active and inserts the unique delivery. The database checks active plus reserved against capacity.
6. Rejection schedules immediate redispatch. Timeout schedules relative to the original 30-second offer, with a 60-second exclusion window from issue time. Unmatched jobs retry at 1, 2, 4 then 8 seconds while READY. A failing message gets three attempts before `orders.ready.dead`. A durable due row can still request recovery. Inspect the dead-letter queue and API logs before replaying.

### Tracking and grounded support

Tracking uses bearer-authenticated SSE. Every 600 ms the gateway reads one full snapshot per watched order on that instance. It emits on change and sends keepalives every 12 seconds. A reconnect returns current state and history, so closely spaced transitions can be coalesced without losing the recorded stages. The distance model uses Haversine distances, a 1.25 road factor and configurable TRAVEL_KMH. It includes preparation time and the journey to pickup until pickup occurs. Missing rider GPS after assignment or pending payment yields no ETA. The map shows straight lines between stops. Riders can open external navigation for directions.

Support checks customer ownership before optional model access. An optional OpenAI function call selects one of five intents using only the question. With no AI_API_KEY, invalid model output or a provider error, local keyword routing handles the same queries. The server calls order, payment, GPS, ETA and history tools, renders the reply from facts, and persists conversations and current delay reasons. Payment and rider waits are flagged from two minutes, kitchen delays after the prep estimate or five minutes waiting for acceptance, and late travel from 25 minutes. Traffic is always an unconfirmed possibility. No language model generates order facts.

## Test and reproduce

Use a Java 21 JDK, Maven 3.9 and Docker for the tests. Testcontainers starts disposable PostGIS, Redis and RabbitMQ instances. The defaults require no existing .env for the test suite.

```sh
cd backend
mvn -B clean verify
cd ../frontend
npm ci
npm run build
cd ..
```

For a frontend development server, run only the infrastructure with `docker compose up -d db redis mq`, export the generated .env variables in a shell, run `mvn -f backend/pom.xml spring-boot:run`, then run `npm --prefix frontend run dev` in a second terminal. The API listens on 8090 and the UI proxies to it from 3000. Node 24 is recommended. A local launcher for existing Compose dependencies and prebuilt files is `node scripts/serve.mjs`.

For an isolated running instance configured with --eval and --demo, exercise it from the project root. The simulator performs real API writes.

```sh
python3 -m venv .venv
. .venv/bin/activate
pip install -r scripts/requirements.txt playwright
python -m playwright install chromium
python scripts/catalog_flow.py
python scripts/browser_flow.py
BASE_URL=http://localhost:3000 python scripts/sprint_flows.py
BASE_URL=http://localhost:3000 python scripts/delivery_flows.py
BASE_URL=http://localhost:3000 python scripts/storefront_flows.py
set -a
. ./.env
set +a
python scripts/simulate_dispatch.py --base http://localhost:3000/api --orders 300 --riders 100 --output run.json
```

The browser test drives a mobile customer plus three desktop roles. Set CHROMIUM to an installed binary or BASE_URL to an alternative origin. The simulator generates 100 riders, 10 restaurants and 50 customers, spreads creation over 65 seconds, moves riders roughly every five seconds, challenges three expired offers, rejects periodic offers and verifies final history and owner through HTTP. It exits nonzero on violations or incomplete delivery. Run on an isolated database. It creates real fixture accounts and order history and never deletes them.

## Configuration and deployment

| Variable | Purpose |
| --- | --- |
| DATABASE_URL, DATABASE_USERNAME, DATABASE_PASSWORD | JDBC Postgres connection. Compose sets internal DNS. A new database needs the PostGIS extension |
| REDIS_HOST, REDIS_PORT | GEO, heartbeat and rate limits. No public Redis port |
| RABBITMQ_HOST, RABBITMQ_USERNAME, RABBITMQ_PASSWORD | Durable offers and dead lettering |
| JWT_SECRET | Random secret of at least 32 bytes. Tokens last 12 hours. Logout increments a database version for immediate revocation |
| STRIPE_TEST_SECRET_KEY, STRIPE_TEST_WEBHOOK_SECRET | Optional Stripe sandbox key and endpoint signing secret. Leave blank for local tests |
| WEBHOOK_SECRET | HMAC signing key. Use `whsec_aiopen_r2_test` only for the contest evaluation profile |
| EVAL_ENABLED | Enable POST /api/eval/actors. Off by default |
| DEMO_ENABLED, DEMO_PASSWORD | Passwordless demo shortcuts and seeded account setup. Off by default |
| AI_API_KEY | Optional OpenAI intent routing. Empty uses the local router |
| FRONTEND_URL | Exact allowed origin, including scheme and port |
| TRAVEL_KMH, RADIUS_KM, RATE_LIMIT | Defaults 22 km/h, 5 km and 600 requests per actor or client IP per API group per minute. Lower caps for login and actor generation |
| SERVER_PORT | Backend port, 8090 inside Compose |

For a single-host deployment, configure the environment once, run Compose, terminate TLS in front of port 3000 and allow long-lived SSE connections. Keep data services on the private network. Set the exact browser origin and use a trusted proxy for forwarded headers. Persist PostgreSQL and RabbitMQ volumes, monitor /actuator/health, request metrics and dead-letter depth, and back up PostgreSQL. A lower-storage build can compile on the host with the commands above, then run `docker compose build --build-arg BUILD=prebuilt api web` and `docker compose up --no-build -d`. This uses the same runtime stages.

For an evaluation deployment, use a separate database, set EVAL_ENABLED=true, set the test webhook secret, disable demo shortcuts and provide a grader-accessible HTTPS URL. For production, provision admin access through controlled account administration, replace the mock provider and disable demo credentials. Never reuse a demo database for production.

## Scope and tradeoffs

The measured burst is documented in [verification](docs/verification.md). A 50,000-order day, multi-node failover, large SSE fan-out and external AI service availability have not been load-tested. This design polls watched orders and uses one Redis node. A larger deployment should measure pool saturation, partition dispatch by region and use event fan-out for tracking. Credentials for a live payment gateway, road routing, verified traffic feeds, production merchant onboarding and public deployment are outside the supplied environment. Map tiles use OpenStreetMap and depend on network access. Demo coordinates, initial ratings and local food images are illustrative.
