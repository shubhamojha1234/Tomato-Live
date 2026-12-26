import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";

export function GiftFields({ value, set }) {
  return (
    <div className="stack">
      <label>
        <input
          type="checkbox"
          checked={!!value}
          onChange={(e) =>
            set(e.target.checked ? { recipient: "", note: "" } : null)
          }
        />{" "}
        Send as a gift
      </label>
      {value && (
        <>
          <small>
            Set the recipient’s delivery address above. The restaurant and
            assigned rider can see the name and note.
          </small>
          <input
            placeholder="Recipient name"
            maxLength={80}
            required
            value={value.recipient}
            onChange={(e) => set({ ...value, recipient: e.target.value })}
          />
          <textarea
            maxLength={240}
            placeholder="Optional gift note"
            value={value.note}
            onChange={(e) => set({ ...value, note: e.target.value })}
          />
        </>
      )}
    </div>
  );
}
export function Gift({ order: o }) {
  return o.gift_recipient ? (
    <p className="answer">
      Gift for <b>{o.gift_recipient}</b>
      {o.gift_note && " · " + o.gift_note}
    </p>
  ) : null;
}
const root = "/prototypes/";
function Rescue() {
  const { run, busy } = useApp(),
    q = useApi(root + "rescue", 12000);
  return (
    <div className="stack">
      <h3>Food Rescue</h3>
      <p>
        Demo only. Recently ready deliveries cancelled at the kitchen can appear
        here for 20 minutes. No actual food, safety clearance, payment or
        delivery.
      </p>
      <Status q={q}>
        {q.data?.length ? (
          q.data.map((r) => (
            <div key={r.id} className="panel stack">
              <b>{r.restaurant}</b>
              <p>
                {r.dishes} · Test price {money(r.test_price)}
              </p>
              <button
                disabled={busy}
                className="pill"
                onClick={() =>
                  run(
                    () => api.post(root + "rescue/" + r.id),
                    "Demo claim recorded",
                  )
                }
              >
                Simulate claim
              </button>
            </div>
          ))
        ) : (
          <small>No eligible cancellations right now.</small>
        )}
      </Status>
    </div>
  );
}
function Train() {
  const { run, busy, veg, healthy } = useApp(),
    q = useApi(root + "train"),
    menu = useApi("/discover?veg=" + veg + "&healthy=" + healthy);
  return (
    <div className="stack">
      <h3>Train seat</h3>
      <p>
        Demo Express · Bengaluru Central · Fictional stop. No railway
        connection, payment or delivery.
      </p>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault();
          const body = Object.fromEntries(new FormData(e.target));
          run(() => api.post(root + "train", body), "Demo request saved");
        }}
      >
        <label className="field">
          Sample menu
          <select required name="item_id">
            {menu.data?.map((i) => (
              <option key={i.id} value={i.id}>
                {i.name} · {i.restaurant}
              </option>
            ))}
          </select>
        </label>
        <div className="pair">
          <label className="field">
            Coach
            <select name="coach">
              <option>A1</option>
              <option>B1</option>
            </select>
          </label>
          <label className="field">
            Seat
            <input type="number" min="1" max="72" name="seat" required />
          </label>
        </div>
        <button className="primary" disabled={busy || !menu.data?.length}>
          Save demo request
        </button>
      </form>
      {q.data?.map((t) => (
        <p key={t.id}>
          Demo · {t.coach} / {t.seat} · {t.name}
        </p>
      ))}
    </div>
  );
}
function Expenses() {
  const { run, busy } = useApp(),
    q = useApi(root + "expenses"),
    d = q.data,
    a = d?.account[0];
  return (
    <div className="stack">
      <h3>Corporate meals</h3>
      <p>
        Demo company · ₹2,000 test allowance per account. No employer,
        reimbursement or real funds.
      </p>
      <Status q={q}>
        {d &&
          (a ? (
            <>
              <b>{a.department} · Expense report</b>
              <p>
                {money(d.expenses.reduce((n, e) => n + e.total, 0))} of{" "}
                {money(a.allowance)} used
              </p>
              {d.expenses.map((e) => (
                <div key={e.id}>
                  <b>
                    #{e.id.slice(0, 8)} · {e.restaurant} · {money(e.total)}
                  </b>
                  <p>
                    {e.purpose} · {new Date(e.created_at).toLocaleDateString()}
                  </p>
                </div>
              ))}
              {d.eligible.length ? (
                <form
                  className="stack"
                  onSubmit={(e) => {
                    e.preventDefault();
                    const form = e.target,
                      { id, purpose } = Object.fromEntries(new FormData(form));
                    run(async () => {
                      await api.post(root + "expenses/" + id, { purpose });
                      form.reset();
                    }, "Added to test expenses");
                  }}
                >
                  <label className="field">
                    Completed meal
                    <select name="id">
                      {d.eligible.map((o) => (
                        <option key={o.id} value={o.id}>
                          #{o.id.slice(0, 8)} · {o.restaurant} ·{" "}
                          {money(o.total)}
                        </option>
                      ))}
                    </select>
                  </label>
                  <input
                    required
                    name="purpose"
                    maxLength="120"
                    placeholder="Business purpose"
                  />
                  <button className="primary" disabled={busy}>
                    Record demo expense
                  </button>
                </form>
              ) : (
                <p>No eligible completed orders.</p>
              )}
            </>
          ) : (
            <form
              className="stack"
              onSubmit={(e) => {
                e.preventDefault();
                const department = e.target.elements.department.value;
                run(() => api.post(root + "account", { department }));
              }}
            >
              <select aria-label="Department" name="department">
                <option>Engineering</option>
                <option>Sales</option>
                <option>Operations</option>
              </select>
              <button className="primary" disabled={busy}>
                Create demo account
              </button>
            </form>
          ))}
      </Status>
    </div>
  );
}
export function Specials() {
  const { user } = useApp(),
    q = useApi(root + "flags", false, user?.role === "CUSTOMER"),
    [tab, set] = useState("");
  const labels = {
      rescue: "Rescue",
      train: "Train seat",
      corporate: "Expenses",
    },
    tabs = Object.keys(labels).filter((k) => q.data?.[k]);
  if (!tabs.length) return null;
  return (
    <>
      <button className="pill" onClick={() => set(tabs[0])}>
        Special orders · Demo
      </button>
      {tab && (
        <Modal title="Special orders · Demo" close={() => set("")}>
          <div className="stack">
            <div className="tools">
              {tabs.map((k) => (
                <button
                  key={k}
                  className={k === tab ? "primary" : "pill"}
                  onClick={() => set(k)}
                >
                  {labels[k]}
                </button>
              ))}
            </div>
            {tab === "rescue" ? (
              <Rescue />
            ) : tab === "train" ? (
              <Train />
            ) : (
              <Expenses />
            )}
          </div>
        </Modal>
      )}
    </>
  );
}
