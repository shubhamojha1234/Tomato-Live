# Scheduled delivery

Customers can request an arrival window at one restaurant. Times on the storefront and dashboards use Bengaluru time (IST). The database stores timestamps with time zones. The restaurant can accept payment-confirmed orders right away and mark them ready when the food is prepared.

## Try the demo

1. Open the app in separate tabs for the restaurant, customer and rider. In each tab use **Sign in → Try a demo account**.
2. Choose **Restaurant** for Meghana Foods, open **Delivery windows**, enter a start about an hour ahead in IST, choose a duration, set capacity to one and select **Add window**. Use **Save** to adjust an existing capacity.
3. As **Customer**, add a dish from the same restaurant. In your cart choose **Delivery → Schedule delivery**, select the window, place the order and use the successful test card. The detail page shows the window and the expected time for rider matching. Checkout defaults to **As soon as possible**.
4. As the restaurant, check that the slot has one booking and no space left. Accept the order and mark it ready. A rider who is online nearby should only get an offer once the displayed matching time arrives. If the kitchen finishes later, matching starts when the order becomes ready.
5. To try cancellation, cancel a paid order before its matching time. Check that the test refund succeeds, the booking is released and no offer appears. For a quicker dispatch demonstration, choose a window starting a few minutes from now so the travel allowance has already elapsed, then accept and mark ready.

## Booking and dispatch

The [endpoint reference](api.md#orders-and-riders) covers creating, listing and resizing windows. Restaurant windows cannot overlap, though one can start when the previous one ends. Each supports 1–500 orders. A restaurant cannot lower capacity below reservations already made. A full window remains visible in checkout with the **Full** label. The server checks again when the customer places the order.

The migration in `V6__scheduled_delivery.sql` adds delivery windows, a nullable foreign key scoped to the restaurant, a nullable dispatch time and a partial index. Existing orders keep their original fulfillment mode. The database disallows booking pickup and delivery together. The order transaction takes the same kind of slot lock as pickup. A separate count after acquiring that lock includes all committed orders except cancellations. Unpaid orders hold capacity until cancelled. Retrying an identical checkout with the same idempotency key returns the original order.

The dispatch time is the start of the window minus three minutes for rider approach and the estimated kitchen-to-customer trip. Travel minutes use the live ETA model, rounding up the great-circle distance multiplied by 1.25 and divided by the configured speed (22 km/h by default). The order records this time at checkout. The estimate cannot guarantee an arrival time. Late preparation, traffic or a shortage of riders can delay delivery.

Only a paid order marked READY enters the durable dispatch queue. The relay waits for the later of readiness and the calculated time. The worker checks the order under lock before matching, even on an early or repeated message. Scheduled pickup bypasses dispatch. Immediate delivery still enters dispatch on READY. Waiting for a future dispatch time is excluded from active dispatch demand, delivery duration metrics and rider delay alerts. Customer tracking shows the window until dispatch is due, then switches to normal live ETA updates.

A customer can cancel a PLACED order, plus an ACCEPTED or READY scheduled delivery before the calculated dispatch time. Existing restaurant and admin cancellation rules still apply. A successful cancellation removes pending dispatch work, frees capacity and starts the existing test refund for a paid order.

## Verification

All 31 JUnit tests passed against PostgreSQL, Redis and RabbitMQ, with zero failures or skips. The Vite production build also passed. In the queue timing test the first offer was created 96 ms after it became due. In a separate browser run the rider saw the offer after 1.0 s and completed delivery while the customer tracked it live. These observations cover individual test runs and do not predict delivery times under load.

Browser checks passed for adding and resizing delivery windows, disabling full windows, cancellation and refund, immediate delivery and scheduled pickup. All orders in these tests used an isolated demo database and local test payments. The private preview passed read-only checks for demo sign-in, delivery and pickup controls, order history, support and the storefront.

Run the backend integration tests with the [project setup](../README.md). The delivery cases in `ApiTest` cover overlapping windows, ownership, simultaneous reservations of the last space, changed capacity, stale bookings, retries, early and late readiness, duplicate worker messages, rider completion and cancellation with a test refund.

Run the following checks on an isolated demo instance with local test payments. They create orders and update demo accounts.

```sh
export BASE_URL=http://localhost:3000
python scripts/delivery_flows.py
python scripts/sprint_flows.py pickup
python scripts/browser_flow.py
```
