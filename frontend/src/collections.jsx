import React, { useState } from "react";
import { Link } from "react-router-dom";
import { ChevronRight, Clock3 } from "lucide-react";
import { useApi, useApp, Food, Modal, money } from "./base";

function Pick({ item, quick }) {
  const query = quick
    ? "pickup=" + item.pickup_slot_id
    : "dish=" + item.item_id + "&lunch=1";
  const time =
    quick &&
    new Date(item.starts_at).toLocaleTimeString("en-IN", {
      hour: "numeric",
      minute: "2-digit",
      timeZone: "Asia/Kolkata",
      hour12: true,
    });
  return (
    <Link
      className="collection-pick"
      to={"/restaurants/" + item.restaurant_id + "?" + query}
    >
      <div className="pic">
        <Food id={item.image} />
      </div>
      <div className="pick-details">
        <strong>{quick ? item.restaurant : item.name}</strong>
        <span>
          {quick
            ? (item.distance_metres / 1000).toFixed(1) + " km from campus"
            : item.restaurant}
        </span>
        <b>
          {quick ? (
            <>
              <Clock3 size={14} /> {time} IST
            </>
          ) : (
            money(item.price)
          )}
        </b>
      </div>
      <ChevronRight size={16} />
    </Link>
  );
}

function Collection({ title, description, items, quick = false }) {
  const [expanded, expand] = useState(false);
  if (!items.length) return null;
  const picks = items.map((item) => (
    <Pick key={item.item_id} item={item} quick={quick} />
  ));
  return (
    <section aria-label={title} className="collection">
      <div className="between">
        <h2>{title}</h2>
        {items.length > 1 && (
          <button className="textbtn" onClick={() => expand(true)}>
            See all <ChevronRight size={16} />
          </button>
        )}
      </div>
      <p>{description}</p>
      <div className="pick-row">{picks.slice(0, 4)}</div>
      {expanded && (
        <Modal title={title} close={() => expand(false)}>
          <p className="small">{description}</p>
          <div className="stack mt-4">{picks}</div>
        </Modal>
      )}
    </section>
  );
}

export function Collections() {
  const { veg } = useApp();
  const q = useApi("/collections?veg=" + veg, 10000);
  const data = q.data;
  if (!data || q.error) return null;
  return (
    <>
      {data.lunch.length > 0 && (
        <Collection
          title="Lunch under ₹150"
          description="The ₹150 limit is per dish. Taxes and any delivery fee are added at checkout."
          items={data.lunch}
        />
      )}
      {data.quick_pickup.length > 0 && (
        <Collection
          quick
          title="Quick Pickup Near Acharya"
          description={
            "Within " +
            data.radius_metres / 1000 +
            " km of Acharya Institute of Technology · Pickup in the next " +
            data.window_minutes +
            " min"
          }
          items={data.quick_pickup}
        />
      )}
    </>
  );
}
