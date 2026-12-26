import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";
import { UsersRound, Link2 } from "lucide-react";
export function StartGroup({ id }) {
  const { run, busy, guard } = useApp(),
    nav = useNavigate();
  return (
    <button
      className="pill"
      disabled={busy}
      onClick={() =>
        guard(() =>
          run(async () =>
            nav("/group/" + (await api.post("/groups/" + id)).data.invite),
          ),
        )
      }
    >
      <UsersRound size={16} />
      Start group cart
    </button>
  );
}
export function Group() {
  const { user, place, run, busy, setModal, notify, veg } = useApp(),
    { link } = useParams(),
    nav = useNavigate(),
    path = "/groups/" + link;
  const q = useApi(path, 3000, !!user),
    g = q.data,
    menu = useApi("/restaurants/" + g?.restaurant_id, 15000, !!g);
  if (!user)
    return (
      <section className="panel narrow stack">
        <h1>Join a group cart</h1>
        <p>
          Sign in with your own customer account so everyone can see your picks.
        </p>
        <button className="primary" onClick={() => setModal("auth")}>
          Sign in to join
        </button>
      </section>
    );
  if (q.isError)
    return (
      <section className="panel narrow stack">
        <Back />
        <h2>Invite unavailable</h2>
        <p>Ask the host for a fresh link.</p>
      </section>
    );
  if (!g) return <Status q={q} />;
  const send = (action, body = {}, done) =>
    run(async () => {
      const { data } = await api.post(path + "/" + action, body);
      done?.(data);
    });
  const edit = (item_id, delta) => send("items", { item_id, delta });
  const sum = g.lines.reduce((n, x) => n + x.price * x.quantity, 0),
    fee = sum && sum < 499 ? 35 : 0;
  return (
    <div className="narrow stack">
      <Back to={"/restaurants/" + g.restaurant_id} label="Restaurant" />
      <h1>{g.restaurant}</h1>
      <section className="panel stack">
        <div className="between">
          <h2>Group cart</h2>
          <b>
            {g.is_host ? "Host" : "Guest"} · {g.locked ? "Locked" : "Open"}
          </b>
        </div>
        {g.is_host && !g.order_id && (
          <>
            <input
              aria-label="Invite link"
              readOnly
              value={location.href}
              onFocus={(e) => e.target.select()}
            />
            <div className="tools">
              <button
                className="pill"
                onClick={async () => {
                  try {
                    await navigator.clipboard.writeText(location.href);
                    notify("Link copied");
                  } catch {
                    notify("Select and copy the link above");
                  }
                }}
              >
                <Link2 size={15} />
                Copy invite
              </button>
              <button
                disabled={busy}
                className="textbtn"
                onClick={() =>
                  send("revoke", {}, (r) =>
                    nav("/group/" + r.invite, { replace: true }),
                  )
                }
              >
                Revoke & replace link
              </button>
            </div>
          </>
        )}
        {!g.lines.length && <p>Add the first dish below.</p>}
        {g.lines.map((x) => (
          <div className="between" key={x.owner_id + x.item_id}>
            <div>
              <strong>
                {x.quantity} × {x.name}
              </strong>
              <p>
                {x.contributor}
                {x.owner_id === user.id ? " (you)" : ""} ·{" "}
                {money(x.quantity * x.price)} {!x.available && " · Sold out"}
              </p>
            </div>
            {!g.locked && x.owner_id === user.id && (
              <div className="tools">
                {[-1, 1].map((n) => (
                  <button
                    className="pill"
                    disabled={busy}
                    key={n}
                    onClick={() => edit(x.item_id, n)}
                  >
                    {n > 0 ? "+" : "−"}
                  </button>
                ))}
                <button
                  className="textbtn"
                  disabled={busy}
                  onClick={() => edit(x.item_id, -x.quantity)}
                >
                  Remove
                </button>
              </div>
            )}
          </div>
        ))}
        <p>
          Delivery {money(fee)} · Tax {money(Math.round(sum * 5) / 100)}
        </p>
        <h3>Total {money(sum + fee + Math.round(sum * 5) / 100)}</h3>
        {g.order_id ? (
          <Link className="primary" to={"/orders/" + g.order_id}>
            View order
          </Link>
        ) : g.is_host ? (
          <>
            <button
              className="pill"
              disabled={busy || !g.lines.length}
              onClick={() => send("lock?locked=" + !g.locked)}
            >
              {g.locked ? "Unlock cart" : "Lock cart"}
            </button>
            {g.locked && (
              <>
                <p>
                  Delivery to {place.address}{" "}
                  <button className="textbtn" onClick={() => setModal("place")}>
                    Change
                  </button>
                </p>
                <button
                  className="primary"
                  disabled={busy}
                  onClick={() =>
                    send(
                      "checkout",
                      {
                        dropoff: { lat: place.lat, lng: place.lng },
                        address: place.address,
                      },
                      (o) => nav("/orders/" + o.id),
                    )
                  }
                >
                  Place group order ·{" "}
                  {money(
                    g.locked_total + fee + Math.round(g.locked_total * 5) / 100,
                  )}
                </button>
                <small>Test payment follows on the order page.</small>
              </>
            )}
          </>
        ) : (
          <p>Only your host can lock the cart and check out.</p>
        )}
      </section>
      {!g.locked && (
        <section className="panel stack">
          <h2>Add your picks</h2>
          {menu.data?.menu
            .filter((x) => x.available && (!veg || x.veg === true))
            .map((x) => (
              <div key={x.id} className="between">
                <div>
                  {x.name} · {money(x.price)}
                </div>
                <button
                  className="pill"
                  disabled={busy}
                  onClick={() => edit(x.id, 1)}
                >
                  Add
                </button>
              </div>
            ))}
        </section>
      )}
    </div>
  );
}
