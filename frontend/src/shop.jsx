import React, { useState, useRef, useEffect } from "react";
import { Link, useParams, useNavigate } from "react-router-dom";
import {
  ArrowRight,
  ArrowLeft,
  ChevronDown,
  Clock3,
  Star,
  SlidersHorizontal,
  ShoppingBag,
  ChevronRight,
  ShieldCheck,
  CheckCircle2,
  MessageCircle,
  Send,
  Radio,
  Search,
  X,
} from "lucide-react";
import {
  api,
  useApi,
  useApp,
  Food,
  Fav,
  names,
  money,
  Qty,
  Back,
  Status,
  Empty,
  Modal,
  Option,
  Tag,
  title,
} from "./base";
import { LiveMap, useStream } from "./live";
function Hero() {
  const [slide, change] = useState(0);
  const [dish, copy, route] = [
    [
      "Biryani cravings?",
      "Free delivery on orders of ₹499 and above",
      "kitchen-01",
    ],
    [
      "Pizza night?",
      "Explore cheesy favourites from Oven Story Pizza",
      "kitchen-03",
    ],
    ["Burger break?", "Stacked, grilled and made to order", "kitchen-02"],
  ][slide];
  return (
    <section className={"hero slide" + slide} aria-label="Featured restaurants">
      {slide === 0 ? (
        <img
          src="/food/hero.png"
          className="hero-img"
          alt="Chicken biryani with raita"
        />
      ) : (
        <div className="alt-img">
          <Food id={slide === 1 ? "pizza" : "burger"} />
        </div>
      )}
      <div className="hero-copy">
        <div className="eyebrow">
          <span />
          {slide === 0 ? "Tomato special" : "Featured pick"}
        </div>
        <h1>{dish}</h1>
        <p>{copy}</p>
        <Link className="hero-btn" to={"/restaurants/" + route}>
          Order now <ArrowRight size={17} strokeWidth={2.4} />
        </Link>
      </div>
      <svg
        className="doodle"
        viewBox="0 0 130 85"
        fill="none"
        stroke="currentColor"
        strokeWidth="3"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
      >
        <path d="M4 52C31 72 69 61 67 36C65 14 32 28 53 47C71 63 101 45 118 15M97 21L120 12L117 34" />
      </svg>
      <svg
        className="rays"
        viewBox="0 0 72 70"
        fill="none"
        stroke="currentColor"
        strokeWidth="5"
        strokeLinecap="round"
        aria-hidden="true"
      >
        <path d="M10 42L32 50M28 13L47 37M62 6L61 27" />
      </svg>
      <div className="dots">
        {[0, 1, 2].map((i) => (
          <button
            aria-label={"Show offer " + (i + 1)}
            key={i}
            onClick={() => change(i)}
            aria-pressed={i === slide}
          />
        ))}
      </div>
    </section>
  );
}
function Categories({ filter, choose }) {
  const ref = useRef();
  function scroll(n) {
    const el = ref.current;
    el.scrollBy({ left: n * el.clientWidth * 0.73, behavior: "smooth" });
  }
  const [ends, setEnds] = useState([true, false]);
  function check() {
    const e = ref.current;
    setEnds([
      e.scrollLeft < 2,
      e.scrollLeft + e.clientWidth >= e.scrollWidth - 2,
    ]);
  }
  return (
    <section className="categories">
      <div className="between">
        <h2>What’s on your mind?</h2>
        <div className="arrows">
          <button
            className="circle"
            disabled={ends[0]}
            aria-label="Previous categories"
            onClick={() => scroll(-1)}
          >
            <ArrowLeft size={19} />
          </button>
          <button
            className="circle"
            disabled={ends[1]}
            aria-label="More categories"
            onClick={() => scroll(1)}
          >
            <ArrowRight size={19} />
          </button>
        </div>
      </div>
      <div className="rail" ref={ref} onScroll={check}>
        {Object.entries(names).map(([k, label]) => (
          <button
            className={"category " + (k === filter ? "active" : "")}
            key={k}
            aria-pressed={k === filter}
            onClick={() => choose(filter === k ? "" : k)}
          >
            <Food cut id={k} />
            <span>{label}</span>
          </button>
        ))}
      </div>
    </section>
  );
}
function Rating({ r }) {
  return (
    <span className="rating">
      <Star size={12} fill="currentColor" />
      {Number(r).toFixed(1)}
    </span>
  );
}
function Card({ r }) {
  return (
    <article className="restaurant">
      <Link to={"/restaurants/" + r.id}>
        <div className="cover">
          <Food id={r.image} />
          <span className="time">
            <Clock3 size={14} strokeWidth={2.4} />
            {r.is_open
              ? r.prep_minutes + 5 + "–" + (r.prep_minutes + 10) + " min"
              : "Closed"}
          </span>
        </div>
        <div className="between mt-3">
          <h3>{r.name}</h3>
          <Rating r={r.rating} />
        </div>
        <p>{r.cuisine}</p>
        <p className="small">
          {r.address.split(",")[0]} ·{" "}
          {r.price ? "From " + money(r.price) : "Menu unavailable"}
        </p>
      </Link>
      <Fav id={r.id} />
    </article>
  );
}
export function Discover({ saved }) {
  const { catalog, favorites, search, setSearch } = useApp(),
    [category, setCategory] = useState(""),
    [filters, setFilters] = useState([]),
    [dialog, open] = useState(""),
    [sort, setSort] = useState("Recommended");
  const anchor = useRef();
  const choices = {
    "Rated 4.5+": (r) => r.rating >= 4.5,
    "Under 30 min": (r) => r.prep_minutes + 5 <= 30,
    "Under ₹200": (r) => r.price && r.price < 200,
    "Open now": (r) => r.is_open,
  };
  const sorts = {
    Recommended: () => 0,
    "Rating: high to low": (a, b) => b.rating - a.rating,
    "Fastest delivery": (a, b) => a.prep_minutes - b.prep_minutes,
    "Price: low to high": (a, b) => a.price - b.price,
  };
  const results = (catalog.data || [])
    .filter(
      (r) =>
        (!saved || favorites.some((f) => f.restaurant_id === r.id)) &&
        (!category || r.image === category) &&
        filters.every((k) => choices[k](r)) &&
        [r.name, r.cuisine, r.dishes, r.address]
          .join(" ")
          .toLowerCase()
          .includes(search.trim().toLowerCase()),
    )
    .sort(sorts[sort]);
  useEffect(() => {
    if (search) setCategory("");
  }, [search]);
  function toggle(k) {
    setFilters(
      filters.includes(k) ? filters.filter((x) => x !== k) : [...filters, k],
    );
  }
  return (
    <>
      {!saved && !search && (
        <>
          <Hero />
          <Categories
            filter={category}
            choose={(x) => {
              setCategory(x);
              anchor.current?.scrollIntoView({
                behavior: "smooth",
                block: "nearest",
              });
            }}
          />
        </>
      )}
      {saved && <Back />}
      <section ref={anchor} className="results">
        <div className="between result-head">
          <h2>
            {saved
              ? "Your favourites"
              : search
                ? "Results for “" + search + "”"
                : category
                  ? names[category] + " near you"
                  : "Restaurants near you"}
          </h2>
          <div className="filters">
            <button
              className={"pill " + (filters.length ? "selected" : "")}
              onClick={() => open("Filters")}
            >
              <SlidersHorizontal size={16} />
              Filters {filters.length || ""}
            </button>
            <button className="pill" onClick={() => open("Sort by")}>
              {sort === "Recommended" ? "Sort by" : sort}
              <ChevronDown size={16} />
            </button>
          </div>
        </div>
        {(category || filters.length > 0) && (
          <div className="flex flex-wrap gap-2 my-4">
            {category && (
              <button className="pill selected" onClick={() => setCategory("")}>
                {names[category]} <X size={15} />
              </button>
            )}
            {filters.map((x) => (
              <button
                className="pill selected"
                key={x}
                onClick={() => toggle(x)}
              >
                {x} <X size={15} />
              </button>
            ))}
          </div>
        )}
        <Status q={catalog}>
          {results.length ? (
            <div className="cards">
              {results.map((r) => (
                <Card key={r.id} r={r} />
              ))}
            </div>
          ) : (
            <div className="empty">
              <Search size={32} />
              <h3>
                {saved
                  ? "No saved restaurants found"
                  : "No matching restaurants"}
              </h3>
              <button
                className="textbtn"
                onClick={() => {
                  setCategory("");
                  setFilters([]);
                  setSearch("");
                  if (saved) window.location.assign("/");
                }}
              >
                Show all restaurants
              </button>
            </div>
          )}
        </Status>
      </section>
      {dialog && (
        <Modal title={dialog} close={() => open("")}>
          <div className="stack">
            {dialog === "Filters" ? (
              <>
                {Object.keys(choices).map((k) => (
                  <Option
                    label={k}
                    key={k}
                    active={filters.includes(k)}
                    choose={() => toggle(k)}
                  />
                ))}
                <button className="primary" onClick={() => open("")}>
                  Show {results.length} restaurants
                </button>
              </>
            ) : (
              Object.keys(sorts).map((k) => (
                <Option
                  label={k}
                  key={k}
                  active={k === sort}
                  choose={() => {
                    setSort(k);
                    open("");
                  }}
                />
              ))
            )}
          </div>
        </Modal>
      )}
    </>
  );
}
export function Restaurant() {
  const { id } = useParams(),
    q = useApi("/restaurants/" + id),
    r = q.data,
    { cart, count } = useApp(),
    [veg, setVeg] = useState(false),
    [tab, setTab] = useState("Menu");
  const menu = r?.menu.filter((x) => !veg || x.veg) || [];
  return (
    <>
      <Back />
      <Status q={q}>
        {r && (
          <div className="narrow">
            <div className="detail-hero">
              <div>
                <h1>{r.name}</h1>
                <p>{r.cuisine}</p>
                <p className="small">{r.address}</p>
                <div className="flex items-center gap-3 mt-4">
                  <Rating r={r.rating} />
                  <Clock3 size={17} />
                  {r.is_open
                    ? r.prep_minutes + 5 + "–" + (r.prep_minutes + 10) + " min"
                    : "Closed"}
                </div>
              </div>
              <div className="cover">
                <Food id={r.image} />
                <Fav id={r.id} />
              </div>
            </div>
            <div className="tabs">
              {["Menu", "Reviews"].map((x) => (
                <button
                  className={tab === x ? "on" : ""}
                  key={x}
                  onClick={() => setTab(x)}
                >
                  {x}
                </button>
              ))}
              {tab === "Menu" && (
                <label className="ml-auto flex items-center gap-2 text-sm">
                  <input
                    type="checkbox"
                    checked={veg}
                    onChange={() => setVeg(!veg)}
                  />
                  Veg only
                </label>
              )}
            </div>
            {tab === "Menu" ? (
              menu.length ? (
                menu.map((x) => (
                  <div className="dish" key={x.id}>
                    <div>
                      <span className={x.veg ? "veg" : "nonveg"}>
                        {x.veg ? "Veg" : "Non-veg"}
                      </span>
                      <h3>{x.name}</h3>
                      <b>{money(x.price)}</b>
                      <p>{x.description}</p>
                    </div>
                    <div className="thumb">
                      <Food id={x.image} />
                      {r.is_open && x.available ? (
                        <Qty id={x.id} />
                      ) : (
                        <b>Unavailable</b>
                      )}
                    </div>
                  </div>
                ))
              ) : (
                <Empty
                  title="No items available"
                  action="Explore restaurants"
                />
              )
            ) : r.reviews.length ? (
              r.reviews.map((v, i) => (
                <div className="panel my-5" key={i}>
                  <Rating r={v.rating} /> <b>{v.name}</b>
                  <p>{v.comment}</p>
                </div>
              ))
            ) : (
              <Empty
                title="No reviews yet"
                detail="Review this restaurant after your delivery."
                action=""
              />
            )}
            {count > 0 && (
              <Link className="primary cartbar" to="/cart">
                <ShoppingBag size={19} />
                {count} items ·{" "}
                {money(cart.reduce((a, x) => a + x.quantity * x.price, 0))}
                <span className="ml-auto">View cart</span>
                <ArrowRight size={17} />
              </Link>
            )}
          </div>
        )}
      </Status>
    </>
  );
}
function Bill({ subtotal, tax, delivery_fee, total }) {
  return (
    <div className="bill">
      <h3>Bill details</h3>
      <div>
        Item total<b>{money(subtotal)}</b>
      </div>
      <div>
        Delivery fee<b>{delivery_fee ? money(delivery_fee) : "Free"}</b>
      </div>
      <div>
        Taxes (5%)<b>{money(tax)}</b>
      </div>
      <div className="total">
        Total<b>{money(total)}</b>
      </div>
    </div>
  );
}
export function Checkout() {
  const { cart, user, place, setModal, run, busy } = useApp(),
    nav = useNavigate();
  if (!cart.length)
    return (
      <Empty
        title="Your cart is empty"
        detail="Add a dish from a restaurant to get started."
      />
    );
  const sub = cart.reduce((a, x) => a + x.price * x.quantity, 0),
    tax = Math.round(sub * 5) / 100,
    fee = sub >= 499 ? 0 : 35;
  async function checkout() {
    run(async () => {
      const body = {
        restaurant_id: cart[0].restaurant_id,
        items: cart.map(({ item_id, quantity }) => ({ item_id, quantity })),
        delivery_address: place,
      };
      const key = "checkout:" + user.id + JSON.stringify(body);
      const token = sessionStorage.getItem(key) || crypto.randomUUID();
      sessionStorage.setItem(key, token);
      const { data } = await api.post("/orders", body, {
        headers: { "Idempotency-Key": token },
      });
      localStorage.lastKitchen = data.restaurant_id;
      sessionStorage.removeItem(key);
      nav("/orders/" + data.id);
    });
  }
  return (
    <>
      <Back
        to={"/restaurants/" + cart[0].restaurant_id}
        label="Add more items"
      />
      <h1>Your cart</h1>
      <div className="columns">
        <div className="stack">
          <div className="panel">
            <h2>{cart[0].restaurant}</h2>
            {cart.map((x) => (
              <div className="lineitem" key={x.item_id}>
                <Food id={x.image} />
                <strong className="flex-1">{x.name}</strong>
                <Qty id={x.item_id} />
                <b>{money(x.quantity * x.price)}</b>
              </div>
            ))}
          </div>
          <div className="panel">
            <div className="between">
              <h3>Deliver to</h3>
              <button className="textbtn" onClick={() => setModal("place")}>
                Change
              </button>
            </div>
            <p>{place.address}, Bengaluru</p>
          </div>
        </div>
        <div className="panel stack">
          <Bill
            subtotal={sub}
            tax={tax}
            delivery_fee={fee}
            total={sub + fee + tax}
          />
          <button disabled={busy} className="primary" onClick={checkout}>
            Place order <ArrowRight size={17} />
          </button>
          <p className="small">Confirm your mock payment on the next screen.</p>
        </div>
      </div>
    </>
  );
}
export function Orders() {
  const q = useApi("/orders", 4000);
  return (
    <div className="narrow">
      <Back />
      <h1>Your orders</h1>
      <Status q={q}>
        {q.data?.length ? (
          q.data.map((o) => (
            <Link className="panel order-row" to={"/orders/" + o.id} key={o.id}>
              <Food id={o.image} />
              <div className="flex-1">
                <h3>{o.restaurant}</h3>
                <p>
                  {new Date(o.created_at).toLocaleString()} · {money(o.total)}
                </p>
              </div>
              <Tag status={o.status} />
              <ChevronRight size={19} />
            </Link>
          ))
        ) : (
          <Empty title="No orders yet" />
        )}
      </Status>
    </div>
  );
}
export function Items({ o }) {
  return (
    <>
      {o.items?.map((x) => (
        <div className="between my-3" key={x.item_id}>
          <span>
            {x.quantity} × {x.name}
          </span>
          <strong>{money(x.quantity * x.price)}</strong>
        </div>
      ))}
    </>
  );
}
function Help({ id }) {
  const { run, busy } = useApp(),
    [log, update] = useState([]),
    [question, set] = useState("");
  function ask(q) {
    if (!q.trim()) return;
    run(async () => {
      const r = await api.post("/support/ask", { order_id: id, question: q });
      update((v) => [...v, { q, a: r.data.answer }]);
      set("");
    });
  }
  return (
    <div className="panel stack">
      <h3 className="flex items-center gap-2">
        <MessageCircle size={20} className="red" />
        Order support
      </h3>
      {log.map(({ q, a }, i) => (
        <div key={i}>
          <b>{q}</b>
          <p>{a}</p>
        </div>
      ))}
      <div className="flex flex-wrap gap-2">
        {["Where is my order?", "Why is it late?"].map((q) => (
          <button
            className="pill"
            disabled={busy}
            key={q}
            onClick={() => ask(q)}
          >
            {q}
          </button>
        ))}
      </div>
      <form
        className="flex gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          ask(question);
        }}
      >
        <input
          maxLength={500}
          placeholder="Ask about your order"
          value={question}
          onChange={(e) => set(e.target.value)}
        />
        <button disabled={busy} className="primary" aria-label="Send question">
          <Send size={17} />
        </button>
      </form>
    </div>
  );
}
export function Order() {
  const { id } = useParams(),
    q = useApi("/orders/" + id),
    { run, busy } = useApp(),
    [snapshot, live] = useStream(id),
    o = q.data && { ...q.data, ...snapshot };
  const done = ["DELIVERED", "CANCELLED"].includes(o?.status);
  function act(path, body, msg) {
    run(async () => {
      await api.post(path, body);
      await q.refetch();
    }, msg);
  }
  return (
    <>
      <Back to="/orders" label="All orders" />
      <Status q={q}>
        {o && (
          <>
            <div className="between">
              <h1>{o.restaurant}</h1>
              <Tag status={o.status} />
            </div>
            <p>Order #{o.id.slice(0, 8)}</p>
            <div className="columns">
              <div className="stack">
                {o.payment_status === "PENDING" ? (
                  <div className="panel stack">
                    <h2>Complete payment</h2>
                    <p>
                      This is a mock payment. No real money will be charged.
                    </p>
                    <button
                      disabled={busy}
                      className="primary"
                      onClick={() =>
                        act("/payments/mock/" + id, {}, "Payment confirmed")
                      }
                    >
                      <ShieldCheck size={18} />
                      Pay {money(o.total)}
                    </button>
                  </div>
                ) : (
                  !done && (
                    <div className="panel stack">
                      <div className="between">
                        <h2>
                          {o.eta_minutes
                            ? "Arriving in " + o.eta_minutes + " min"
                            : "Checking ETA"}
                        </h2>
                        <span className="live">
                          <Radio size={16} />
                          {live ? "Live" : "Connecting"}
                        </span>
                      </div>
                      <LiveMap order={o} />
                      <p>
                        {o.rider_id
                          ? o.rider_name +
                            (o.rider_location
                              ? " is your rider."
                              : " • Location unavailable")
                          : o.status === "READY"
                            ? "Looking for a nearby rider."
                            : o.status === "ACCEPTED"
                              ? "The kitchen is preparing your food."
                              : "Waiting for restaurant confirmation."}
                      </p>
                    </div>
                  )
                )}
                <div className="panel">
                  <h3>Order progress</h3>
                  {o.history.map((h) => (
                    <div className="stage" key={h.status}>
                      <CheckCircle2 size={17} />
                      {title(h.status)}
                      <small>{new Date(h.at).toLocaleTimeString()}</small>
                    </div>
                  ))}
                  {o.status === "PLACED" && (
                    <button
                      className="textbtn mt-3"
                      disabled={busy}
                      onClick={() => {
                        if (confirm("Cancel this order?"))
                          act(
                            "/orders/" + id + "/status",
                            { status: "CANCELLED" },
                            "Order cancelled",
                          );
                      }}
                    >
                      Cancel order
                    </button>
                  )}
                </div>
                {o.status === "DELIVERED" && !o.reviewed && (
                  <form
                    className="panel stack"
                    onSubmit={(e) => {
                      e.preventDefault();
                      act(
                        "/orders/" + id + "/review",
                        Object.fromEntries(new FormData(e.target)),
                        "Review posted",
                      );
                    }}
                  >
                    <h3>Review your meal</h3>
                    <select name="rating">
                      {[5, 4, 3, 2, 1].map((n) => (
                        <option key={n} value={n}>
                          {n} stars
                        </option>
                      ))}
                    </select>
                    <input
                      name="comment"
                      required
                      maxLength={500}
                      placeholder="How was the food?"
                    />
                    <button className="primary">Post review</button>
                  </form>
                )}
                <Help id={id} />
              </div>
              <div className="panel">
                <h3>Order details</h3>
                <p>{o.address}</p>
                <Items o={o} />
                <hr />
                <Bill {...o} />
                <div className="between mt-4">
                  Payment
                  <Tag status={o.payment_status} />
                </div>
              </div>
            </div>
          </>
        )}
      </Status>
    </>
  );
}
