import React, { useState } from "react";
import { useNavigate } from "react-router-dom";
import { RotateCcw } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { api, useApp, Modal, Status, message, money } from "./base";

export function OrderAgain({ order }) {
  const [open, setOpen] = useState(false);
  if (order.status !== "DELIVERED") return null;
  return (
    <>
      <button className="pill reorder-action" onClick={() => setOpen(true)}>
        <RotateCcw size={15} />
        Order Again
      </button>
      {open && <ReorderReview id={order.id} close={() => setOpen(false)} />}
    </>
  );
}

function ReorderReview({ id, close }) {
  const { user, run, busy } = useApp(),
    nav = useNavigate();
  const [error, setError] = useState("");
  const path = "/orders/" + id + "/reorder";
  const q = useQuery({
    queryKey: [path, user.id],
    queryFn: async () => (await api.get(path)).data,
    staleTime: 0,
    gcTime: 0,
    refetchOnWindowFocus: false,
  });
  const p = q.data;
  const available =
    p?.items.filter((line) => line.availability === "AVAILABLE") || [];
  const subtotal = available.reduce(
    (sum, line) => sum + line.quantity * line.price,
    0,
  );
  const canReorder = p?.is_open && available.length > 0;
  async function rebuild() {
    setError("");
    const ok = await run(async () => {
      try {
        await api.post(path, {
          revision: p.revision,
          replace: !!p.cart_restaurant,
        });
      } catch (e) {
        setError(message(e));
        if (e.response?.status === 409) await q.refetch();
        throw e;
      }
    });
    if (ok) nav("/cart");
  }
  return (
    <Modal title="Order Again" close={close}>
      <Status q={q}>
        {p && (
          <div className="stack">
            <div>
              <h3>{p.restaurant}</h3>
              <p className="small">
                Only available items will go into your cart. You’ll choose
                delivery or pickup and confirm at checkout.
              </p>
            </div>
            <div className="reorder-lines">
              {p.items.map((line) => (
                <div className="reorder-line" key={line.item_id}>
                  <div className="between">
                    <b>
                      {line.quantity} × {line.name}
                    </b>
                    {line.availability === "AVAILABLE" ? (
                      <b>{money(line.quantity * line.price)}</b>
                    ) : (
                      <span className="unavailable">
                        {line.availability === "REMOVED"
                          ? "Removed"
                          : "Sold out"}
                      </span>
                    )}
                  </div>
                  {line.original_name !== line.name && (
                    <p className="small">Previously {line.original_name}</p>
                  )}
                  {line.price_changed && (
                    <p className="price-change">
                      Price changed · <s>{money(line.previous_price)}</s> →{" "}
                      {money(line.price)} each
                    </p>
                  )}
                </div>
              ))}
            </div>
            {canReorder ? (
              <>
                <div className="between">
                  <strong>Item subtotal</strong>
                  <strong>{money(subtotal)}</strong>
                </div>
                {p.cart_restaurant && (
                  <p className="replace-note">
                    Replace your cart from <b>{p.cart_restaurant}</b>? This will
                    remove the items currently in your cart.
                  </p>
                )}
              </>
            ) : (
              <p className="replace-note">
                {!p.is_open
                  ? "This restaurant is closed."
                  : "None of these items are available."}{" "}
                Your cart is unchanged.
              </p>
            )}
            {error && (
              <p role="alert" className="failure">
                {error}
              </p>
            )}
            {canReorder && (
              <button
                className="primary"
                disabled={busy || q.isFetching}
                onClick={rebuild}
              >
                {p.cart_restaurant ? "Replace cart" : "Add to cart"}
              </button>
            )}
            <button className="pill" disabled={busy} onClick={close}>
              {p.cart_restaurant ? "Keep current cart" : "Close review"}
            </button>
          </div>
        )}
      </Status>
    </Modal>
  );
}
