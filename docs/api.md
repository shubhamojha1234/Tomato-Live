# HTTP reference

Open [/docs](http://localhost:3000/docs) for Swagger UI and [/v3/api-docs](http://localhost:3000/v3/api-docs) for OpenAPI 3.1. The tables below use the prefix `/api`. Requests and responses are JSON unless indicated. All successes use HTTP 200. Amounts are rupees, with up to two decimal places. Every protected request uses `Authorization: Bearer <token>`. IDs are opaque strings. Time fields are UTC ISO timestamps except for GPS timestamps in Unix milliseconds. Coordinates follow Redis GEO's supported latitude range, conservatively restricted to ±85°, and longitude ±180°.

An error looks like `{"error":{"code":409,"message":"Offer expired or closed"}}`. Common codes are 400 for malformed input, 401 for missing or invalid credentials or signatures, 403 for role or ownership violations, 404 for missing data or disabled fixtures, 409 for conflicts and illegal transitions, and 429 for rate limits. Check the message before retrying. Send no credentials to a third-party origin.

## Accounts and discovery

| Method and path | Caller and input | Result |
| --- | --- | --- |
| POST /auth/register | Public. `{name,email,password,role,location?:{lat,lng}}`. Password 8–72 bytes. CUSTOMER (default), RESTAURANT or RIDER | `{id,name,role,token}` |
| POST /auth/login | Public. `{email,password}` | Same session |
| POST /auth/demo?role=RESTAURANT&kitchen=kitchen-01 | Public only with DEMO_ENABLED. Role required. Optional seeded kitchen ID | Same session |
| POST /auth/logout | Any signed-in account | `{logged_out:true}` revokes all existing tokens for that account |
| GET /config | Public | `{demo:boolean,payment_mode}` |
| GET /me | Current account | Profile, including capacity and load for riders |
| PUT /me | Current account. `{name,address?,location?:{lat,lng}}` | Updated profile |
| GET /restaurants | Public. Optional `?veg=true` | Listed kitchens with price, rating, dish names and pickup locations. Veg Mode restricts matching to available, explicitly tagged dishes |
| GET /restaurants/{id} | Public. Optional `?veg=true` | Kitchen, matching menu and latest reviews |
| GET /collections | Public. Optional `?veg=true` | [Current lunch dishes and available campus pickup times](storefront.md), including radius in metres and time window in minutes |
| PUT /restaurant | Kitchen. `{cuisine,address,location:{lat,lng},prep_minutes,is_open}` | Updated own kitchen |
| POST /restaurant/menu | Kitchen. `{name,description,price,image,veg,available}` | Created dish |
| PUT /restaurant/menu/{id} | Owner kitchen, same fields | Updated dish |
| DELETE /restaurant/menu/{id} | Owner kitchen | `{id}` soft delete |
| GET /cart | Customer | Array of cart lines |
| PUT /cart | Customer. `{item_id,quantity,replace?}`. Set quantity to zero to remove. Set replace to switch kitchens | Updated array |
| GET /favorites | Customer | Array of `{restaurant_id}` |
| POST /favorites/{id} | Customer. Toggle restaurant | Updated array |
| POST /orders/{id}/review | Buying customer, after delivery. `{rating:1..5,comment}` | One review per order |

Menu image keys are biryani, pizza, burger, curry, dosa, noodles, rolls, cake, momos, salad, coffee and pasta. Images are illustrative. Restaurant and dish search run over the returned catalog.

## Evaluation actors

Set EVAL_ENABLED=true on an isolated evaluation instance. POST /eval/actors is unauthenticated there. The default deployment disables it. Limits per call are 500 riders, 200 restaurants, 500 customers and capacity 1–10. Accounts use the supplied point. Riders start offline. Each generated kitchen has one INR 100 meal and stays out of public discovery.

```json
{"riders":100,"restaurants":10,"customers":50,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}
```

```json
{"riders":[{"id":"...","token":"...","capacity":2}],"restaurants":[{"id":"...","token":"..."}],"customers":[{"id":"...","token":"..."}]}
```

## Orders and riders

| Method and path | Caller and input | Result |
| --- | --- | --- |
| POST /restaurant/delivery-slots | Restaurant. `{starts_at,ends_at,capacity}` using ISO timestamps with offsets and capacity 1–500 | New future delivery window. Overlaps return 409 |
| PUT /restaurant/delivery-slots/{id} | Owning restaurant. `{capacity}` | Updated window. Capacity below the number booked returns 409 |
| GET /restaurants/{id}/delivery-slots | Customer or owning restaurant | Future windows sorted by start with capacity and remaining spaces, including full windows |
| POST /orders | Customer. Required `Idempotency-Key` header, 1–150 characters. Body below | Order and lines. Same key and same parsed input return the original order with current state |
| GET /orders?page=0 | All roles, own records or all for admins, 100 per page | Order summaries, newest first |
| GET /orders/{id} | Owner, kitchen, assigned courier or admin | Detail including `id,status,fulfillment,pickup_time,delivery_slot_id,delivery_start,delivery_end,dispatch_at,dispatch_waiting,total,payment_status,refund_status,rider_id,items,history,rider_location,eta_minutes` |
| GET /orders/{id}/reorder | Owner of a completed delivery or pickup | Original quantities, current availability and prices, existing cart restaurant and revision |
| POST /orders/{id}/reorder | Same owner. Send the reviewed `revision` and `replace: true` to confirm replacing a nonempty cart | Rebuilds only the cart. Returns 409 on stale review, closed kitchen, missing confirmation or no available dishes |
| POST /orders/{id}/status | State-specific actor per README, `{"status":"READY"}` | Updated order |
| POST /riders/{id}/location | Matching rider. `{lat,lng,timestamp}`, ISO 8601, Unix seconds or ms. Time defaults to receipt. Also accepts latitude and longitude | Latest point and timestamp. Automatically online for 60 seconds |
| POST /riders/{id}/offline | Matching rider | `{"online":false}` |
| GET /riders/{id}/offers | Matching rider. Optional `?details=true` (default `false`) | `{"offers":[{"offer_id":"...","order_id":"..."}]}` (or `{"offers":[]}` when empty). With `?details=true`, also includes `expires_at`, `distance_m`, `surge`, restaurant, pickup/drop-off addresses and coordinates, and optional delivery window |
| POST /riders/{id}/offers/{offerId}/accept | Matching rider, no body | Order summary with `rider_id`. State remains READY until pickup |
| POST /riders/{id}/offers/{offerId}/reject | Matching rider, no body | `{order_id,state:"REJECTED"}` and a new queue request |
| GET /orders/{id}/track | Owner customer or admin. Accept text/event-stream | Tracking SSE snapshots |
| POST /support/ask | Owner customer. `{"order_id":"...","question":"Why is it late?"}` | `{order_id,answer,status,payment_status,delay_reason,suggested_issue,tools}` |
| GET /performance | Rider or kitchen | Completed count, earnings or sales and order count |
| GET /admin/stats | Admin | Current counts, times, payment and delay breakdowns and performance tables |

For [scheduled delivery](scheduled-delivery.md), add `delivery_slot_id` to the delivery request below. Omit it for immediate delivery. A full or past window returns 409. `pickup_slot_id` and `delivery_slot_id` are mutually exclusive. The customer can cancel while PLACED or while `dispatch_waiting` is true.

The brief leaves the order-create body open. Use menu IDs from the restaurant detail. Quantity is 1–50. A shop must be open. A delivery pin can also be supplied as `dropoff` with a separate string `address`. Without a pin, the saved customer point is used. Only evaluation kitchens can omit the lines. Omit all monetary fields. A repeated customer key with changed parsed inputs returns 409. The minimal fixture body is `{"restaurant_id":"<generated id>"}`.

```json
{
  "restaurant_id":"kitchen-01",
  "items":[{"item_id":"kitchen-01-0","quantity":2}],
  "delivery_address":{"address":"12 Church Street","lat":12.9738,"lng":77.604}
}
```

Use `curl -N -H "Authorization: Bearer $TOKEN" -H "Accept: text/event-stream" "$BASE/api/orders/$ID/track"`. The event name is `tracking`. Each event has a millisecond ID, a retry interval and a JSON data line with summary fields, status history, rider coordinates or null, and ETA minutes or null. Clients may send Last-Event-ID. The server resynchronizes on every connection using current state and transition history. It does not replay a GPS trail. Streams finish at delivery, cancellation or token expiry. The React client uses streaming fetch to send a bearer header and reconnects after interruptions.

## Payments

The checkout uses Stripe's Java SDK in test mode. For all additional routes, payloads and state transitions, see [test payments, order tickets and scheduled pickup](sprint.md). The original signed mock endpoints below remain available when no Stripe test key is configured.

### Legacy signed callbacks

POST /payments/mock/{id} requires the customer's JWT. This mock provider reads the persisted total and makes an independent signed HTTP request to POST /payments/webhook. The webhook requires no bearer token. The response contains `{id,order_id,payment_status:"SUCCEEDED"}`. For an external test provider, sign the actual bytes exactly once.

```python
import hashlib, hmac, json, os, time, urllib.request, uuid
payload = {"id": str(uuid.uuid4()), "type": "payment.succeeded",
           "data": {"order_id": order["id"], "amount": order["total"]}}
raw = json.dumps(payload, separators=(",", ":")).encode()
t = str(int(time.time()))
signature = hmac.new(os.environ["WEBHOOK_SECRET"].encode(),
                     t.encode() + b"." + raw, hashlib.sha256).hexdigest()
request = urllib.request.Request(base + "/api/payments/webhook", data=raw,
    headers={"Content-Type":"application/json", "X-Signature":f"t={t},v1={signature}"})
print(urllib.request.urlopen(request, timeout=10).read())
```

The five-minute tolerance applies to future and past timestamps. A changed byte or timestamp invalidates the signature. Successful events are single-use, even with a different order ID. Duplicate success, closed orders and replay return 409. Consumers should reconcile uncertain outcomes through the order detail endpoint.

Public health is at GET /actuator/health. Admin-only Micrometer metrics are at GET /actuator/metrics and GET /actuator/metrics/{name}, outside /api.

## Feature extension reference

All paths below are relative to `/api`. JSON object names use snake case. Authentication uses the existing Bearer JWT unless marked public. Mutation examples can be run on a separate local-test instance with [the HTTP test script](../scripts/features.py). See the [checklist](feature-checklist.md) for limitations.

| Endpoint | Role and payload | Behavior |
| --- | --- | --- |
| POST /groups/{restaurant} | Customer | Creates an empty shared cart and returns an invite token. Use the storefront URL `/group/{invite}` |
| GET /groups/{invite} | Customer | Current contributors, quantities, lock and host flag |
| POST /groups/{invite}/items | Customer, `{item_id,delta}` | Atomically adds or subtracts from the caller’s own quantity. Zero remaining removes the line |
| POST /groups/{invite}/revoke | Host | Rotates the token immediately |
| POST /groups/{invite}/lock?locked=true | Host | Locks the basket and records the reviewed subtotal. Use false to unlock |
| POST /groups/{invite}/checkout | Host, `{address,dropoff:{lat,lng}}` | Creates one unpaid order. A repeat returns the existing ID |
| GET or POST /combined/items | Customer, POST takes `{item_id,delta}` | Separate multi-kitchen shopping basket |
| POST /combined/review | Customer, `{address,dropoff:{lat,lng}}` | Current orders grouped by kitchen, tax, fee, ETA in minutes, final total and review string |
| POST /combined/checkout | Customer, `{destination,review}` and Idempotency-Key | The destination matches the review request. Revalidates all parts and commits all orders atomically |
| GET /combined/{id} | Batch owner | Separate order IDs, payment, cancellation and refund status |
| GET /discover | Public query parameters veg, healthy and packaging | Available matching dishes and restaurant IDs |
| PUT /restaurant/profile | Restaurant, `{contact,photo}` | Photo is an HTTPS URL |
| PUT /restaurant/menu/{id}/facts | Restaurant, `{packaging,calories,protein_g,stock}` | Blank nutrition should be null. Stock is per variant |
| POST /restaurant/menu/{id}/variants | Restaurant, `{size,price,stock,veg,addon,extra}` | Creates priced menu choices. Add-on and extra price are both optional together |
| GET or POST /restaurant/offers | Restaurant, `{code,amount,minimum,expires_at,usage_limit,per_customer}` | Fixed INR discounts. POST /restaurant/offers/{id}/pause toggles eligibility |
| GET /benefits/{restaurant} | Customer | Eligible account balance, pass and published offers |
| POST /membership | Customer, `{"confirm_test":true}` | Records a simulated ₹99 pass with no external billing |
| POST /benefits/quote | Customer, `{restaurant_id,items,pickup,benefits:{code,member,credit}}` | Returns discount, net subtotal, tax, fee and final total |
| POST /orders | Customer, existing body with optional `benefits` and `gift` | Include `benefits.expected_total` from review. The delivery-only gift object includes recipient and optional note |
| GET or POST /tickets/{id}/messages | Customer owner or admin, `{action,message}` | MESSAGE or ESCALATE. TAKEOVER requires admin. Resolution appends to the thread |
| PUT /restaurant/setup | Restaurant, `{cuisine,address,contact,opens,closes,paused}` | Local daily opening hours in IST |
| GET /restaurant/report | Restaurant | Kitchen, sales, cancellations, test payout, dishes, demo ad performance |
| POST /restaurant/ads | Restaurant, `{headline}` | Create preview ad. POST /restaurant/ads/{id} toggles it |
| GET /demo-ads and POST /demo-ads/{id}?clicked=true | Customer | In-app demo campaigns and distinct-account view or click tracking |
| PUT /rider/setup and GET /rider/report | Rider, `{vehicle,zone}` | Setup, historical trip pay, incentives and help replies |
| POST /rider/help/{order} | Assigned rider during a delivery, `{text}` | Open help request. Admin GET /admin/rider-help and POST /admin/rider-help/{id} with text |
| GET or POST /dining/slots | Customer or kitchen can list, restaurant creates with `{starts_at,seats,deal}` | One-hour seatings. Restaurant updates capacity via PUT /dining/slots/{id} with count |
| POST /dining/slots/{id}/book | Customer, `{count}` | Reserves a party under a slot lock. GET /dining/reservations and POST /dining/reservations/{id}/cancel for both roles |
| POST /meal/suggest | Customer, `{text,veg,healthy}` | Current menu alternatives and all-in delivery totals |
| POST /meal/prepare | Customer, `{restaurant_id,items,total,replace}` | Changes the personal cart only. Requires confirmation to replace a nonempty cart |
| GET /prototypes/flags | Customer | Which demo panels are enabled |
| GET /prototypes/rescue and POST /prototypes/rescue/{id} | Customer | Anonymized demo listing and single claim |
| GET or POST /prototypes/train | Customer, `{item_id,coach,seat}` | Fictional request history, no dispatch |
| POST /prototypes/account | Customer, `{department}` | Creates demo allowance |
| GET /prototypes/expenses and POST /prototypes/expenses/{id} | Customer, `{purpose}` | Company demo report. Submit an eligible completed order by ID |

## Ask Tomato

All actions require a customer bearer token. The local interpreter uses the existing restaurant, meal, cart, order and dining reads. `POST /api/meal/suggest` also accepts optional `area`, `restaurant_id`, `near` (latitude and longitude as `lat`, `lng`), `non_veg`, `quantity` and `budget` in rupees. Results include menu imagery, restaurant address, veg tag and distance for nearby searches.

`POST /api/ask/review` prepares the following actions. A review does not submit the action.

| action | Other fields |
| --- | --- |
| CHECKOUT | destination with address and dropoff containing lat and lng, optional coupon. Items come from the authenticated personal cart. |
| NAME | name for the authenticated customer’s display name |
| ADDRESS | destination with address and dropoff containing lat and lng for the customer’s single saved address |
| BOOK | id of a future dining slot and party size as party |
| CANCEL_TABLE | id of the customer’s future reservation |
| CANCEL_ORDER | id of a cancellable customer order |
| TICKET | id of the customer order and report containing category and description |

Render the returned details and action. Only after the customer presses the matching confirmation button, send `POST /api/ask/confirm` with the server-issued `token` and `confirmed` set to true. The token is valid for ten minutes before first use. A completed token replays the original result ID. On an ambiguous network failure retry the same token. On a stale review (409) get a new review or new available slots and wait for a fresh confirmation. Check the separate payment_status field on checkout.

### Concierge extensions

| Customer request | Approved service |
| --- | --- |
| Search and exclusions | GET /api/restaurants and POST /api/meal/suggest. Optional exclude list is matched against menu names and descriptions before ranking. The acharya flag uses the existing campus radius. |
| Offers and draft | GET and PUT /api/cart, GET /api/benefits/{restaurant}, POST /api/benefits/quote. Optional coupon on CHECKOUT is repriced on confirmation. |
| Booking | GET /api/dining/slots now includes near_acharya. GET /api/dining/reservations filters existing conflicts. BOOK and CANCEL_TABLE invoke Dining. |
| Tracking, refunds, support | GET /api/orders and /api/orders/{id}, GET /api/orders/{id}/tickets. CANCEL_ORDER and TICKET invoke Orders and OrderSupport. |
| Profile and locations | GET /api/me and the customer’s own recent orders. NAME with name or ADDRESS with destination invokes AuthApi.update only after a server review. The receipt references the authenticated account. |
| Preferences | GET /api/favorites plus existing storefront filter state. Veg and Healthy switches have a local confirmation. No invented server preference record. |

GET /api/ask/context reports model configuration and the Acharya radius. POST /api/ask/topic accepts text for optional topic classification on unclear requests. With the existing AI_API_KEY configured, the service uses the existing provider and an allowlist of read-only topics. It does not accept generated URLs, write arguments or confirmation decisions. Unrecognized responses or provider failure fall back to a local clarification. No model key is shipped to the browser. Model routing was not exercised against a live provider in the private demo.

All consequential Ask Tomato writes use POST /api/ask/review and POST /api/ask/confirm. Profile and address changes lock the customer records and recheck the old values before applying the reviewed update. The V15 review table is reused. No new schema migration is needed.
