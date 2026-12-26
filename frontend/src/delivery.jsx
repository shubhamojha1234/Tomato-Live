import React from "react";
import { CalendarClock, Clock3 } from "lucide-react";
import { Status } from "./base";

const date = new Intl.DateTimeFormat("en-IN", {
  timeZone: "Asia/Kolkata",
  weekday: "short",
  day: "numeric",
  month: "short",
});
const time = new Intl.DateTimeFormat("en-IN", {
  timeZone: "Asia/Kolkata",
  hour: "numeric",
  minute: "2-digit",
  hour12: true,
});
export function formatWindow(start, end) {
  const a = new Date(start),
    b = new Date(end);
  const secondDay =
    date.format(a) === date.format(b) ? "" : date.format(b) + ", ";
  return (
    date.format(a) +
    ", " +
    time.format(a) +
    " – " +
    secondDay +
    time.format(b) +
    " IST"
  );
}

export function DeliveryTime({ q, scheduled, schedule, slot, select }) {
  const rows = q.data || [];
  return (
    <div className="delivery-time">
      <h3>Delivery time</h3>
      <div className="time-choices">
        <button aria-pressed={!scheduled} onClick={() => schedule(false)}>
          <Clock3 size={16} />
          As soon as possible
        </button>
        <button aria-pressed={scheduled} onClick={() => schedule(true)}>
          <CalendarClock size={16} />
          Schedule delivery
        </button>
      </div>
      {scheduled && (
        <Status q={q}>
          {rows.length ? (
            <label className="field">
              Delivery window
              <select value={slot} onChange={(e) => select(e.target.value)}>
                <option value="">Choose a window</option>
                {rows.map((s) => (
                  <option key={s.id} value={s.id} disabled={s.remaining === 0}>
                    {formatWindow(s.starts_at, s.ends_at)} ·{" "}
                    {s.remaining ? s.remaining + " left" : "Full"}
                  </option>
                ))}
              </select>
            </label>
          ) : (
            <p className="small">
              This restaurant has no upcoming delivery windows. Choose immediate
              delivery or try later.
            </p>
          )}
          {slot && !rows.some((s) => s.id === slot && s.remaining > 0) ? (
            <p role="alert" className="failure">
              This window is no longer available. Choose another time.
            </p>
          ) : (
            rows.length > 0 && (
              <p className="small">
                {rows.some((s) => s.remaining > 0)
                  ? "Your delivery window is reserved when you place the order."
                  : "All windows are full. You can still order for immediate delivery."}
              </p>
            )
          )}
        </Status>
      )}
    </div>
  );
}

export function WindowLabel({ order: o, details = false }) {
  if (!o.delivery_start) return null;
  return (
    <div className={"window-label" + (details ? " window-details" : "")}>
      <CalendarClock size={17} />
      <div>
        {details && <strong>Scheduled delivery</strong>}
        <div>{formatWindow(o.delivery_start, o.delivery_end)}</div>
        {details && o.dispatch_waiting && (
          <p className="small">
            Rider matching starts at {date.format(new Date(o.dispatch_at))},{" "}
            {time.format(new Date(o.dispatch_at))} IST or when the kitchen marks
            the order ready, whichever is later.
          </p>
        )}
      </div>
    </div>
  );
}
