// Peak load test for Tomato Live: concurrent orders, rider GPS pings, and live SSE streams.
// Usage: node scripts/load_test_peak.mjs --base http://localhost:3000/api --orders 60 --riders 20 --concurrency 10
import { randomUUID } from "node:crypto";

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, idx, arr) => {
    if (cur.startsWith("--")) acc.push([cur.slice(2), arr[idx + 1] ?? "true"]);
    return acc;
  }, []),
);

const BASE = (args.base || "http://localhost:3000/api").replace(/\/$/, "");
const ORDERS = Number(args.orders || 60);
const RIDERS = Number(args.riders || 20);
const CONCURRENCY = Number(args.concurrency || 10);

const latencies = [];
let errors = 0;
let sseEvents = 0;

async function req(method, path, token, body, headers = {}) {
  const t0 = performance.now();
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  latencies.push(performance.now() - t0);
  if (!res.ok) {
    errors++;
    const txt = await res.text().catch(() => "");
    throw new Error(`${method} ${path} -> ${res.status}: ${txt.slice(0, 160)}`);
  }
  return res.json();
}

function openSse(orderId, token, signal) {
  return (async () => {
    const res = await fetch(`${BASE}/orders/${orderId}/track`, {
      headers: { Authorization: `Bearer ${token}` },
      signal,
    });
    if (!res.ok || !res.body) return;
    const reader = res.body.getReader();
    const dec = new TextDecoder();
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      const chunk = dec.decode(value);
      const matches = chunk.match(/event:\s*tracking/g);
      if (matches) sseEvents += matches.length;
    }
  })().catch(() => {});
}

function percentile(sorted, p) {
  if (!sorted.length) return 0;
  return sorted[Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length))];
}

console.log(`Provisioning actors (${RIDERS} riders, ${ORDERS} orders, concurrency=${CONCURRENCY})...`);
const actors = await req("POST", "/eval/actors", null, {
  riders: RIDERS,
  restaurants: Math.max(2, Math.ceil(RIDERS / 5)),
  customers: Math.max(10, Math.ceil(ORDERS / 3)),
  rider_capacity: 2,
  near: { lat: 12.9716, lng: 77.5946 },
});

// Put all riders online with initial GPS pings
await Promise.all(
  actors.riders.map((r, i) =>
    req("POST", `/riders/${r.id}/location`, r.token, {
      lat: 12.9716 + (i % 5) * 0.001,
      lng: 77.5946 + (i % 5) * 0.001,
    }),
  ),
);

const sseAbort = new AbortController();
const tStart = performance.now();
let nextIdx = 0;

async function worker() {
  while (true) {
    const idx = nextIdx++;
    if (idx >= ORDERS) break;
    const customer = actors.customers[idx % actors.customers.length];
    const restaurant = actors.restaurants[idx % actors.restaurants.length];
    const rider = actors.riders[idx % actors.riders.length];

    const order = await req(
      "POST",
      "/orders",
      customer.token,
      { restaurant_id: restaurant.id },
      { "Idempotency-Key": randomUUID() },
    );
    openSse(order.id, customer.token, sseAbort.signal);
    await req("POST", `/payments/mock/${order.id}`, customer.token, {});
    await req("POST", `/orders/${order.id}/status`, restaurant.token, { status: "ACCEPTED" });
    await req("POST", `/orders/${order.id}/status`, restaurant.token, { status: "READY" });
    await req("POST", `/riders/${rider.id}/location`, rider.token, {
      lat: 12.972 + (idx % 10) * 0.0002,
      lng: 77.595 + (idx % 10) * 0.0002,
    });
  }
}

await Promise.all(Array.from({ length: CONCURRENCY }, () => worker()));
// Allow brief window for Redis Pub/Sub SSE events to flush
await new Promise((r) => setTimeout(r, 800));
sseAbort.abort();

const elapsedSec = (performance.now() - tStart) / 1000;
latencies.sort((a, b) => a - b);

const healthOrigin = BASE.replace(/\/api$/, "");
const hikari = await fetch(`${healthOrigin}/actuator/metrics/hikaricp.connections.active`)
  .then((r) => (r.ok ? r.json() : null))
  .catch(() => null);

console.log("\n=== Peak Load Test Results ===");
console.log(`Orders processed : ${ORDERS} in ${elapsedSec.toFixed(2)} s (${(ORDERS / elapsedSec).toFixed(2)} orders/sec)`);
console.log(`Total HTTP calls : ${latencies.length}, errors: ${errors}`);
console.log(`Latency p50/p95/p99: ${percentile(latencies, 50).toFixed(1)} ms / ${percentile(latencies, 95).toFixed(1)} ms / ${percentile(latencies, 99).toFixed(1)} ms`);
console.log(`SSE tracking events received: ${sseEvents}`);
if (hikari?.measurements?.[0]) {
  console.log(`HikariCP active connections: ${hikari.measurements[0].value}`);
}
if (errors > 0) process.exit(1);
