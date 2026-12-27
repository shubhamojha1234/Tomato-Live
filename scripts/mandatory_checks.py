"""Supplement the internal simulator on an isolated loopback evaluation instance."""
import argparse
import asyncio
from collections import Counter
import hashlib
import hmac
import json
import math
import os
from pathlib import Path
from time import monotonic, time
from urllib.parse import urlparse
from uuid import uuid4

import aiohttp


async def check(client, base, secret):
    evidence = {}

    async def call(path, actor=None, data=None, headers=None, expect=200, raw=False):
        h = dict(headers or {})
        if actor:
            h["Authorization"] = "Bearer " + actor["token"]
        if data is not None:
            h["Content-Type"] = "application/json"
            if not isinstance(data, bytes):
                data = json.dumps(data).encode()
        async with client.request("GET" if data is None else "POST", base + "/" + path,
                                  data=data, headers=h, allow_redirects=False) as r:
            result = await r.json()
            assert r.status in (expect if isinstance(expect, tuple) else (expect,)), (path, r.status, result.get("error"))
            if r.status != 200:
                assert result["error"]["code"] == r.status and result["error"]["message"]
            return r.status if raw else result

    config = await call("config")
    assert config["payment_mode"] == "LOCAL_TEST"
    evidence["mode"] = config["payment_mode"]

    async def actors(n, lat):
        return await call("eval/actors", data=dict(riders=n, customers=2, restaurants=1,
                            near=dict(lat=lat, lng=77.5), rider_capacity=1))

    async def gps(r, lat, age=0, code=200):
        p = dict(lat=lat, lng=77.5, timestamp=int(time()*1000)-age)
        result = await call(f"riders/{r['id']}/location", r, p, expect=code)
        if code == 200:
            assert result["lat"] == lat and result["lng"] == p["lng"]
            assert result["timestamp"] == p["timestamp"]
        return result

    async def offline(r):
        assert (await call(f"riders/{r['id']}/offline", r, {}))["online"] is False

    # 100 sequential streams, up to 32 concurrent requests, no inter-ping sleep.
    crowd = (await actors(100, 17))["riders"]
    samples = []
    limit = asyncio.Semaphore(32)

    async def burst(i, r):
        for j in range(20):
            async with limit:
                start = monotonic()
                await gps(r, 17 + i*.0001 + j*.000001)
                samples.append((monotonic()-start)*1000)
    start = monotonic()
    await asyncio.gather(*(burst(i, r) for i, r in enumerate(crowd)))
    duration = monotonic()-start
    samples.sort()
    assert len(samples) == 2000
    evidence["gps_burst"] = dict(riders=100, concurrency=32, requests=len(samples), errors=0,
        seconds=round(duration, 3), per_second=round(len(samples)/duration, 2),
        latency_ms={key:round(samples[math.ceil(len(samples)*p)-1], 2)
                    for key,p in [("p50",.5),("p95",.95),("p99",.99),("max",1)]})
    print("GPS",evidence["gps_burst"],flush=True)
    await asyncio.gather(*(offline(r) for r in crowd))

    people = await actors(5, 13)
    owner, other = people["customers"]
    kitchen = people["restaurants"][0]
    stale, away, near, next_rider, far = people["riders"]
    # First two riders would be closest if still online. Age the first real
    # sample until the normal 60 s cutoff, without changing a database clock.
    await gps(stale, 13.0001, 56000)
    since = monotonic()
    await gps(away, 13.0002)
    await offline(away)
    await gps(near, 13.001)
    await gps(next_rider, 13.003)
    await gps(far, 13.01)
    await gps(stale, 13, 61000, 400)
    await gps(near, 13, 30000, 409)
    await gps(near, 13, -15000, 400)
    await call("orders", expect=401)
    await call("admin/stats", owner, expect=403)
    if config["demo"]:
        admin = await call("auth/demo?role=ADMIN", data={})
        await call("admin/stats", admin)
    await call("riders/"+near["id"]+"/location", other, dict(lat=13,lng=77), expect=403)
    await call("riders/"+near["id"]+"/location", near, dict(lat=95,lng=77), expect=400)
    key = {"Idempotency-Key": str(uuid4())}
    cart = dict(restaurant_id=kitchen["id"], dropoff=dict(lat=13.01,lng=77.5))
    await call("orders", owner, cart, expect=400)
    await call("orders", kitchen, cart, key, 403)
    receipts = await asyncio.gather(*(call("orders",owner,cart,key) for _ in range(12)))
    assert len({o["id"] for o in receipts}) == 1
    await call("orders",owner,dict(cart,address="changed"),key,409)
    order = receipts[0]
    oid = order["id"]
    path = "orders/"+oid
    await call(path,other,expect=403)
    await call(path+"/track",other,expect=403)
    question = dict(order_id=oid,question="Why is my order late?")
    await call("support/ask",other,question,expect=403)
    evidence["auth"] = dict(anonymous=401,wrong_role=403,other_customer_order_track_support=403,
                             invalid_coordinates=400,missing_key=400,admin_stats=200 if config["demo"] else None)
    evidence["checkout"] = dict(requests=12,distinct_ids=1,changed_payload=409,order_id=oid)
    print("Auth and checkout passed",oid,flush=True)

    async def transition(status, actor=kitchen, code=200, target=path):
        return await call(target+"/status",actor,dict(status=status),expect=code)

    async def ask(state, payment, query):
        result = await call("support/ask", owner, dict(question,question=query))
        current = await call(path,owner)
        for field, expected in (("status",state), ("payment_status",payment)):
            assert current[field] == result[field] == expected
        assert len(result["tools"]) == 5
        evidence.setdefault("support",[]).append({k:result[k] for k in
                ("status","payment_status","delay_reason","answer","tools")})
        return result["answer"]

    assert "unavailable" in await ask("PLACED","PENDING","Why is my order late?")
    await transition("ACCEPTED",code=409)
    await transition("READY",code=409)
    await transition("READY",owner,403)

    def signed(o, seconds=0):
        t = str(int(time())+seconds)
        body = json.dumps(dict(id=str(uuid4()),type="payment.succeeded",
                              data=dict(order_id=o["id"],amount=o["total"]))).encode()
        sig = hmac.new(secret,t.encode()+b"."+body,hashlib.sha256).hexdigest()
        return body, {"X-Signature":f"t={t},v1={sig}"}

    async def webhook(body,h,expected=200):
        return await call("payments/webhook",None,body,h,expected,True)
    body,h = signed(order)
    await webhook(body+b" ",h,401)
    await webhook(*signed(order,-310),401)
    await webhook(*signed(dict(order,total=order["total"]+1)),400)
    assert (await call(path,owner))["payment_status"] == "PENDING"
    codes = Counter(await asyncio.gather(*(webhook(body,h,(200,409)) for _ in range(12))))
    assert codes == {200:1,409:11}, codes
    snapshot = await call(path,owner)
    assert snapshot["payment_status"] == "SUCCEEDED" and snapshot["status"] == "PLACED"
    await webhook(body,h,409)
    assert await call(path,owner) == snapshot
    evidence["signed_test_event"] = dict(tampered=401,stale=401,wrong_amount=400,
            concurrent_http_counts=dict(codes),replay=409,snapshot_unchanged=True)
    await transition("ACCEPTED")
    await transition("ACCEPTED",code=409)
    await asyncio.sleep(max(0,5.3-(monotonic()-since)))
    await transition("READY")
    await transition("READY",code=409)
    await transition("CANCELLED",owner,409)

    async def offer(expected, target):
        rid = expected["id"]
        for _ in range(80):
            for f in (await call(f"riders/{rid}/offers?details=true",expected))["offers"]:
                if f["order_id"]==target:
                    return f
            await asyncio.sleep(.15)
        raise AssertionError("Expected closest eligible rider did not get the offer")

    first = await offer(near,oid)
    assert abs(first["distance_m"]-111.2)<2
    # The closest eligible rider is at capacity with the first open offer.
    second = await call("orders",owner,cart,{"Idempotency-Key":str(uuid4())})
    await webhook(*signed(second))
    p2 = "orders/"+second["id"]
    await transition("ACCEPTED",target=p2)
    await transition("READY",target=p2)
    f2 = await offer(next_rider,second["id"])
    assert abs(f2["distance_m"]-333.6)<2
    await transition("CANCELLED",target=p2)
    await transition("READY",code=409,target=p2)
    evidence["nearest"] = dict(stale_11m_excluded=True,offline_22m_excluded=True,
            closest_eligible_m=first["distance_m"],next_when_full_m=f2["distance_m"],
            other_eligible_m=1112,stale_ping=400,future_ping=400,out_of_order=409)
    print("Nearest eligible",evidence["nearest"],flush=True)
    decision = f"riders/{near['id']}/offers/{first['offer_id']}/accept"
    results = Counter(await asyncio.gather(*(call(decision,near,{},expect=(200,409),raw=True) for _ in range(12))))
    assert results == {200:1,409:11}
    evidence["simultaneous_accept_http_counts"] = dict(results)
    await transition("DELIVERED",near,409)
    assert "ready" in await ask("READY","SUCCEEDED","Where is my order?")
    sse = []
    async with client.get(base+"/"+path+"/track",headers={"Authorization":"Bearer "+owner["token"],
                                                           "Accept":"text/event-stream"}) as stream:
        assert stream.status==200 and stream.content_type=="text/event-stream"
        async def event(status,lat):
            async with asyncio.timeout(10):
                async for line in stream.content:
                    if not line.startswith(b"data:"):
                        continue
                    e = json.loads(line[5:])
                    assert e["status"]==status
                    pos=e["rider_location"]
                    assert (pos and pos["lat"]) == lat
                    sse.append(dict(status=status,latitude=lat,eta_minutes=e["eta_minutes"]))
                    return e["eta_minutes"]
                raise AssertionError("SSE ended early")
        a=await event("READY",13.001)
        await transition("PICKED_UP",near)
        b=await event("PICKED_UP",13.001)
        await gps(near,13.009)
        c=await event("PICKED_UP",13.009)
        assert "picked up" in await ask("PICKED_UP","SUCCEEDED","Where is my order?")
        await transition("DELIVERED",near)
        d=await event("DELIVERED",None)
        assert a>=b>c>d==0
    await transition("CANCELLED",owner,409)
    final=await call(path,owner)
    assert [e["status"] for e in final["history"]]==["PLACED","ACCEPTED","READY","PICKED_UP","DELIVERED"]
    assert "delivered" in await ask("DELIVERED","SUCCEEDED","Where is my order?")
    assert (await call("orders",owner,cart,key))["id"]==oid
    evidence["checkout"]["retry_after_delivery_same_id"]=True
    evidence["illegal_409"]=["unpaid acceptance","skipped acceptance","repeated acceptance","repeated READY",
            "customer cancellation at READY","cancelled to READY","delivery before pickup","cancel after delivery"]
    evidence["sse"]=sse
    for rider in (near,next_rider,far):
        await offline(rider)
    print("PASS state, payment, grounded support, SSE",sse)
    return evidence


async def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base",required=True)
    parser.add_argument("--output",required=True,type=Path)
    parser.add_argument("--isolated",action="store_true",required=True,help="Confirm disposable test instance")
    args=parser.parse_args()
    if not __debug__ or urlparse(args.base).hostname not in {"localhost","127.0.0.1"}:
        parser.error("Use loopback with assertions enabled.")
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=40)) as client:
        data=await check(client,args.base.rstrip("/"),os.environ["WEBHOOK_SECRET"].encode())
    args.output.write_text(json.dumps(data,indent=2,ensure_ascii=False)+"\n")


if __name__ == "__main__":
    asyncio.run(main())
