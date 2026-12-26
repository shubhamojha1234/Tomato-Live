import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";
import { useQuery } from "@tanstack/react-query";
export function useDiscount(cart, pickup) {
  const [code, setCode] = useState(""),
    [pass, setPass] = useState(false),
    [credit, setCredit] = useState(false);
  const restaurant_id = cart[0]?.restaurant_id,
    benefits = {
      code,
      credit,
      member:
        pass &&
        !pickup &&
        cart.reduce((a, x) => a + x.quantity * x.price, 0) < 499,
    };
  const body = {
      restaurant_id,
      pickup,
      items: cart.map(({ item_id, quantity }) => ({ item_id, quantity })),
      benefits,
    },
    used = !!(code || benefits.member || credit);
  const quote = useQuery({
    queryKey: ["discount", body],
    enabled: !!restaurant_id && used,
    queryFn: async () => (await api.post("/benefits/quote", body)).data,
  });
  return {
    code,
    setCode,
    credit,
    setCredit,
    pass,
    setPass,
    quote,
    used,
    price: used ? quote.data : null,
    blocked: used && (!quote.data || quote.isError || quote.isFetching),
    request: used
      ? { benefits: { ...benefits, expected_total: quote.data?.total } }
      : {},
  };
}
export function Offers({ model: m, restaurant, fee }) {
  const q = useApi("/benefits/" + restaurant, 15000),
    { run, busy } = useApp(),
    data = q.data;
  return (
    <section className="stack">
      <h3>Offers & credits</h3>
      {data?.offers.map((o) => (
        <button className="pill" key={o.id} onClick={() => m.setCode(o.code)}>
          {o.code} · ₹{o.amount} off from ₹{o.minimum}
        </button>
      ))}
      <form
        className="tools"
        onSubmit={(e) => {
          e.preventDefault();
          m.setCode(e.target.elements.coupon.value.trim());
        }}
      >
        <input
          style={{ minWidth: 0, flex: 1 }}
          aria-label="Coupon code"
          name="coupon"
          placeholder="Coupon code"
          required
        />
        <button className="pill">Apply</button>
      </form>
      {m.code && (
        <button className="textbtn" onClick={() => m.setCode("")}>
          Remove {m.code}
        </button>
      )}
      {data && (
        <>
          <small>
            Test membership · Five ₹35 delivery fee waivers in 30 days on
            single-restaurant orders. No renewal. Get ₹30 test credit after a
            scheduled delivery arrives past its window.
          </small>
          {data.pass.id ? (
            <label>
              <input
                type="checkbox"
                checked={m.pass && !!fee}
                disabled={!fee}
                onChange={(e) => m.setPass(e.target.checked)}
              />{" "}
              Use membership · {data.pass.remaining} left until{" "}
              {new Date(data.pass.until_at).toLocaleDateString()}
            </label>
          ) : (
            <button
              className="pill"
              disabled={busy}
              onClick={() =>
                confirm(
                  "Confirm ₹99 in test funds for 30 days? No real charge.",
                ) &&
                run(
                  () => api.post("/membership", { confirm_test: true }),
                  "Test membership active",
                )
              }
            >
              Join for ₹99 · test only
            </button>
          )}
          {data.credits > 0 && (
            <label>
              <input
                type="checkbox"
                checked={m.credit}
                onChange={(e) => m.setCredit(e.target.checked)}
              />{" "}
              Use ₹30 late credit ({data.credits} left)
            </label>
          )}
        </>
      )}
      {m.used && (
        <Status q={m.quote}>
          {m.price && (
            <b className="red">
              You save {money(m.price.discount + fee - m.price.delivery_fee)}
            </b>
          )}
        </Status>
      )}
    </section>
  );
}
export function Promotions() {
  const [open, set] = useState(false),
    { busy, run } = useApp(),
    q = useApi("/restaurant/offers", 10000, open);
  return (
    <>
      <button className="pill" onClick={() => set(true)}>
        Offers
      </button>
      {open && (
        <Modal close={() => set(false)} title="Restaurant offers">
          <form
            className="stack"
            onSubmit={(e) => {
              e.preventDefault();
              const form = e.target,
                d = Object.fromEntries(new FormData(form));
              run(async () => {
                await api.post("/restaurant/offers", {
                  ...d,
                  expires_at: d.expires_at + ":00+05:30",
                });
                form.reset();
              }, "Offer created");
            }}
          >
            <p>
              Fund a fixed discount from your restaurant’s test balance. Applies
              to single-restaurant carts.
            </p>
            <label className="field">
              Coupon code
              <input name="code" pattern="[A-Za-z0-9]{3,20}" required />
            </label>
            <div className="pair">
              {[
                ["amount", "Discount ₹"],
                ["minimum", "Minimum ₹"],
                ["usage_limit", "Total uses"],
                ["per_customer", "Per customer"],
              ].map(([name, label]) => (
                <label key={name} className="field">
                  {label}
                  <input
                    type="number"
                    min={name === "minimum" ? 0 : 1}
                    name={name}
                    required
                  />
                </label>
              ))}
            </div>
            <label className="field">
              Expiry (IST)
              <input type="datetime-local" name="expires_at" required />
            </label>
            <button className="primary" disabled={busy}>
              Create offer
            </button>
            {q.data?.map((o) => (
              <div key={o.id}>
                <strong>{o.code}</strong> · {o.uses}/{o.usage_limit} redeemed ·{" "}
                {money(o.funded)} funded{" "}
                <button
                  type="button"
                  className="textbtn"
                  onClick={() =>
                    run(() => api.post("/restaurant/offers/" + o.id + "/pause"))
                  }
                >
                  {o.active ? "Pause" : "Resume"}
                </button>
              </div>
            ))}
          </form>
        </Modal>
      )}
    </>
  );
}
