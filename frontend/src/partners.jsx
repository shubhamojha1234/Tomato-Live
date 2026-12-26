import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";

function Form({ path, method = "post", children, label, encode = (f) => f }) {
  const { run, busy } = useApp();
  return (
    <form
      className="stack"
      onSubmit={(e) => {
        e.preventDefault();
        const form = e.target;
        const data = encode(Object.fromEntries(new FormData(form)));
        run(async () => {
          await api[method](path, data);
          if (method === "post") form.reset();
        }, "Saved");
      }}
    >
      {children}
      <button className="primary" disabled={busy}>
        {label}
      </button>
    </form>
  );
}
function Ad({ ad }) {
  React.useEffect(() => {
    api.post("/demo-ads/" + ad.id).catch(() => {});
  }, [ad.id]);
  return (
    <Link
      className="panel stack"
      to={"/restaurants/" + ad.restaurant_id}
      onClick={() =>
        api.post("/demo-ads/" + ad.id + "?clicked=true").catch(() => {})
      }
    >
      <small>Sponsored · Demo only · {ad.name}</small>
      <strong>{ad.headline}</strong>
    </Link>
  );
}
export function Ads() {
  const { user } = useApp(),
    q = useApi("/demo-ads", 60000, user?.role === "CUSTOMER");
  return q.data?.length ? (
    <div className="tools menu-tools">
      {q.data.map((ad) => (
        <Ad key={ad.id} ad={ad} />
      ))}
    </div>
  ) : null;
}
export function ShopTools() {
  const [open, set] = useState(false),
    { run } = useApp(),
    q = useApi("/restaurant/report", false, open);
  const { shop: s, summary: v, dishes, ads } = q.data || {};
  return (
    <>
      <button className="pill" onClick={() => set(true)}>
        Business tools
      </button>
      {open && (
        <Modal title="Business tools" close={() => set(false)}>
          <Status q={q}>
            {s && (
              <div className="stack">
                <h3>
                  {s.onboarded ? "Kitchen profile" : "Set up your restaurant"}
                </h3>
                <Form
                  path="/restaurant/setup"
                  method="put"
                  label="Save kitchen"
                  encode={(f) => ({ ...f, paused: !!f.paused })}
                >
                  {["cuisine", "address", "contact"].map((k) => (
                    <label className="field" key={k}>
                      {title(k)}
                      <input required name={k} defaultValue={s[k]} />
                    </label>
                  ))}
                  <div className="pair">
                    {["opens", "closes"].map((k, i) => (
                      <label className="field" key={k}>
                        {title(k)} (IST)
                        <input
                          type="time"
                          required
                          name={k}
                          defaultValue={
                            s[k]?.slice(0, 5) || (i ? "22:00" : "08:00")
                          }
                        />
                      </label>
                    ))}
                  </div>
                  <label>
                    <input
                      name="paused"
                      type="checkbox"
                      defaultChecked={!s.is_open}
                    />{" "}
                    Pause new orders
                  </label>
                  <small>
                    Daily hours in Bengaluru. Update the location pin in
                    Restaurant settings.
                  </small>
                </Form>
                <hr />
                <h3>Sales · All time</h3>
                <p>
                  {v.completed} delivered · {v.cancellations} cancelled ·{" "}
                  {money(v.sales)} in sales
                </p>
                <div className="answer">
                  <b>{money(v.test_payout)} test payout</b>
                  <p>Net dish subtotal from completed orders. No transfer.</p>
                </div>
                <h3>Dish performance</h3>
                {dishes.length ? (
                  dishes.map((d) => (
                    <p key={d.name}>
                      {d.sold} × {d.name} · {money(d.gross)} before discounts
                    </p>
                  ))
                ) : (
                  <p>No dishes sold yet.</p>
                )}
                <hr />
                <h3>Sponsored listings · Demo</h3>
                <p>
                  Visible to signed-in customers in this preview only. Counts
                  unique customer accounts. No ad spend.
                </p>
                <Form path="/restaurant/ads" label="Create demo ad">
                  <input
                    name="headline"
                    aria-label="Ad headline"
                    placeholder="Headline"
                    required
                    maxLength={90}
                  />
                </Form>
                {ads.map((a) => (
                  <div key={a.id}>
                    <b>{a.headline}</b>
                    <p>
                      {a.views} views · {a.clicks} clicks
                    </p>
                    <button
                      className="textbtn"
                      onClick={() =>
                        run(() => api.post("/restaurant/ads/" + a.id))
                      }
                    >
                      {a.active ? "Pause ad" : "Resume ad"}
                    </button>
                  </div>
                ))}
              </div>
            )}
          </Status>
        </Modal>
      )}
    </>
  );
}
export function RiderTools() {
  const [open, set] = useState(false),
    q = useApi("/rider/report", 6000, open),
    d = q.data;
  return (
    <>
      <button className="pill menu-tools" onClick={() => set(true)}>
        Rider tools & safety
      </button>
      {open && (
        <Modal title="Rider tools" close={() => set(false)}>
          <Status q={q}>
            {d && (
              <div className="stack">
                <h3>Delivery profile</h3>
                <Form
                  path="/rider/setup"
                  method="put"
                  label="Save rider profile"
                >
                  <label className="field">
                    Vehicle
                    <select
                      name="vehicle"
                      defaultValue={d.profile.vehicle || "Bicycle"}
                    >
                      <option>Bicycle</option>
                      <option>Scooter</option>
                      <option>Motorbike</option>
                    </select>
                  </label>
                  <label className="field">
                    Preferred area
                    <input name="zone" required defaultValue={d.profile.zone} />
                  </label>
                  <small>
                    Demo profile only. Go online from the dashboard to receive
                    nearby offers.
                  </small>
                </Form>
                <h3>Help & safety</h3>
                <details className="answer">
                  <summary>Emergency help · Prototype</summary>
                  <p>
                    No emergency response is connected. If in danger, move to
                    safety when possible and call local emergency services
                    directly. No alert was sent.
                  </p>
                </details>
                <details className="answer">
                  <summary>Insurance help · Prototype</summary>
                  <p>
                    No coverage or claims service is active here. Contact your
                    insurer directly for any real policy or claim.
                  </p>
                </details>
                {d.requests.map((x) => (
                  <p key={x.id}>
                    {x.issue} · {x.reply || "Waiting for support"}
                  </p>
                ))}
                <h3>
                  Test earnings ·{" "}
                  {money(
                    d.trips.reduce((a, t) => a + t.earnings + t.incentive, 0),
                  )}
                </h3>
                <p>
                  ₹45 per completed delivery plus a ₹10 test incentive for
                  totals of ₹500 or more. No payout is sent.
                </p>
                {d.trips.map((t) => (
                  <p key={t.order_id}>
                    #{t.order_id.slice(0, 8)} · {money(t.earnings)} +{" "}
                    {money(t.incentive)} incentive
                  </p>
                ))}
              </div>
            )}
          </Status>
        </Modal>
      )}
    </>
  );
}
export function RiderHelp({ id }) {
  return (
    <details>
      <summary>Get delivery help</summary>
      <Form path={"/rider/help/" + id} label="Ask operations">
        <textarea
          aria-label="Delivery problem"
          name="text"
          required
          maxLength={500}
          placeholder="Describe the issue"
        />
        <small>For order issues only. Replies appear in Rider tools.</small>
      </Form>
    </details>
  );
}
export function RiderInbox() {
  const q = useApi("/admin/rider-help", 5000);
  return q.data?.length ? (
    <section className="panel stack">
      <h2>Rider requests</h2>
      {q.data.map((r) => (
        <Form
          key={r.id}
          path={"/admin/rider-help/" + r.id}
          label="Reply to rider"
        >
          <p>
            #{r.order_id.slice(0, 8)} · {r.issue}
          </p>
          <textarea name="text" required placeholder="Reply" />
        </Form>
      ))}
    </section>
  ) : null;
}
