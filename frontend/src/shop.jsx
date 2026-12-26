import { StartGroup } from "./groups";
import { Combine, BasketLink } from "./combined";
import { Filters, Facts, Info, eligible, MorePicks } from "./options";
import { useDiscount, Offers } from "./benefits";
import { Ads } from "./partners";
import { Dining, Meal } from "./dining";
import { Gift, GiftFields, Specials } from "./special";
import React, { useState, useRef, useEffect } from "react";
import {
  Link,
  useParams,
  useNavigate,
  useSearchParams,
} from "react-router-dom";
import {
  ArrowRight,
  Leaf,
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
} from "./base";
import { LiveMap, useStream } from "./live";
import { DeliveryTime, WindowLabel } from "./delivery";
import {
  PickupChoice,
  PickupDetails,
  OrderTag,
  orderStage,
  formatTime,
} from "./pickup";
import { Collections } from "./collections";
import { OrderAgain } from "./reorder";
import { OrderTickets } from "./tickets";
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
function Categories({ filter, choose, allowed }) {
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
        {Object.entries(names)
          .filter(([k]) => !allowed || allowed.has(k))
          .map(([k, label]) => (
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
  const {
      healthy,
      pack,
      catalog: fullCatalog,
      favorites,
      search,
      setSearch,
      veg,
      setVeg,
    } = useApp(),
    vegCatalog = useApi("/restaurants?veg=true", 15000, veg),
    catalog = veg ? vegCatalog : fullCatalog,
    [category, setCategory] = useState(""),
    [filters, setFilters] = useState([]),
    [dialog, open] = useState(""),
    [sort, setSort] = useState("Recommended");
  const discovery = useApi(
      "/discover?veg=" +
        veg +
        "&healthy=" +
        healthy +
        "&packaging=" +
        encodeURIComponent(pack),
      15000,
    ),
    filtered = healthy || pack;
  const matches = discovery.data || [];
  const anchor = useRef();
  const types = (r) => (r.dish_categories || "").split(",");
  const allowed = veg ? new Set((catalog.data || []).flatMap(types)) : null;
  useEffect(() => setCategory(""), [veg]);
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
    .flatMap((r) => {
      if (!filtered) return [r];
      const list = matches.filter((d) => d.restaurant_id === r.id);
      return list.length
        ? [
            {
              ...r,
              price: list[0].price,
              dishes: list.map((d) => d.name).join(" "),
              image: list[0].image,
              dish_categories: list.map((d) => d.image).join(","),
            },
          ]
        : [];
    })
    .filter(
      (r) =>
        (!saved || favorites.some((f) => f.restaurant_id === r.id)) &&
        (!category ||
          (veg ? types(r).includes(category) : r.image === category)) &&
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
          {filtered ? (
            <h1>Find your favourites</h1>
          ) : veg ? (
            <section className="veg-intro">
              <Leaf size={27} />
              <div>
                <h1>Vegetarian picks</h1>
                <p>
                  Showing available dishes marked vegetarian by each restaurant.
                </p>
              </div>
            </section>
          ) : (
            <Hero />
          )}
          {(!veg || allowed.size > 0) && (
            <Categories
              key={String(veg)}
              allowed={allowed}
              filter={category}
              choose={(x) => {
                setCategory(x);
                anchor.current?.scrollIntoView({
                  behavior: "smooth",
                  block: "nearest",
                });
              }}
            />
          )}
        </>
      )}
      <div className="explore-row">
        <Filters />
        <div className="tools">
          <Dining />
          <Meal />
          <Specials />
          <BasketLink />
        </div>
      </div>
      {!filtered && !veg && !saved && !search && !category && <Ads />}
      {!saved && !search && !category && <MorePicks rows={matches} />}
      {!filtered && !saved && !search && !category && <Collections />}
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
                  if (!saved) setVeg(false);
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
    { cart, count, veg, healthy, pack } = useApp(),
    q = useApi("/restaurants/" + id + (veg ? "?veg=true" : ""), 15000),
    r = q.data,
    [tab, setTab] = useState("Menu");
  const [params] = useSearchParams();
  const target = params.get("dish"),
    pickup = params.get("pickup");
  const cartUrl =
    pickup && cart[0]?.restaurant_id === id
      ? "/cart?pickup=" + encodeURIComponent(pickup)
      : "/cart";
  const menu =
    r?.menu.filter(
      (x) =>
        eligible(x, healthy, pack) &&
        (!veg || (x.veg === true && x.available === true)),
    ) || [];
  if (target)
    menu.sort((a, b) => Number(b.id === target) - Number(a.id === target));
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
              {r.image && (
                <div className="cover">
                  <Food id={r.image} />
                  <Fav id={r.id} />
                </div>
              )}
            </div>
            <Info r={r} />
            <Filters />
            <div className="tools menu-tools">
              <StartGroup id={id} />
              <BasketLink />
            </div>
            {pickup && (
              <p className="collection-notice">
                Quick pickup · Add your dishes and use View cart to confirm the
                time. Your slot is reserved when you place the order.
              </p>
            )}
            {target &&
              params.has("lunch") &&
              !menu.some(
                (d) => d.id === target && d.available && d.price < 150,
              ) && (
                <p className="collection-notice">
                  This dish is no longer available under ₹150. Check the current
                  menu below.
                </p>
              )}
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
              {tab === "Menu" && veg && (
                <span className="veg-caption">
                  <Leaf size={15} />
                  Vegetarian only
                </span>
              )}
            </div>
            {tab === "Menu" ? (
              menu.length ? (
                menu.map((x) => (
                  <div
                    className={
                      "dish" +
                      (x.id === target && x.available ? " featured-dish" : "")
                    }
                    key={x.id}
                  >
                    <div>
                      <span className={x.veg ? "veg" : "nonveg"}>
                        {x.veg ? "Veg" : "Non-veg"}
                      </span>
                      <h3>{x.name}</h3>
                      <b>{money(x.price)}</b>
                      <p>{x.description}</p>
                      <Facts x={x} />
                      {r.is_open && x.available && <Combine item={x.id} />}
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
                  title={
                    veg
                      ? "No vegetarian dishes available"
                      : "No items available"
                  }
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
              <Link className="primary cartbar" to={cartUrl}>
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
function Bill({
  discount = 0,
  subtotal,
  tax,
  delivery_fee,
  total,
  fulfillment,
}) {
  return (
    <div className="bill">
      <h3>Bill details</h3>
      <div>
        Item total<b>{money(subtotal + discount)}</b>
      </div>
      {discount > 0 && (
        <div>
          Discount<b>−{money(discount)}</b>
        </div>
      )}
      <div>
        {fulfillment === "PICKUP" ? "Restaurant pickup" : "Delivery fee"}
        <b>{delivery_fee ? money(delivery_fee) : "Free"}</b>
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
  const { cart, user, place, setModal, run, busy, catalog } = useApp(),
    nav = useNavigate();
  const [params] = useSearchParams();
  const [pickup, change] = useState(params.has("pickup")),
    [slot, choose] = useState(params.get("pickup") || "");
  const q = useApi(
    "/restaurants/" + cart[0]?.restaurant_id + "/pickup-slots",
    10000,
    cart.length > 0 && pickup,
  );
  const [scheduled, schedule] = useState(false),
    [deliverySlot, selectDelivery] = useState("");
  const deliveryQuery = useApi(
    "/restaurants/" + cart[0]?.restaurant_id + "/delivery-slots",
    10000,
    cart.length > 0 && !pickup && scheduled,
  );
  const [gift, setGift] = useState(null);
  const discount = useDiscount(cart, pickup);
  if (!cart.length)
    return (
      <Empty
        title="Your cart is empty"
        detail="Add a dish from a restaurant to get started."
      />
    );
  const sub = cart.reduce((a, x) => a + x.price * x.quantity, 0),
    tax = Math.round(sub * 5) / 100,
    fee = pickup || sub >= 499 ? 0 : 35;
  async function checkout() {
    run(async () => {
      const body = {
        ...(!pickup && gift ? { gift } : {}),
        ...discount.request,
        restaurant_id: cart[0].restaurant_id,
        items: cart.map(({ item_id, quantity }) => ({ item_id, quantity })),
        ...(pickup ? { pickup_slot_id: slot } : { delivery_address: place }),
        ...(!pickup && scheduled ? { delivery_slot_id: deliverySlot } : {}),
      };
      const key = "checkout:" + user.id + JSON.stringify(body);
      const token = sessionStorage.getItem(key) || crypto.randomUUID();
      sessionStorage.setItem(key, token);
      const { data } = await api
        .post("/orders", body, {
          headers: { "Idempotency-Key": token },
        })
        .catch((e) => {
          if (pickup) q.refetch();
          else if (scheduled) deliveryQuery.refetch();
          throw e;
        });
      localStorage.lastKitchen = data.restaurant_id;
      sessionStorage.removeItem(key);
      nav("/orders/" + data.id);
    });
  }
  return (
    <>
      <Back
        to={
          "/restaurants/" +
          cart[0].restaurant_id +
          (pickup && slot ? "?pickup=" + encodeURIComponent(slot) : "")
        }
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
          <PickupChoice
            address={
              catalog.data?.find((r) => r.id === cart[0].restaurant_id)?.address
            }
            pickup={pickup}
            change={change}
            slot={slot}
            choose={choose}
            q={q}
          >
            <div>
              <div className="between">
                <h3>Deliver to</h3>
                <button className="textbtn" onClick={() => setModal("place")}>
                  Change
                </button>
              </div>
              <p>{place.address}, Bengaluru</p>
            </div>
            <DeliveryTime
              q={deliveryQuery}
              scheduled={scheduled}
              schedule={schedule}
              slot={deliverySlot}
              select={selectDelivery}
            />
            <GiftFields value={gift} set={setGift} />
          </PickupChoice>
        </div>
        <div className="panel stack">
          <Offers
            model={discount}
            restaurant={cart[0].restaurant_id}
            fee={fee}
          />
          <Bill
            fulfillment={pickup ? "PICKUP" : "DELIVERY"}
            subtotal={sub}
            tax={tax}
            delivery_fee={fee}
            total={sub + fee + tax}
            {...(discount.price || {})}
          />
          <button
            disabled={
              busy ||
              (!pickup && gift && !gift.recipient.trim()) ||
              discount.blocked ||
              (pickup &&
                !q.data?.some((s) => s.id === slot && s.remaining > 0)) ||
              (!pickup &&
                scheduled &&
                (deliveryQuery.isError ||
                  !deliveryQuery.data?.some(
                    (s) => s.id === deliverySlot && s.remaining > 0,
                  )))
            }
            className="primary"
            onClick={checkout}
          >
            Place order <ArrowRight size={17} />
          </button>
          <p className="small">
            Choose a test card on the next screen. No real money moves.
          </p>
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
            <article className="panel order-row" key={o.id}>
              <Link className="order-open" to={"/orders/" + o.id}>
                <Food id={o.image} />
                <div className="flex-1">
                  <h3>{o.restaurant}</h3>
                  <p>
                    {new Date(o.created_at).toLocaleString()} · {money(o.total)}
                  </p>
                  {o.pickup_time && <p>Pickup · {formatTime(o.pickup_time)}</p>}
                  <WindowLabel order={o} />
                </div>
                <OrderTag o={o} />
                <ChevronRight size={19} />
              </Link>
              <div className="order-actions">
                <OrderAgain order={o} />
                <Link className="textbtn" to={"/orders/" + o.id + "?help=1"}>
                  Get help
                </Link>
              </div>
            </article>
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
      update((v) => [
        ...v,
        { q, a: r.data.answer, issue: r.data.suggested_issue },
      ]);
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
      <OrderTickets id={id} initial={log.at(-1)?.issue} />
    </div>
  );
}
function TestPayment({ order }) {
  const { busy, run, config, notify } = useApp();
  const [card, setCard] = useState("SUCCESS");
  const failed = order.payment_status === "FAILED",
    pending = order.payment_status === "PROCESSING";
  function pay() {
    run(async () => {
      const { data } = await api.post("/payments/test/" + order.id, { card });
      notify(
        data.payment_status === "SUCCEEDED"
          ? "Test payment confirmed"
          : data.payment_status === "FAILED"
            ? "Test card declined"
            : "Payment processing",
      );
    });
  }
  return (
    <section className="panel stack">
      <div className="between">
        <h2>Test payment</h2>
        <span className="sandbox">
          {config?.payment_mode === "STRIPE_TEST"
            ? "Stripe test mode"
            : "Local simulator"}
        </span>
      </div>
      <p>No real money will be charged.</p>
      {failed && (
        <div role="alert" className="failure">
          Payment failed. Choose the approved test card and retry this order.
        </div>
      )}
      {!pending && (
        <label className="field">
          Test card
          <select value={card} onChange={(e) => setCard(e.target.value)}>
            <option value="SUCCESS">Approved · Visa 4242</option>
            <option value="DECLINE">Declined · Visa 0002</option>
          </select>
        </label>
      )}
      <button disabled={busy} className="primary" onClick={pay}>
        <ShieldCheck size={18} />
        {pending
          ? "Check payment"
          : (failed ? "Retry " : "Pay ") + money(order.total)}
      </button>
    </section>
  );
}
export function Order() {
  const { id } = useParams(),
    q = useApi("/orders/" + id, (query) =>
      query.state.data?.refund_status === "PENDING" ? 1500 : false,
    ),
    { run, busy } = useApp(),
    live = useStream(id),
    o = q.data;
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
              <OrderTag o={o} />
            </div>
            <p>Order #{o.id.slice(0, 8)}</p>
            <Gift order={o} />
            {o.batch_id && (
              <Link className="textbtn" to={"/combined/" + o.batch_id}>
                View combined checkout
              </Link>
            )}
            <WindowLabel order={o} details />
            <div className="columns">
              <div className="stack">
                {!done &&
                ["PENDING", "FAILED", "PROCESSING"].includes(
                  o.payment_status,
                ) ? (
                  <TestPayment order={o} />
                ) : o.dispatch_waiting && !done ? (
                  <section className="panel stack">
                    <h2>
                      {o.status === "READY"
                        ? "Ready for scheduled dispatch"
                        : o.status === "ACCEPTED"
                          ? "Restaurant confirmed"
                          : "Waiting for restaurant confirmation"}
                    </h2>
                    <p>
                      Live tracking will appear here when rider matching begins.
                      You can cancel before then.
                    </p>
                  </section>
                ) : o.pickup_time && !done ? (
                  <PickupDetails o={o} />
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
                      {orderStage(o, h.status)}
                      <small>{new Date(h.at).toLocaleTimeString()}</small>
                    </div>
                  ))}
                  {(o.status === "PLACED" || o.dispatch_waiting) && (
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
                <Help key={id} id={id} />
              </div>
              <div className="panel">
                <h3>Order details</h3>
                {o.pickup_time && (
                  <p className="pickup-time">
                    Pickup · {formatTime(o.pickup_time)}
                  </p>
                )}
                <p>{o.address}</p>
                <Items o={o} />
                <hr />
                <Bill {...o} />
                <div className="between mt-4">
                  Payment
                  <Tag status={o.payment_status} />
                </div>
                <div
                  className="between mt-3"
                  data-testid="refund-status"
                  aria-live="polite"
                >
                  Refund
                  {o.refund_status === "NONE" ? (
                    <span className="small muted">No refund</span>
                  ) : (
                    <Tag status={o.refund_status} />
                  )}
                </div>
                {o.refund_status !== "NONE" && (
                  <p className="small mt-3">
                    {o.refund_status === "SUCCEEDED"
                      ? "Full refund of " + money(o.total) + " completed."
                      : o.refund_status === "FAILED"
                        ? "Refund failed. Contact support for help."
                        : "Processing your full refund of " +
                          money(o.total) +
                          "."}
                  </p>
                )}
              </div>
            </div>
          </>
        )}
      </Status>
    </>
  );
}
