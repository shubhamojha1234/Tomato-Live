import React, { useState } from "react";
import { Bike, Store, Clock3, Plus } from "lucide-react";
import { api, message, useApp, useApi, Status, Modal, title } from "./base";
import { formatWindow } from "./delivery";

export const formatTime = (value) =>
  new Date(value).toLocaleString("en-IN", {
    timeZone: "Asia/Kolkata",
    weekday: "short",
    day: "numeric",
    month: "short",
    hour: "numeric",
    minute: "2-digit",
    hour12: true,
  }) + " IST";
export const orderStage = (o, status) =>
  o.fulfillment === "PICKUP"
    ? { READY: "Ready for pickup", DELIVERED: "Collected" }[status] ||
      title(status)
    : title(status);
export function OrderTag({ o }) {
  return <span className={"tag " + o.status}>{orderStage(o, o.status)}</span>;
}

export function PickupChoice({
  address,
  pickup,
  change,
  slot,
  choose,
  q,
  children,
}) {
  const rows = q.data || [];
  return (
    <section className="panel stack">
      <h3>How would you like your order?</h3>
      <div className="delivery-mode">
        <button aria-pressed={!pickup} onClick={() => change(false)}>
          <Bike size={18} />
          Delivery
        </button>
        <button aria-pressed={pickup} onClick={() => change(true)}>
          <Store size={18} />
          Pickup
        </button>
      </div>
      {!pickup ? (
        children
      ) : (
        <Status q={q}>
          {rows.some((s) => s.remaining > 0) ? (
            <>
              <label className="field">
                Pickup time
                <select value={slot} onChange={(e) => choose(e.target.value)}>
                  <option value="">Select a time</option>
                  {rows.map((s) => (
                    <option key={s.id} value={s.id} disabled={s.remaining < 1}>
                      {formatTime(s.starts_at)} ·{" "}
                      {s.remaining ? s.remaining + " left" : "Full"}
                    </option>
                  ))}
                </select>
              </label>
              {address && <p>{address}</p>}
              <p className="small">
                Collect at the restaurant. Your time is reserved when you place
                the order.
              </p>
            </>
          ) : (
            <p>No pickup times are available. You can still choose delivery.</p>
          )}
          {slot && !rows.some((s) => s.id === slot && s.remaining > 0) && (
            <p role="alert" className="failure">
              This time is no longer available.
            </p>
          )}
        </Status>
      )}
    </section>
  );
}

export function PickupDetails({ o }) {
  return (
    <section className="panel stack">
      <div className="flex gap-2 items-center">
        <Store size={21} className="red" />
        <h2>Scheduled pickup</h2>
      </div>
      <b>{formatTime(o.pickup_time)}</b>
      <p>
        {o.restaurant} · {o.address}
      </p>
      {o.status === "READY" ? (
        <div className="collection-ready" role="status">
          Your food is ready for pickup. Show order #{o.id.slice(0, 8)} at the
          counter.
        </div>
      ) : (
        <p>
          {o.status === "ACCEPTED"
            ? "The kitchen is preparing your food."
            : "Waiting for restaurant confirmation."}
        </p>
      )}
    </section>
  );
}

function Capacity({ slot, delivery }) {
  const path = delivery
    ? "/restaurant/delivery-slots"
    : "/restaurant/pickup-slots";
  const { run, busy } = useApp();
  const [error, setError] = useState("");
  async function save(e) {
    e.preventDefault();
    const form = e.currentTarget,
      data = new FormData(form),
      capacity = Number(data.get("capacity"));
    setError("");
    const ok = await run(
      async () => {
        try {
          if (slot) await api.put(path + "/" + slot.id, { capacity });
          else {
            const starts_at = data.get("time") + ":00+05:30";
            const body = { starts_at, capacity };
            if (delivery)
              body.ends_at = new Date(
                Date.parse(starts_at) + Number(data.get("duration")) * 60000,
              ).toISOString();
            await api.post(path, body);
          }
        } catch (e) {
          setError(message(e));
          throw e;
        }
      },
      slot
        ? "Capacity saved"
        : delivery
          ? "Delivery window added"
          : "Pickup time added",
    );
    if (ok && !slot) form.reset();
  }
  return (
    <form onSubmit={save} className="stack">
      <div className="slot-fields">
        {slot ? (
          <div className="flex-1">
            <b>
              {delivery
                ? formatWindow(slot.starts_at, slot.ends_at)
                : formatTime(slot.starts_at)}
            </b>
            <p className="small">
              {slot.capacity - slot.remaining} booked · {slot.remaining} left
            </p>
          </div>
        ) : (
          <label className="field">
            {delivery ? "Delivery start (IST)" : "Pickup date and time (IST)"}
            <input type="datetime-local" name="time" required />
          </label>
        )}
        {delivery && !slot && (
          <label className="field duration-field">
            Duration
            <select name="duration" defaultValue="30">
              {[15, 30, 45, 60, 90, 120].map((n) => (
                <option key={n} value={n}>
                  {n} min
                </option>
              ))}
            </select>
          </label>
        )}
        <label className="field">
          Capacity
          <input
            type="number"
            name="capacity"
            min={slot ? Math.max(1, slot.capacity - slot.remaining) : 1}
            max="500"
            defaultValue={slot?.capacity ?? 4}
            required
          />
        </label>
        <button className={slot ? "pill" : "primary"} disabled={busy}>
          {slot ? (
            "Save"
          ) : (
            <>
              <Plus size={16} />
              {delivery ? "Add window" : "Add slot"}
            </>
          )}
        </button>
      </div>
      {error && (
        <div role="alert" className="failure">
          {error}
        </div>
      )}
    </form>
  );
}
function ManageSlots({ close, delivery }) {
  const { user } = useApp();
  const q = useApi(
    "/restaurants/" +
      user.id +
      (delivery ? "/delivery-slots" : "/pickup-slots"),
    5000,
  );
  return (
    <Modal title={delivery ? "Delivery windows" : "Pickup slots"} close={close}>
      <div className="stack">
        <p>
          {delivery
            ? "Set an arrival window in Bengaluru and the maximum orders it can take. Delivery windows cannot overlap."
            : "Set a collection time in Bengaluru and the maximum number of orders it can take."}
        </p>
        <Capacity delivery={delivery} />
        <hr />
        <h3>{delivery ? "Upcoming windows" : "Upcoming slots"}</h3>
        <Status q={q}>
          {q.data?.length ? (
            q.data.map((s) => (
              <Capacity
                key={s.id + "-" + s.capacity}
                slot={s}
                delivery={delivery}
              />
            ))
          ) : (
            <p>
              {delivery
                ? "No upcoming delivery windows."
                : "No upcoming pickup times."}
            </p>
          )}
        </Status>
      </div>
    </Modal>
  );
}
export function KitchenSlots({ delivery = false }) {
  const [open, set] = useState(false);
  return (
    <>
      <button className="pill" onClick={() => set(true)}>
        <Clock3 size={16} />
        {delivery ? "Delivery windows" : "Pickup slots"}
      </button>
      {open && <ManageSlots close={() => set(false)} delivery={delivery} />}
    </>
  );
}
