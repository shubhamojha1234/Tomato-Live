# Tomato Live feature checklist

## Inspection before this run

The working tree contains Spring Boot, PostgreSQL with Flyway V1–V6, RabbitMQ, Redis, React and Vite. The previous source ZIP, the existing database and backups were retained. A new pre-change dump and a list of 311 order IDs were saved outside the repository. The private preview reported LOCAL_TEST. The inventory below reflects source inspection. Verification results are recorded separately.

| Phase | Already built | Partial | Missing | External partner for live operation |
| --- | --- | --- | --- | --- |
| 1 | Single-restaurant personal cart, authenticated customers, checkout | — | Revocable invite, participants, ownership, simultaneous edits, locking and host checkout | — |
| 2 | Per-order tracking, test charge, cancellation, refund, retry key | Item, tax, fee and ETA display for one restaurant | Several kitchens in one review, combined total and retry-safe split | — |
| 3 | Veg Mode, search, reviews, lunch and pickup collections | Dish photos, pricing and item availability, address and filters | Sizes, variants, variant stock, add-ons, contact and directions, packaging, additional collections and Healthy Mode with supplied nutrition | Restaurant-supplied facts and photos |
| 4 | Test payment and refund simulator | — | Funded offers, coupon validation and limits, discount preview, membership and late credits | Real billing and settlement excluded |
| 5 | Four issue categories, admin resolution, status and assistant | Case history | Agent conversation, escalation and takeover | Staff for live operations |
| 6 | Role registration, menu editing, open flag, availability, earnings and basic performance | Onboarding, inventory, reporting | Hours and pause UI, dish and cancellation reporting, payout preview, promotions, ad tracking, incentives, rider help and safety screens | Ads distribution, payouts, emergency and insurance providers |
| 7 | Restaurant search, menu, personal cart, time-slot booking for takeaway | Support assistant only | Dine-in discovery, reservations, capacity, cancellations and deals, natural-language meal selection and cart review | Dine-in payments excluded |
| 8 | Delivery destination | — | Gift recipient and note, flagged rescue, train seat and company expense prototypes | Safety rules, railway operations, corporate billing and authorization |

## Phase results

No phase is verified at inspection. Tests use a separate database. Financial operations use simulated funds.

### 1 · Group carts — verified
- Added V7, authenticated invite links with token rotation, restaurant binding, attributed quantities, host lock and host checkout. Guests use distinct customer accounts. Revoking replaces the link for everyone and keeps contributions.
- Passed `scripts/features.py 1` on isolated PostgreSQL. Invalid and rotated links, cross-kitchen items, two concurrent increments, ownership, locked changes, role checks, simultaneous host retries and cancellation were covered.
- Passed Chromium `scripts/feature_ui.py group` with two customers. Checked sharing, guest controls, host review, the existing unpaid order page and cancellation.

### 2 · Multi-restaurant checkout — verified
- Added V8 and a separate combined basket for immediate deliveries. Each kitchen gets an independent order. Fees, tax, dishes, delivery estimates and the total are reviewed before placement. A separate button explicitly confirms all pending test charges.
- Passed `scripts/features.py 1 2` including simultaneous checkout retries, stale review/key rejection, access control and refund isolation. Chromium `scripts/feature_ui.py combined` passed across two demo restaurants, including both test payments.

### 3 · Menu and discovery — verified core, limited photo testing
- V9 adds named size variants, an optional paid add-on per variant, shared size stock, restaurant photo URL and contact, directions, packaging labels, and optional calories and protein per serving. Healthy Mode requires both values, at most 500 kcal and at least 15 g protein. New collections use 20 g+ protein or eligible packaging.
- Passed phases 1–3. Verified restaurant ownership, add-on pricing and required prices, simultaneous stock exhaustion, cancellation restock, explicit zero stock, missing nutrition exclusion, profile data and label filtering. Chromium `options` passed kitchen editing, mobile discovery, directions link and combined filters.
- Restaurants supply photos by HTTPS URL. The test checked profile data, without relying on third-party photo hosting or testing navigation in Google Maps. Variants appear as separately priced choices.

### 4 · Offers, test membership and late credits — verified
- V10 adds fixed-value restaurant coupons, minimum spend, expiry, pause, global and customer caps. The single-shop cart applies discounts before tax. Combined and group orders retain standard pricing.
- Test-only membership costs ₹99 in simulated funds for 30 days, with five eligible delivery fee waivers and no renewal. A scheduled order delivered past the end earns one ₹30 test discount. Cancellations free reserved benefits.
- HTTP phases 1–3 passed on V10. The initial phase 4 test server used lazy startup and failed to dispatch. Rerunning with normal consumers passed the coupon race, foreign restaurant, expiry, paused offer, total mismatch, consent, membership, late delivery and credit reuse checks. Chromium `benefits` verified an invalid coupon explanation, disabled checkout, valid offer, membership and the discounted total through placement.

### 5 · Customer support — verified
- V11 keeps the four original categories and the support assistant. Ticket conversations poll for updates, preserve messages and resolution, support priority escalation and let a signed-in admin take over. No external messages are sent.
- HTTP phase 5 covered each category, customer and staff authorization, repeated escalation, agent claiming, closed-case rejection and assistant responses. Chromium `chat` verified both sides of a conversation through resolution.

### 6 · Restaurant and rider tools — verified in demo
- V12 extends self-service role signup with profile setup, daily IST hours (including overnight), order pause, item and variant inventory, sales and cancellation totals, dish sales, simulated net payouts, funded offers and preview-only ad impressions and clicks.
- Riders use existing online and offline controls, a vehicle and area profile, per-trip base pay and a simulated ₹10 incentive for completed totals of ₹500 or more. In-delivery requests go to the admin dashboard.
- HTTP phase 6 passed closed/paused checkout, unauthorized and inactive ad controls, deduplicated metrics, paid delivery, cancellation report, payout, earnings, incentive, rider access and admin reply checks. Chromium `partners` passed dashboard setup, ad controls, payout and both prototype safety screens. No emergency service, insurance, real KYC, transfer or public ad distribution is connected.

### 7 · Dine-in and meal assistant — verified with limits
- V13 provides one-hour IST seatings, party-size checks, time and venue discovery, per-seating deals, capacity edits, owner and customer cancellation. Dine-in has no bill payments.
- Meal assistant uses local inverse-document-frequency ranking of live menu names, descriptions and cuisine, simple quantity and budget parsing, plus Veg and Healthy filters. It presents alternatives with total cost and prepares one selected dish and quantity in a cart. No external language model, allergy validation or automatic order/payment.
- Phase 7 passed concurrent last seats, overlapping times, unauthorized edits, capacity reduction, cancellation and rebooking, invalid budgets, stale totals and protection of existing carts. Chromium `meals` verified discovery, reservation, cancellation and a two-serving meal total with no new order.

### 8 · Gifts and demo prototypes — verified with limits
- V14 adds a separate gift recipient and optional note to delivery checkout. The delivery address belongs to the recipient. No notification is sent. Gift details are shown on authorized order and dashboard screens.
- Only when DEMO_ENABLED is true, RESCUE_DEMO, TRAIN_DEMO and CORPORATE_DEMO individually control the prototypes (default true). No external requests, resale, train delivery, employer approval or funds movement occurs. Food Rescue simulates a one-time claim for a recently ready, cancelled non-gift delivery. Train seats use a fictional train. A demo company account has a ₹2,000 expense limit and lists eligible completed non-gift orders.
- HTTP phase 8 passed missing recipient, access and isolation, claim race, invalid seat, tracking demo requests, completed expense reporting and duplicate rejection. Chromium `special` verified flagged screens, sample train, company signup, gift validation, placement and cancellation. External operations remain unconnected.

## Cross-phase checks

- All eight HTTP groups passed in one run with separate accounts. Early combined tests shared a restaurant and inflated the cancellation totals for the reporting fixture. Separate per-phase fixtures corrected the test. Additional checks passed for a real coupon expiry boundary, minimum spend and per-customer limits across accounts.
- Existing payment decline and retry, refund, support assistant, tickets and admin resolution passed in Chromium. Immediate delivery passed checkout, dispatch, tracking, review and analytics. Scheduled pickup passed booking through collection and review. Scheduled delivery passed cancellation and restored capacity, then a timed handoff with no early offer. In that individual run the rider saw the offer 0.2 seconds after its due time.
- The frontend production build passed. See [role walkthrough](preview-guide.md) and [endpoint reference](api.md#feature-extension-reference). All browser test orders and seeded test data used a separate database.

- The original storefront regression also passed mobile reorder without creating orders, cart replacement confirmation, Veg Mode, search, current pricing, collections, pickup handoff and hiding empty results.
- The final Maven build passed 32 Java tests with zero failures, skips or errors. Demo-disabled tests rejected all three prototype endpoints. [Machine-readable test outcomes](feature-tests.json) list the test names, HTTP groups and browser scenarios.

## Private preview verification · 24 December 2026

- The running API matched the saved backend JAR and all 13 served frontend files matched the saved build. All 14 migrations succeeded. Health returned UP and payment mode was LOCAL_TEST.
- The storefront loaded 13 restaurants including 12 demo kitchens. Demo sign-in succeeded for customer, restaurant, rider and admin. Browser checks covered mobile Veg Mode, reorder previews, order and refund details, Get help, delivery windows, the slot editor, admin analytics, the support inbox and rider safety screens. No near-term quick pickup slots qualified during this check.
- All 311 earlier orders matched their pre-migration contents. Seven subsequent orders were preserved for a total of 318. The 23 monitored table checksums stayed unchanged during these checks. The transaction tests above ran separately, without placing new preview orders during this pass.

## Ask Tomato · 24 December 2026

- [x] V15 applied. The 318 orders from the pre-change backup matched the live database row for row. The preview checks added four subsequently cancelled test orders in new accounts.
- [x] All 34 Java tests passed. The new cases covered stale prices, concurrent confirmation, capacity changes, unauthorized accounts, required consent and idempotent receipts. Four local parser tests passed.
- [x] Chromium at the private preview origin passed a tagged veg meal under ₹300, cart edits, a changed total requiring confirmation, test payment, receipt retry, tracking, a missing-item ticket and cancellation. Normal checkout also passed.
- [x] Four guests could select a real alternative for a full seating. The backend returned one reservation ID for repeated confirmation. A second customer taking the remaining seats during review stopped the booking and prompted another choice. Confirmed cancellation released the seats.
- [x] The private demo still showed 13 restaurants, all four account dashboards, order details, delivery windows and support. No real charges or public release.
- Local demo only. See [Ask Tomato walkthrough and limits](ask-tomato.md).

## Ask Tomato concierge · 24 December 2026

- [x] Reproduced an ignored follow-up during a pending request and a chat crash on a simulated malformed HTTP 502. Verified queued replies, a visible error and recovery on the next request.
- [x] The saved build passed 36 Java tests and seven Node checks. These covered ownership, stale confirmations, confirmed profile and address changes, exclusions and coupon eligibility. Valid and paused coupons were checked in isolated backend tests. Dosa District had no active coupon in the preview.
- [x] Chromium verified the booking corrections, the veg budget and exclusion prompt, unmatched and ambiguous hostel addresses, profile and filter changes, refund and ticket reads, an invalid coupon, unsupported taxi requests and undoing a cart addition.
- [x] Saved preview checks passed for changed cart totals, test checkout, retries, a full seating with an alternative, duplicate booking prevention, tracking, a missing-item report, cancellations and regular checkout.
- [x] On resume, all 323 pre-change orders matched the backup row for row. The four added test orders were cancelled. The running API artifact and all 15 web files matched the saved build. Health was UP and payment mode was LOCAL_TEST.
- [x] On resume, Chromium denied microphone permission and typing still worked. The exact two booking prompts kept four guests and tomorrow, changed the time choices to 8 AM and 8 PM and offered a separate eight-guest choice. Speech recognition was also disabled in a simulated unsupported browser and typing worked there.
- [x] A simulated transcript appended to a draft. Editing two guests to four produced no chat turn until manual send, then one edited message and a reply for four.
- [ ] Real microphone capture and speech accuracy need a device with a working microphone. No live language model was tested. See the [customer guide](ask-tomato.md#test-your-own-microphone) and [service mapping](api.md#concierge-extensions).
