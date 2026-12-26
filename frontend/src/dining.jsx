import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";
import { formatTime } from "./pickup";
import { Utensils, Sparkles } from "lucide-react";
export function Dining({ kitchen = false }) {
  const [open, set] = useState(false),
    [date, day] = useState(""),
    [party, size] = useState(2),
    [query, filter] = useState("");
  const { run, busy, guard } = useApp();
  const q = useApi("/dining/slots", 10000, open),
    b = useApi("/dining/reservations", 8000, open);
  const list = q.data
    ?.filter(
      (s) =>
        !date ||
        new Date(Date.parse(s.starts_at) + 19800000)
          .toISOString()
          .slice(0, 10) === date,
    )
    .filter((s) => s.restaurant.toLowerCase().includes(query.toLowerCase()));
  return (
    <>
      <button
        className="pill"
        onClick={() => (kitchen ? set(true) : guard(() => set(true)))}
      >
        <Utensils size={16} />
        Dine-in
      </button>
      {open && (
        <Modal
          title={kitchen ? "Manage tables" : "Book a table"}
          close={() => set(false)}
        >
          <div className="stack">
            <p>One-hour seatings · Bengaluru time. No bill payments.</p>
            {kitchen ? (
              <form
                className="stack"
                onSubmit={(e) => {
                  e.preventDefault();
                  let f = e.target,
                    d = Object.fromEntries(new FormData(f));
                  run(async () => {
                    await api.post("/dining/slots", {
                      ...d,
                      starts_at: d.starts_at + ":00+05:30",
                    });
                    f.reset();
                  }, "Seating added");
                }}
              >
                <label className="field">
                  Seating (IST)
                  <input type="datetime-local" name="starts_at" required />
                </label>
                <label className="field">
                  Seats
                  <input
                    type="number"
                    name="seats"
                    defaultValue={8}
                    min="1"
                    max="500"
                    required
                  />
                </label>
                <input name="deal" placeholder="Optional dine-in deal" />
                <button className="primary" disabled={busy}>
                  Add seating
                </button>
              </form>
            ) : (
              <>
                <input
                  placeholder="Find a restaurant"
                  value={query}
                  onChange={(e) => filter(e.target.value)}
                />
                <div className="pair">
                  <label className="field">
                    Date
                    <input
                      type="date"
                      value={date}
                      onChange={(e) => day(e.target.value)}
                    />
                  </label>
                  <label className="field">
                    Party size
                    <input
                      type="number"
                      min={1}
                      max={500}
                      value={party}
                      onChange={(e) => size(e.target.value)}
                    />
                  </label>
                </div>
              </>
            )}
            <Status q={q}>
              {list?.length ? (
                list.map((s) => (
                  <div className="panel stack" key={s.id}>
                    <b>{s.restaurant}</b>
                    <p>{s.address}</p>
                    <strong>{formatTime(s.starts_at)}</strong>
                    {s.deal && <b className="red">{s.deal}</b>}
                    <p>{s.remaining} seats available</p>
                    {kitchen ? (
                      <form
                        className="tools"
                        onSubmit={(e) => {
                          e.preventDefault();
                          const count = +e.target.elements.seats.value;
                          run(
                            () => api.put("/dining/slots/" + s.id, { count }),
                            "Capacity updated",
                          );
                        }}
                      >
                        <input
                          aria-label="Seat capacity"
                          style={{ width: 80 }}
                          type="number"
                          min="1"
                          max="500"
                          name="seats"
                          defaultValue={s.seats}
                        />
                        <button className="pill">Save seats</button>
                      </form>
                    ) : (
                      <button
                        className="primary"
                        disabled={
                          busy ||
                          party < 1 ||
                          s.remaining < party ||
                          !Number.isInteger(+party)
                        }
                        onClick={() =>
                          run(
                            () =>
                              api.post("/dining/slots/" + s.id + "/book", {
                                count: +party,
                              }),
                            "Table confirmed",
                          )
                        }
                      >
                        Reserve for {party}
                      </button>
                    )}
                  </div>
                ))
              ) : (
                <p>No matching seatings yet.</p>
              )}
            </Status>
            <h3>Reservations</h3>
            {b.data?.map((r) => (
              <div key={r.id}>
                <b>
                  {kitchen ? r.guest : r.restaurant} · Party of {r.party}
                </b>
                <p>
                  {formatTime(r.starts_at)} ·{" "}
                  {r.cancelled ? "Cancelled" : r.deal || "Confirmed"}
                </p>
                {!r.cancelled && Date.parse(r.starts_at) > Date.now() && (
                  <button
                    className="textbtn"
                    disabled={busy}
                    onClick={() =>
                      run(
                        () =>
                          api.post("/dining/reservations/" + r.id + "/cancel"),
                        "Reservation cancelled",
                      )
                    }
                  >
                    Cancel reservation
                  </button>
                )}
              </div>
            ))}
          </div>
        </Modal>
      )}
    </>
  );
}
export function Meal() {
  const [open, set] = useState(false),
    [picks, show] = useState(null),
    { guard, busy, run, cart, veg, healthy } = useApp(),
    nav = useNavigate();
  return (
    <>
      <button className="pill" onClick={() => guard(() => set(true))}>
        <Sparkles size={16} />
        Meal assistant
      </button>
      {open && (
        <Modal
          title="What sounds good?"
          close={() => {
            set(false);
            show(null);
          }}
        >
          <div className="stack">
            <p>
              Describe a dish, quantity and budget. Local menu matching uses
              current availability. Check ingredients directly with the kitchen.
            </p>
            <form
              className="stack"
              onSubmit={(e) => {
                e.preventDefault();
                const text = e.target.elements.prompt.value;
                run(async () =>
                  show(
                    (await api.post("/meal/suggest", { text, veg, healthy }))
                      .data,
                  ),
                );
              }}
            >
              <textarea
                required
                name="prompt"
                aria-label="Describe your meal"
                placeholder="Two veg dosas under ₹350"
                onChange={() => show(null)}
              />
              <button className="primary" disabled={busy}>
                Find dishes
              </button>
            </form>
            {picks && (
              <p>
                {picks.length
                  ? "Each option includes tax and immediate delivery. Preparing a cart won’t place an order or take payment."
                  : "No matching dishes. Try another dish or a higher budget."}
              </p>
            )}
            {picks?.map((i) => (
              <div className="panel stack" key={i.id}>
                <strong>
                  {i.quantity} × {i.name}
                </strong>
                <p>
                  {i.restaurant} · {money(i.price)} each
                </p>
                <b>Total {money(i.total)}</b>
                <button
                  className="pill"
                  disabled={busy}
                  onClick={() => {
                    if (
                      cart.length &&
                      !confirm("Replace the current cart with this meal?")
                    )
                      return;
                    run(async () => {
                      await api.post("/meal/prepare", {
                        restaurant_id: i.restaurant_id,
                        items: [{ item_id: i.id, quantity: i.quantity }],
                        total: i.total,
                        replace: !!cart.length,
                      });
                      set(false);
                      nav("/cart");
                    });
                  }}
                >
                  Prepare cart
                </button>
              </div>
            ))}
          </div>
        </Modal>
      )}
    </>
  );
}
