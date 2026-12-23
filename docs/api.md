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
| GET /config | Public | `{demo:boolean}` |
| GET /me | Current account | Profile, including capacity and load for riders |
| PUT /me | Current account. `{name,address?,location?:{lat,lng}}` | Updated profile |
| GET /restaurants | Public | Array of listed kitchens, price, rating, dishes and pickup locations |
| GET /restaurants/{id} | Public | Kitchen, menu and latest reviews |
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
| POST /orders | Customer. Required `Idempotency-Key` header, 1–150 characters. Body below | Order and lines. Same key and same parsed input return the original order with current state |
| GET /orders?page=0 | All roles, own records or all for admins, 100 per page | Order summaries, newest first |
| GET /orders/{id} | Owner, kitchen, assigned courier or admin | Detail including `id,status,total,payment_status,rider_id,items,history,rider_location,eta_minutes` |
| POST /orders/{id}/status | State-specific actor per README, `{"status":"READY"}` | Updated order |
| POST /riders/{id}/location | Matching rider. `{lat,lng,timestamp}`, ISO 8601, Unix seconds or ms. Time defaults to receipt. Also accepts latitude and longitude | Latest point and timestamp. Automatically online for 60 seconds |
| POST /riders/{id}/offline | Matching rider | `{"online":false}` |
| GET /riders/{id}/offers | Matching rider | `{"offers":[{"offer_id":"...","order_id":"...","expires_at":"..."}]}` plus distance, surge indicator and pickup and drop-off information |
| POST /riders/{id}/offers/{offerId}/accept | Matching rider, no body | Order summary with `rider_id`. State remains READY until pickup |
| POST /riders/{id}/offers/{offerId}/reject | Matching rider, no body | `{order_id,state:"REJECTED"}` and a new queue request |
| GET /orders/{id}/track | Owner customer or admin. Accept text/event-stream | Tracking SSE snapshots |
| POST /support/ask | Owner customer. `{"order_id":"...","question":"Why is it late?"}` | `{order_id,answer,status,payment_status,delay_reason,tools}` |
| GET /performance | Rider or kitchen | Completed count, earnings or sales and order count |
| GET /admin/stats | Admin | Current counts, times, payment and delay breakdowns and performance tables |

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
