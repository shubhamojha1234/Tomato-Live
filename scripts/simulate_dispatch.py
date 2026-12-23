"""Drive only public APIs against a dedicated evaluation instance. No database access."""
import argparse
import asyncio
from collections import Counter
import hashlib
import hmac
import json
import math
import os
import statistics
import time
import uuid
import aiohttp

parser = argparse.ArgumentParser()
parser.add_argument("--base", default="http://localhost:8090/api")
parser.add_argument("--orders", type=int, default=300)
parser.add_argument("--riders", type=int, default=100)
parser.add_argument("--spread", type=float, default=65)
parser.add_argument("--timeout", type=float, default=120)
parser.add_argument("--output")
args = parser.parse_args()
secret = os.environ["WEBHOOK_SECRET"].encode()
clock = time.monotonic


async def run(client):
    async def call(path, actor=None, data=None, headers=None, expect=200):
        h = dict(headers or {})
        if actor:
            h["Authorization"] = "Bearer " + actor["token"]
        if data is not None:
            h["Content-Type"] = "application/json"
            if not isinstance(data, bytes):
                data = json.dumps(data).encode()
        async with client.request("POST" if data is not None else "GET",
                                  args.base + "/" + path, data=data, headers=h) as res:
            if res.status != expect:
                raise RuntimeError(f"{path}: {res.status} {await res.text()}")
            return await res.json()

    near = {"lat": 13.42, "lng": 77.596}
    actors = await call("eval/actors", data={"riders": args.riders, "customers": 50,
                        "restaurants": 10, "rider_capacity": 2, "near": near})
    riders = actors["riders"]
    ready, accepted, delivered, by_order = {}, {}, set(), {}
    ignored, work, errors = set(), set(), []
    counters, loads = Counter(), Counter()
    waits, first_offers = [], {}
    stop = asyncio.Event()
    start = clock()

    def spawn(coro):
        task = asyncio.create_task(coro)
        work.add(task)

        def finish(t):
            work.discard(t)
            if not t.cancelled() and t.exception():
                errors.append(str(t.exception()))
                stop.set()
        task.add_done_callback(finish)

    async def move(i, rider):
        angle = (i * 2.4 + clock() / 32)
        radius = (i + 1) * .00013
        await call("riders/" + rider["id"] + "/location", rider,
                   {"lat": near["lat"] + math.sin(angle)*radius,
                    "lng": near["lng"] + math.cos(angle)*radius,
                    "timestamp": int(time.time()*1000)})
        counters["location_pings"] += 1

    async def place(i):
        customer = actors["customers"][i % 50]
        restaurant = actors["restaurants"][i % 10]
        order = await call("orders", customer, {"restaurant_id": restaurant["id"],
                           "dropoff": {"lat": 13.421+i % 6*.0005, "lng": 77.597}},
                           {"Idempotency-Key": str(uuid.uuid4())})
        oid = order["id"]
        by_order[oid] = customer
        body = json.dumps({"id": str(uuid.uuid4()), "type": "payment.succeeded",
                          "data": {"order_id": oid, "amount": order["total"]}}).encode()
        ts = str(int(time.time()))
        sig = hmac.new(secret, ts.encode()+b"."+body, hashlib.sha256).hexdigest()
        await call("payments/webhook", data=body, headers={"X-Signature": f"t={ts},v1={sig}"})
        await call(f"orders/{oid}/status", restaurant, {"status": "ACCEPTED"})
        ready[oid] = clock()
        await call(f"orders/{oid}/status", restaurant, {"status": "READY"})

    async def late(path, rider):
        await asyncio.sleep(31)
        await call(path+"/accept", rider, {}, expect=409)
        counters["late_claims_rejected"] += 1

    async def deliver(oid, rider):
        for status in ("PICKED_UP", "DELIVERED"):
            await asyncio.sleep(2.5)
            out = await call(f"orders/{oid}/status", rider, {"status": status})
            if out["status"] != status or out["rider_id"] != rider["id"]:
                counters["inconsistent_states"] += 1
        loads[rider["id"]] -= 1
        delivered.add(oid)

    async def courier(i, rider):
        rid = rider["id"]
        next_ping = clock()+5
        await asyncio.sleep(i/args.riders*.75)
        while not stop.is_set():
            if clock() >= next_ping:
                await move(i, rider)
                next_ping += 5
            items = await call(f"riders/{rid}/offers", rider)
            for offer in items["offers"]:
                oid, fid = offer["order_id"], offer["offer_id"]
                if fid in ignored or oid not in ready:
                    continue
                ignored.add(fid)
                path = f"riders/{rid}/offers/{fid}"
                first_offers.setdefault(oid, clock()-ready[oid])
                n = len(ignored)
                if n in (3, 16, 30):
                    counters["timeouts"] += 1
                    spawn(late(path, rider))
                    continue
                if n % 17 == 0:
                    await call(path+"/reject", rider, {})
                    counters["rejections"] += 1
                    continue
                claim = await call(path+"/accept", rider, {})
                if oid in accepted:
                    counters["double_assignments"] += 1
                accepted[oid] = rid
                if claim["rider_id"] != rid:
                    counters["inconsistent_states"] += 1
                waits.append(clock()-ready[oid])
                loads[rid] += 1
                if loads[rid] > rider["capacity"]:
                    counters["capacity_violations"] += 1
                counters["max_load"] = max(counters["max_load"], loads[rid])
                spawn(deliver(oid, rider))
            await asyncio.sleep(.88)

    await asyncio.gather(*(move(i,r) for i,r in enumerate(riders)))
    for i, rider in enumerate(riders):
        spawn(courier(i, rider))
    for i in range(args.orders):
        if stop.is_set():
            break
        spawn(place(i))
        await asyncio.sleep(max(0, start + args.spread*(i+1)/args.orders - clock()))
    while not stop.is_set() and clock()-start < args.timeout:
        if len(delivered) == args.orders and counters["timeouts"] == counters["late_claims_rejected"]:
            break
        await asyncio.sleep(.25)
    stop.set()
    duration = clock()-start
    for task in list(work):
        task.cancel()
    await asyncio.gather(*work, return_exceptions=True)

    async def audit(oid):
        final = await call("orders/"+oid, by_order[oid])
        if final["status"] != "DELIVERED" or final["rider_id"] != accepted[oid]:
            counters["inconsistent_states"] += 1
        if [e["status"] for e in final["history"]] != ["PLACED","ACCEPTED","READY","PICKED_UP","DELIVERED"]:
            counters["inconsistent_states"] += 1

    await asyncio.gather(*(audit(o) for o in delivered))
    await asyncio.gather(*(call("riders/"+r["id"]+"/offline", r, {}) for r in riders))

    def latency(values):
        v = sorted(values)
        return {"p50_ms": round(statistics.median(v)*1000),
                "p95_ms": round(v[math.ceil(.95*len(v))-1]*1000),
                "max_ms": round(max(v)*1000)} if v else None

    issues = {k: counters[k] for k in ("double_assignments","capacity_violations","inconsistent_states")}
    result = dict(riders=args.riders, orders=args.orders, elapsed_seconds=round(duration,2),
                  assigned=len(accepted), delivered=len(delivered), success_rate=len(accepted)/args.orders,
                  ready_to_offer=latency(first_offers.values()), ready_to_accept=latency(waits),
                  errors=errors, **{**counters, **issues})
    output = json.dumps(result, indent=2)
    print(output)
    if args.output:
        with open(args.output,"w") as report:
            report.write(output+"\n")
    if errors or any(issues.values()) or len(delivered)!=args.orders or counters["timeouts"] != counters["late_claims_rejected"]:
        raise SystemExit(1)


async def main():
    async with aiohttp.ClientSession(connector=aiohttp.TCPConnector(limit=32),
                                     timeout=aiohttp.ClientTimeout(total=30)) as client:
        await run(client)


if __name__ == "__main__":
    asyncio.run(main())
