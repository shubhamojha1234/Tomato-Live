import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";
import { useQuery } from "@tanstack/react-query";
import { ShoppingBasket } from "lucide-react";
export function BasketLink() {
  const { user } = useApp(),
    q = useApi("/combined/items", false, user?.role === "CUSTOMER");
  return q.data?.length ? (
    <Link className="pill" to="/combined">
      <ShoppingBasket size={16} /> Combined basket ·{" "}
      {q.data.reduce((a, b) => a + b.quantity, 0)}
    </Link>
  ) : null;
}
export function Combine({ item }) {
  const { guard, run, busy } = useApp();
  return (
    <button
      disabled={busy}
      className="textbtn small"
      onClick={() =>
        guard(() =>
          run(
            () => api.post("/combined/items", { item_id: item, delta: 1 }),
            "Added to combined basket",
          ),
        )
      }
    >
      + Combined basket
    </button>
  );
}
export function Combined() {
  const { place, run, busy, setModal } = useApp(),
    nav = useNavigate(),
    { id } = useParams();
  const destination = {
    address: place.address,
    dropoff: { lat: place.lat, lng: place.lng },
  };
  const q = useQuery({
    queryKey: ["combined-review", destination],
    queryFn: async () => (await api.post("/combined/review", destination)).data,
    enabled: !id,
    refetchInterval: 15000,
  });
  const batch = useApi("/combined/" + id, 3500, !!id);
  if (id) {
    const unpaid =
      batch.data?.orders.filter(
        (o) =>
          ["PENDING", "FAILED"].includes(o.payment_status) &&
          o.status === "PLACED",
      ) || [];
    return (
      <div className="narrow stack">
        <Back />
        <h1>Your restaurant orders</h1>
        <Status q={batch}>
          {batch.data?.orders.map((o) => (
            <Link className="panel stack" key={o.id} to={"/orders/" + o.id}>
              <h2>
                {o.restaurant} · {money(o.total)}
              </h2>
              <p>
                {title(o.status)} · Payment {title(o.payment_status)} · Refund{" "}
                {title(o.refund_status)}
              </p>
              <b className="red">Track or manage order →</b>
            </Link>
          ))}
        </Status>
        {!!unpaid.length && (
          <button
            className="primary"
            disabled={busy}
            onClick={() =>
              run(async () => {
                for (const o of unpaid)
                  await api.post("/payments/test/" + o.id, { card: "SUCCESS" });
              })
            }
          >
            Pay {money(unpaid.reduce((a, o) => a + o.total, 0))} with test card
          </button>
        )}
        <p>Each restaurant has its own order, payment and refund.</p>
      </div>
    );
  }
  function confirm() {
    const body = { destination, review: q.data.review },
      key = "batch:" + q.data.review;
    run(async () => {
      const token = sessionStorage.getItem(key) || crypto.randomUUID();
      sessionStorage.setItem(key, token);
      try {
        const res = await api.post("/combined/checkout", body, {
          headers: { "Idempotency-Key": token },
        });
        sessionStorage.removeItem(key);
        nav("/combined/" + res.data.id, { replace: true });
      } finally {
        q.refetch();
      }
    });
  }
  return (
    <div className="narrow stack">
      <Back />
      <h1>Combined basket</h1>
      <p>
        Immediate delivery to {place.address}{" "}
        <button className="textbtn" onClick={() => setModal("place")}>
          Change
        </button>
      </p>
      <Status q={q}>
        {q.data?.parts.map((p) => (
          <div className="panel stack" key={p.id}>
            <div className="between">
              <h2>{p.restaurant}</h2>
              <b>About {p.minutes} min</b>
            </div>
            {p.items.map((i) => (
              <div className="between" key={i.item_id}>
                <span>
                  {i.name} · {money(i.price * i.quantity)}{" "}
                  {!i.available && " · Unavailable"}
                </span>
                <div className="tools">
                  {[-1, 1].map((delta) => (
                    <button
                      key={delta}
                      disabled={busy}
                      className="pill"
                      onClick={() =>
                        run(() =>
                          api.post("/combined/items", {
                            item_id: i.item_id,
                            delta,
                          }),
                        )
                      }
                    >
                      {delta < 0 ? "−" : "+"}
                    </button>
                  ))}
                  × {i.quantity}
                </div>
              </div>
            ))}
            <p>
              Items {money(p.subtotal)} · Delivery {money(p.fee)} · Tax{" "}
              {money(p.tax)}
            </p>
            <b>{money(p.total)}</b>
          </div>
        ))}
        {q.data?.parts.length ? (
          <>
            <h2>Total {money(q.data.total)}</h2>
            <p>Confirm separate restaurant orders now. Test payment follows.</p>
            <button
              className="primary"
              disabled={
                busy ||
                q.data.parts.some((p) => p.items.some((x) => !x.available))
              }
              onClick={confirm}
            >
              Place {q.data.parts.length} restaurant orders
            </button>
          </>
        ) : (
          <p>Use + Combined basket on dishes from several restaurants.</p>
        )}
      </Status>
    </div>
  );
}
