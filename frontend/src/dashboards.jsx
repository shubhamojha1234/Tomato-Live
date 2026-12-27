import { Options } from "./options";
import { Promotions } from "./benefits";
import { ShopTools, RiderTools, RiderHelp, RiderInbox } from "./partners";
import { Dining } from "./dining";
import { Gift } from "./special";
import React, { useState, useEffect } from "react";
import { Edit3, Navigation, Plus, Trash2 } from "lucide-react";
import {
  api,
  useApi,
  useApp,
  message,
  Status,
  Modal,
  Food,
  Field,
  names,
  money,
  title,
} from "./base";
import { KitchenSlots, OrderTag, formatTime } from "./pickup";
import { WindowLabel } from "./delivery";
import { SupportInbox } from "./tickets";
import { Items } from "./shop";
function Metrics({ data }) {
  return (
    <div className="metrics">
      {Object.entries(data || {}).map(([k, v]) => (
        <div className="panel" key={k}>
          <p>{title(k)}</p>
          <h2>{v ?? "—"}</h2>
        </div>
      ))}
    </div>
  );
}
function Ticket({ o, rider = false }) {
  const { run, busy } = useApp(),
    [show, toggle] = useState(false);
  const q = useApi("/orders/" + o.id, false, show);
  const next = rider
    ? { READY: "PICKED_UP", PICKED_UP: "DELIVERED" }[o.status]
    : {
        PLACED: "ACCEPTED",
        ACCEPTED: "READY",
        READY: o.pickup_time ? "DELIVERED" : null,
      }[o.status];
  function step(status) {
    run(
      () => api.post("/orders/" + o.id + "/status", { status }),
      "Order updated",
    );
  }
  const pickup = o.status === "READY",
    coords = pickup ? [o.pickup_lat, o.pickup_lng] : [o.lat, o.lng];
  return (
    <article className="panel stack">
      <div className="between">
        <b>
          #{o.id.slice(0, 8)} · {money(o.total)}
        </b>
        <OrderTag o={o} />
      </div>
      <div>
        <h3>{o.restaurant}</h3>
        <p>{new Date(o.created_at).toLocaleString()}</p>
        <Gift order={o} />
        <WindowLabel order={o} details />
        {o.pickup_time ? (
          <p className="pickup-time">Pickup · {formatTime(o.pickup_time)}</p>
        ) : (
          <p>Deliver to {o.address}</p>
        )}
        {rider && <p>Pickup at {o.pickup_address}</p>}
      </div>
      <p>
        Payment {title(o.payment_status)} ·{" "}
        {o.refund_status !== "NONE" &&
          "Refund " + title(o.refund_status) + " · "}
        {o.pickup_time
          ? "Customer pickup"
          : o.dispatch_waiting
            ? "Dispatch scheduled"
            : o.rider_name || "No assigned rider"}
      </p>
      <button className="textbtn" onClick={() => toggle(!show)}>
        {show ? "Hide" : "View"} order details
      </button>
      {show && (
        <Status q={q}>
          <div>{q.data && <Items o={q.data} />}</div>
        </Status>
      )}
      {rider && next && <RiderHelp id={o.id} />}
      {rider && next && (
        <a
          className="pill"
          target="_blank"
          rel="noreferrer"
          href={
            "https://www.google.com/maps/dir/?api=1&destination=" +
            coords.join(",")
          }
        >
          <Navigation size={16} />
          Navigate to {pickup ? "restaurant" : "customer"}
        </a>
      )}
      <div className="flex flex-wrap items-center gap-3">
        {next && (
          <button
            className="primary"
            disabled={busy || o.payment_status !== "SUCCEEDED"}
            onClick={() => step(next)}
          >
            {
              {
                ACCEPTED: "Accept order",
                READY: o.pickup_time ? "Ready for pickup" : "Mark ready",
                PICKED_UP: "Mark picked up",
                DELIVERED: o.pickup_time ? "Mark collected" : "Mark delivered",
              }[next]
            }
          </button>
        )}
        {!rider &&
          !["CANCELLED", "DELIVERED", "PICKED_UP"].includes(o.status) && (
            <button
              className="textbtn"
              disabled={busy}
              onClick={() => {
                if (confirm("Cancel the order?")) step("CANCELLED");
              }}
            >
              Cancel
            </button>
          )}
      </div>
    </article>
  );
}
function Board({ rider = false }) {
  const [history, set] = useState(false),
    [page, setPage] = useState(0),
    q = useApi("/orders?page=" + page, 3000);
  const orders = q.data?.filter(
    (o) => ["DELIVERED", "CANCELLED"].includes(o.status) === history,
  );
  return (
    <>
      <div className="tabs">
        {["Active orders", "History"].map((v, i) => (
          <button
            className={history === !!i ? "on" : ""}
            onClick={() => {
              set(!!i);
              setPage(0);
            }}
            key={v}
          >
            {v}
          </button>
        ))}
      </div>
      <Status q={q}>
        <div className="board">
          {orders?.map((o) => (
            <Ticket rider={rider} key={o.id} o={o} />
          ))}
        </div>
        {!orders?.length && (
          <p className="my-6">
            No {history ? "past" : "active"} orders on this page.
          </p>
        )}
      </Status>
      <div className="flex gap-2 mt-4">
        {page > 0 && (
          <button className="pill" onClick={() => setPage(page - 1)}>
            Previous
          </button>
        )}
        {q.data?.length === 100 && (
          <button className="pill" onClick={() => setPage(page + 1)}>
            Next page
          </button>
        )}
      </div>
    </>
  );
}
function Edit({ item, kitchen, close }) {
  const { run, busy } = useApp();
  async function save(e) {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.target));
    const ok = await run(() => {
      if (kitchen)
        return api.put("/restaurant", {
          ...data,
          is_open: !!data.is_open,
          location: { lat: +data.lat, lng: +data.lng },
        });
      const body = { ...data, veg: !!data.veg, available: !!data.available };
      return item.id
        ? api.put("/restaurant/menu/" + item.id, body)
        : api.post("/restaurant/menu", body);
    }, "Changes saved");
    if (ok) close();
  }
  return (
    <Modal
      title={
        kitchen ? "Restaurant settings" : item.id ? "Edit dish" : "Add dish"
      }
      close={close}
    >
      <form className="stack" onSubmit={save}>
        {kitchen ? (
          <>
            <Field
              label="Cuisine"
              required
              name="cuisine"
              defaultValue={item.cuisine}
            />
            <Field
              label="Address"
              required
              name="address"
              defaultValue={item.address}
            />
            <div className="flex gap-2">
              {["lat", "lng"].map((k) => (
                <Field
                  key={k}
                  type="number"
                  label={k === "lat" ? "Latitude" : "Longitude"}
                  name={k}
                  required
                  step="any"
                  defaultValue={item[k]}
                />
              ))}
            </div>
            <Field
              type="number"
              required
              min={1}
              max={120}
              name="prep_minutes"
              label="Preparation time (min)"
              defaultValue={item.prep_minutes}
            />
            <label>
              <input
                type="checkbox"
                name="is_open"
                defaultChecked={item.is_open}
              />{" "}
              Open for orders
            </label>
          </>
        ) : (
          <>
            <Field
              required
              name="name"
              label="Dish name"
              defaultValue={item.name}
            />
            <Field
              required
              name="description"
              label="Description"
              defaultValue={item.description}
            />
            <Field
              required
              name="price"
              type="number"
              step=".01"
              min={1}
              label="Price in rupees"
              defaultValue={item.price}
            />
            <label className="field">
              Food photo
              <select name="image" defaultValue={item.image}>
                {Object.keys(names).map((k) => (
                  <option key={k} value={k}>
                    {names[k]}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <input type="checkbox" name="veg" defaultChecked={item.veg} />{" "}
              Vegetarian
            </label>
            <label>
              <input
                type="checkbox"
                name="available"
                defaultChecked={item.available ?? true}
              />{" "}
              Available
            </label>
          </>
        )}
        <button className="primary" disabled={busy}>
          Save changes
        </button>
      </form>
    </Modal>
  );
}
export function Kitchen() {
  const { user, run } = useApp(),
    q = useApi("/restaurants/" + user.id),
    perf = useApi("/performance", 4000),
    [tab, set] = useState(false),
    [edit, open] = useState();
  return (
    <div className="dashboard">
      <div className="between flex-wrap">
        <h1>{user.name}</h1>
        <div className="flex flex-wrap gap-2">
          <Dining kitchen />
          <ShopTools />
          <Promotions />
          <KitchenSlots delivery />
          <KitchenSlots />
          <button className="pill" onClick={() => set(!tab)}>
            {tab ? "Manage orders" : "Manage menu"}
          </button>
        </div>
      </div>
      <Status q={perf}>
        <Metrics
          data={{
            orders: perf.data?.orders,
            completed: perf.data?.completed,
            sales: money(perf.data?.sales || 0),
          }}
        />
      </Status>
      {!tab ? (
        <Board />
      ) : (
        <Status q={q}>
          <div className="between flex-wrap mb-5">
            <Options profile item={q.data} />
            <button
              className="pill"
              onClick={() => open({ item: q.data, kitchen: true })}
            >
              Restaurant settings
            </button>
            <button className="primary" onClick={() => open({ item: {} })}>
              <Plus size={16} />
              Add dish
            </button>
          </div>
          {q.data?.menu.map((x) => (
            <div className="lineitem" key={x.id}>
              <Food id={x.image} />
              <div className="flex-1">
                <b>{x.name}</b>
                <div>
                  <Options item={x} />
                </div>
                <p>
                  {money(x.price)} · {x.available ? "Available" : "Unavailable"}
                </p>
              </div>
              <button
                className="circle"
                aria-label={"Edit " + x.name}
                onClick={() => open({ item: x })}
              >
                <Edit3 size={17} />
              </button>
              <button
                className="circle red"
                aria-label={"Delete " + x.name}
                onClick={() => {
                  if (confirm("Remove " + x.name + "?"))
                    run(
                      () => api.delete("/restaurant/menu/" + x.id),
                      "Dish removed",
                    );
                }}
              >
                <Trash2 size={17} />
              </button>
            </div>
          ))}
        </Status>
      )}
      {edit && <Edit {...edit} close={() => open()} />}
    </div>
  );
}
function Offer({ offer: o, path }) {
  const { run, busy } = useApp(),
    [now, tick] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => tick(Date.now()), 500);
    return () => clearInterval(t);
  }, []);
  const sec = Math.max(0, Math.ceil((Date.parse(o.expires_at) - now) / 1000));
  return (
    <article className="panel stack">
      <div className="between">
        <h3>{o.restaurant}</h3>
        <b className="red">{sec}s left</b>
      </div>
      <p>
        {o.pickup_address} → {o.address}
      </p>
      <WindowLabel order={o} />
      <p>
        {Math.round(o.distance_m)} m to pickup {o.surge ? " · High demand" : ""}
      </p>
      <div className="flex gap-4">
        {["accept", "reject"].map((a) => (
          <button
            key={a}
            className={a === "accept" ? "primary" : "pill"}
            disabled={!sec || busy}
            onClick={() =>
              run(
                () => api.post(path + "/offers/" + o.offer_id + "/" + a),
                a === "accept" ? "Delivery assigned" : "Offer declined",
              )
            }
          >
            {title(a)}
          </button>
        ))}
      </div>
    </article>
  );
}
export function Rider() {
  const { user, notify, run } = useApp(),
    path = "/riders/" + user.id,
    profile = useApi("/me", 5000),
    perf = useApi("/performance", 5000);
  const [online, go] = useState(false),
    [point, setPoint] = useState({ lat: 12.9716, lng: 77.5946 }),
    [source, setSource] = useState("map");
  const offers = useApi(path + "/offers?details=true", 2000, online);
  useEffect(() => {
    if (!online) return;
    let active = true,
      watch;
    async function ping(pos) {
      if (!active) return;
      try {
        await api.post(path + "/location", { ...pos, timestamp: Date.now() });
      } catch (e) {
        if (active) {
          notify(message(e));
          go(false);
        }
      }
    }
    let here = point;
    if (source === "gps") {
      if (!navigator.geolocation) {
        notify("Location services unavailable");
        go(false);
        return;
      }
      here = null;
      watch = navigator.geolocation.watchPosition(
        (p) => {
          here = { lat: p.coords.latitude, lng: p.coords.longitude };
          setPoint(here);
          ping(here);
        },
        () => {
          notify("Location permission required");
          go(false);
        },
        { enableHighAccuracy: true, maximumAge: 5000 },
      );
    } else ping(point);
    const timer = setInterval(() => {
      if (here) ping(here);
    }, 5000);
    return () => {
      active = false;
      clearInterval(timer);
      if (watch !== undefined) navigator.geolocation.clearWatch(watch);
    };
  }, [online, source, source === "map" ? point : null]);
  return (
    <div className="dashboard">
      <div className="between">
        <h1>Hi, {user.name}</h1>
        <button
          className={"primary " + (online ? "dark" : "")}
          onClick={() => {
            if (online) run(() => api.post(path + "/offline"));
            go(!online);
          }}
        >
          {online ? "Go offline" : "Go online"}
        </button>
      </div>
      <RiderTools />
      <Metrics
        data={{
          availability: online ? "Online" : "Offline",
          load:
            (profile.data?.active || 0) +
            " / " +
            (profile.data?.capacity || "–"),
          completed: perf.data?.completed,
          earnings: money(perf.data?.earnings || 0),
        }}
      />
      <div className="panel stack mb-6">
        <h3>Current location</h3>
        <select
          aria-label="Location source"
          value={source}
          onChange={(e) => setSource(e.target.value)}
        >
          <option value="map">Manual location pin</option>
          <option value="gps">Use device GPS</option>
        </select>
        {source === "map" ? (
          <form
            key={source}
            className="flex flex-wrap gap-2 items-end"
            onSubmit={(e) => {
              e.preventDefault();
              const d = new FormData(e.target);
              setPoint({ lat: +d.get("lat"), lng: +d.get("lng") });
              notify("Location pin updated");
            }}
          >
            {["lat", "lng"].map((k, i) => (
              <Field
                key={k}
                name={k}
                required
                step="any"
                min={i ? -180 : -85}
                max={i ? 180 : 85}
                type="number"
                label={i ? "Longitude" : "Latitude"}
                defaultValue={point[k]}
              />
            ))}
            <button className="pill">Update pin</button>
          </form>
        ) : (
          <p>
            {point.lat}, {point.lng}
          </p>
        )}
        <p>
          {online
            ? "Sending location every 5 seconds."
            : "Go online to receive new offers."}
        </p>
      </div>
      <h2>Incoming offers</h2>
      {online ? (
        <Status q={offers}>
          <div className="board">
            {offers.data?.offers.map((o) => (
              <Offer key={o.offer_id} path={path} offer={o} />
            ))}
          </div>
          {!offers.data?.offers.length && (
            <p className="my-4">Waiting for nearby orders.</p>
          )}
        </Status>
      ) : (
        <p className="my-4">You’re offline.</p>
      )}
      <Board rider />
    </div>
  );
}
export function Admin() {
  const q = useApi("/admin/stats", 5000),
    { payments, restaurants, riders, delays, ...stats } = q.data || {};
  return (
    <div className="dashboard">
      <h1>Operations overview</h1>
      <p>Live dispatch and payment metrics</p>
      <Status q={q}>
        <Metrics data={stats} />
        <RiderInbox />
        <SupportInbox />
        <div className="board admin">
          {Object.entries({ payments, delays, restaurants, riders }).map(
            ([k, rows]) => (
              <div className="panel" key={k}>
                <h3>{title(k)}</h3>
                {rows?.length ? (
                  <table>
                    <thead>
                      <tr>
                        {Object.keys(rows[0])
                          .filter((x) => x !== "id")
                          .map((x) => (
                            <th key={x}>{title(x)}</th>
                          ))}
                      </tr>
                    </thead>
                    <tbody>
                      {rows.map((row, i) => (
                        <tr key={i}>
                          {Object.entries(row)
                            .filter(([key]) => key !== "id")
                            .map(([key, v]) => (
                              <td key={key}>
                                {["sales", "earnings", "amount"].includes(key)
                                  ? money(v)
                                  : v}
                              </td>
                            ))}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                ) : (
                  <p>No records yet.</p>
                )}
              </div>
            ),
          )}
        </div>
      </Status>
    </div>
  );
}
