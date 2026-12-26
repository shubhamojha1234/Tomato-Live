# Tomato Live checkout, support and pickup

## What changed

The existing cart, price calculation, single-restaurant checkout, cancellation rules, order history, tracking stream, reviews, assistant and role dashboards remain in use. The old payment callback and simulated refund covered the original demo. The new checkout adds an official Stripe test integration with separate attempts, retries and refund status. Tickets and pickup slots are new.

## Try the private demo

Use **Sign in → Try a demo account** in separate tabs opened at the root of the app. Avoid duplicating an already signed-in tab because the browser can copy its session. Demo accounts share the same orders.

1. As **Customer**, choose Meghana Foods, add a dish and place a delivery order. Choose **Declined** and pay. The restaurant cannot accept it yet. Choose **Approved** and retry. The order number stays the same. Before restaurant acceptance, cancel and watch **Refund** become **Succeeded**. Check the restaurant's **History** for the same order.
2. In **My orders**, open **Get help**. On the order page you can also ask the assistant about payment or a delay, then open a ticket with the suggested issue. Choose an issue, describe it and submit. As **Admin**, find the order number under **Support tickets → Open**, choose **Resolve ticket**, enter a reply and send it. The customer sees **Resolved** and the note.
3. As **Restaurant**, select Meghana Foods in the demo chooser. Open **Pickup slots**, choose a future date and time in India and set capacity. Add a slot, then change capacity with **Save** if needed. As **Customer**, add a dish from that restaurant and choose **Pickup** at checkout. Select a time and pay with the approved test method. The kitchen can now **Accept order → Ready for pickup → Mark collected**. The order page shows the pickup address and time. Collection unlocks the existing review form.
4. **Delivery** stays selected by default. For a delivery, the rider must go online, accept the offer after **Mark ready**, pick up and deliver as before.

## Test-only payments

The browser sends only a predefined test choice. The server computes the amount in INR paise, attaches order and attempt IDs and confirms a PaymentIntent through the official Stripe Java SDK. The provider key is server-side. No card details are entered or stored.

- With no key, the SDK uses an in-process transport for local success, card decline and refund responses. The UI displays **Local simulator**. This exercises request construction, SDK deserialization and application behavior. It does not validate an external Stripe account or connectivity.
- To use Stripe's hosted test environment in an isolated installation, supply `STRIPE_TEST_SECRET_KEY` through the server environment. Only Stripe secret keys with the test prefix are accepted. Supply `STRIPE_TEST_WEBHOOK_SECRET` from the Stripe test event destination or Stripe CLI for signed events. Never commit either value. No live mode is available. Complete pending refunds before changing test environments.
- Listen for `payment_intent.succeeded`, `payment_intent.payment_failed`, `refund.created`, `refund.updated` and `refund.failed`. The SDK verifies the original bytes and timestamp. Live events and mismatched references, currency or amounts cannot settle an order.
- Checkout saves a provider idempotency key before contacting Stripe. Ambiguous requests retry the same attempt and card for up to 23 hours. Processing blocks cancellation. Successful cancellation of a paid order queues a full test refund. The worker retries temporary failures and checks pending refunds. No partial refunds or real charges are supported.
- The old signed callback is retained only in local mode to preserve the existing API. Its separate `WEBHOOK_SECRET` does not authorize Stripe events.

## API additions

All paths use the `/api` prefix. Use a bearer token except for the signed webhook. The interactive API reference is at `/docs`.

| Path | Access and body |
| --- | --- |
| POST /payments/test/{orderId} | Owner customer. `{"card":"SUCCESS"}` or `{"card":"DECLINE"}` |
| POST /payments/stripe/webhook | Stripe test event JSON and Stripe-Signature header |
| GET /orders/{id}/tickets | Owner customer. Returns tickets including status and resolution |
| POST /orders/{id}/tickets | Owner customer. `{"category":"MISSING_ITEM","description":"The rice was missing"}` |
| GET /admin/tickets?status=OPEN&page=0 | Admin. OPEN or RESOLVED, 25 per page |
| POST /admin/tickets/{id}/resolve | Admin. `{"resolution":"We confirmed your refund."}` |
| GET /restaurants/{id}/pickup-slots | Customer or owning restaurant. Future slots with capacity and remaining places |
| POST /restaurant/pickup-slots | Restaurant. Send a future ISO timestamp with offset in `starts_at` and an integer `capacity` from 1 to 500 |
| PUT /restaurant/pickup-slots/{id} | Owning restaurant. `{"capacity":4}` |
| POST /orders | Existing checkout and Idempotency-Key header. Supply `pickup_slot_id` instead of a destination for pickup. Omit it for delivery |

Order details and tracking include `fulfillment`, `pickup_slot_id`, `pickup_time`, `payment_status`, `payment_provider` and `refund_status`. On an SDK-paid cancellation the original payment remains SUCCEEDED. Refund progresses separately from NONE to PENDING and then SUCCEEDED or FAILED. Legacy refunded orders retain their previous payment status.

## Data integrity

- Flyway V3 adds payment attempts, a unique refund per order, and a signed notification ledger. Notifications can only update existing orders. Replayed valid Stripe IDs return success without a second payment or order.
- V4 adds tickets. Allowed categories are LATE_ORDER, MISSING_ITEM, WRONG_ITEM and PAYMENT_ISSUE. A partial unique index limits each category to one open case per order. The conditional resolution update prevents overwriting a prior reply. Resolving a payment ticket does not itself trigger a refund.
- V5 adds pickup slots and a nullable order reference. All existing orders remain delivery orders. The composite foreign key enforces the same restaurant. Checkout and capacity edits both lock the slot row, then count bookings in a new statement within the same PostgreSQL transaction. A losing checkout gets 409 and keeps its cart. Each non-cancelled order consumes one space, including unpaid orders. Unpaid reservations do not automatically expire before the pickup time. Cancelling frees capacity.
- Times display in Asia/Kolkata. Pickup has zero delivery fee, no delivery ETA and no rider dispatch. The existing READY and DELIVERED states display as **Ready for pickup** and **Collected**. Only the owning kitchen can confirm collection. Pickup orders are excluded from average delivery time.

## Verified in this sprint

The Java suite passed all 24 tests with zero failures, errors or skips against an isolated PostgreSQL database, Redis and RabbitMQ. Five concurrent copies of one signed Stripe event produced one notification record, one successful payment and one order. Two distinct customers competing for a single remaining pickup place produced one booking and one HTTP 409. A later cancellation released the place. A forced dispatch attempt on a ready pickup produced no rider offer. A subsequent delivery reached its rider and completed.

Chromium checks passed for mobile checkout, decline and retry on one order, kitchen gating, cancellation and full test refund, the assistant, ticket creation and resolution, slot creation and editing, checkout, collection, review and the original rider delivery workflow. The frontend production build passed. The private preview also passed a separate read-only check of the catalog, demo sign-in, order page, slot editor and admin inbox. Hosted Stripe test transactions remain unverified without test credentials.

## Reproduce verification

Run the Maven suite using the repository README. For browser tests use an isolated demo database with the simulator enabled, a seeded catalog, Playwright and Chromium. These checks create test orders, tickets, slots and reviews.

```sh
export BASE_URL=http://localhost:3000
python scripts/sprint_flows.py payments support pickup
python scripts/browser_flow.py
```

The first script runs payment decline, retry and refund, a customer/admin ticket round trip and pickup from scheduling through review. The second checks normal delivery, rider actions, tracking, assistant, reviews and analytics. The API suite also checks permission boundaries, signature validation, concurrent duplicate notifications, last-slot contention, cancellation, capacity conflicts and dispatch isolation.
