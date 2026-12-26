import React, { useEffect, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import {
  ArrowUp,
  Bike,
  CalendarDays,
  CheckCircle2,
  ChevronRight,
  Headphones,
  MapPin,
  MessageCircleMore,
  Mic,
  Square,
  Minus,
  Plus,
  RotateCcw,
  ShoppingBag,
  Sparkles,
  Utensils,
  X,
} from "lucide-react";
import { Food, useApp, useApi, money, session, title } from "./base";
import { orderStage, formatTime } from "./pickup";
import { AskFlow, labels } from "./askFlow";
import { replyError, safeAnswer, unavailable } from "./askErrors";
import { sensitive } from "./askCustomer";
import { useDictation } from "./askVoice";
import "./ask.css";

const prompts = [
  [Utensils, "Find a veg meal under ₹300"],
  [CalendarDays, "Book a table for four"],
  [Bike, "Track my order"],
  [Headphones, "Report a missing item"],
];

function Welcome({ send, model }) {
  const { user, place } = useApp();
  return (
    <div className="ask-intro">
      <div className="ask-greeting">
        <b>
          <Sparkles size={16} /> Hi, {user.name.split(" ")[0]}
        </b>
        <h2>
          What can I help
          <br />
          you with?
        </h2>
        <span>
          <MapPin size={14} />
          {place.address}
        </span>
      </div>
      {prompts.map(([Icon, p]) => (
        <button key={p} onClick={() => send(p)}>
          <Icon size={19} />
          {p}
          <ChevronRight size={17} />
        </button>
      ))}
      <small>
        {model
          ? "AI can help identify the topic."
          : "Local demo understands common English requests."}{" "}
        I check Tomato’s records and ask before submitting changes.
      </small>
    </div>
  );
}

function Items({ items, edit }) {
  return items.map((i) => (
    <div key={i.item_id} className="ask-item">
      {i.image && <Food id={i.image} />}
      <div>
        <strong>{i.name}</strong>
        <small>
          {i.quantity} × {money(i.price)}
        </small>
      </div>
      {edit && (
        <div className="ask-qty">
          <button aria-label={"Decrease " + i.name} onClick={() => edit(i, -1)}>
            <Minus size={13} />
          </button>
          {i.quantity}
          <button aria-label={"Increase " + i.name} onClick={() => edit(i, 1)}>
            <Plus size={13} />
          </button>
        </div>
      )}
      <b>{money(i.price * i.quantity)}</b>
    </div>
  ));
}

function Review({ card, edit, run, flow, location }) {
  const { action, details: d } = card;
  const { slot, price } = d;
  return (
    <div className="ask-box ask-review">
      <b className="ask-eyebrow">
        {
          {
            NAME: "Review display name",
            ADDRESS: "Review delivery address",
            CHECKOUT: "Test checkout",
            BOOK: "Review reservation",
            CANCEL_TABLE: "Cancel reservation?",
            CANCEL_ORDER: "Cancel order?",
            TICKET: "Review support ticket",
          }[action]
        }
      </b>
      {action === "NAME" && (
        <>
          <div className="ask-facts">
            <div>
              <span>Current name</span>
              <b>{d.before}</b>
            </div>
            <div>
              <span>New name</span>
              <b>{d.after}</b>
            </div>
          </div>
          <small>Email and sign-in details stay the same.</small>
        </>
      )}
      {action === "ADDRESS" && (
        <>
          <div className="ask-facts">
            <div>
              <span>Current</span>
              <b>{d.before.address || "None saved"}</b>
            </div>
            {d.before.address && (
              <small>
                Current pin · {d.before.lat}, {d.before.lng}
              </small>
            )}
            <div>
              <span>New</span>
              <b>{d.after.address}</b>
            </div>
            <small>
              New pin · {d.after.dropoff.lat}, {d.after.dropoff.lng}
            </small>
          </div>
          <small>
            This replaces the saved delivery address. Existing orders aren’t
            changed.
          </small>
        </>
      )}
      {price && (
        <>
          <h3>{d.items[0].restaurant}</h3>
          <Items items={d.items} edit={edit} />
          <dl>
            {[
              ["Subtotal", price.subtotal + price.discount],
              ...(d.coupon ? [[d.coupon, -price.discount]] : []),
              ["Delivery", price.delivery_fee],
              ["Tax", price.tax],
              ["Total", price.total],
            ].map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{money(v)}</dd>
              </div>
            ))}
          </dl>
          <button className="ask-place" onClick={location}>
            <MapPin size={16} />
            <span>Deliver now · {d.destination.address}</span>
            <ChevronRight size={15} />
          </button>
          <small>Test card only. No real money will move.</small>
        </>
      )}
      {slot && (
        <>
          <h3>{slot.restaurant}</h3>
          <span>{slot.address}</span>
          <strong>{formatTime(slot.starts_at)}</strong>
          <span>Party of {d.party} · 1 hour</span>
          {slot.deal && <b>{slot.deal}</b>}
          {action === "BOOK" ? (
            <small>
              {slot.remaining} seats currently available · No payment
            </small>
          ) : (
            <>
              <small>Reservation {slot.id}</small>
              <p>
                This releases your seats immediately. Your table may be booked
                by someone else.
              </p>
            </>
          )}
        </>
      )}
      {d.restaurant && (
        <>
          <h3>{d.restaurant}</h3>
          <small>Order {d.id}</small>
          <span>
            {orderStage(d, d.status)} · {money(d.total)} ·{" "}
            {title(d.fulfillment)}
          </span>
          <Items items={d.items} />
          {d.report ? (
            <>
              <b>{title(d.report.category)}</b>
              <p>{d.report.description}</p>
              <small>
                This sends the report to support. It doesn’t change the order or
                issue a refund.
              </small>
            </>
          ) : (
            <p>
              This stops the order permanently
              {d.fulfillment !== "DELIVERY"
                ? " and releases its slot"
                : ""}.{" "}
              {d.payment_status === "SUCCEEDED"
                ? "A test refund of " + money(d.total) + " will be requested."
                : "No successful payment to refund."}
            </p>
          )}
        </>
      )}
      <button
        className="primary"
        onClick={() => run(labels[action], () => flow.confirm(card))}
      >
        {labels[action]}
      </button>
      <button
        className="ask-subtle"
        onClick={() => run("Dismiss review", () => flow.say("never mind"))}
      >
        Dismiss
      </button>
    </div>
  );
}

function Result({ answer, flow, run, go, location }) {
  const { picks, options, card, receipt, orderId, tracking: o } = answer;
  const edit = (i, n) =>
    run((n > 0 ? "Add one " : "Remove one ") + i.name, () =>
      flow.edit(i, i.quantity + n),
    );
  return (
    <>
      {answer.facts?.length > 0 && (
        <div className="ask-box ask-facts">
          {answer.facts.map(([key, value], i) => (
            <div key={i}>
              <span>{key}</span>
              <b>{value}</b>
            </div>
          ))}
        </div>
      )}
      {picks?.map((p, index) => (
        <button
          className="ask-pick"
          key={p.id}
          onClick={() =>
            run("Add " + p.quantity + " × " + p.name, () => flow.add(p))
          }
        >
          <Food id={p.image} />
          <span>
            <strong>
              {index + 1}. {p.quantity > 1 ? p.quantity + " × " : ""}
              {p.name}
            </strong>
            <small>
              {p.restaurant} ·{" "}
              {p.distance_km != null
                ? p.distance_km.toFixed(1) + " km"
                : p.address.split(",")[0]}
            </small>
            <small>
              {p.veg ? "Veg · " : ""}
              {money(p.price)} each
            </small>
            <b>{money(p.total)} delivered</b>
          </span>
          <span className="ask-add">
            <Plus size={15} />
            Add
          </span>
        </button>
      ))}
      {options?.map((op, i) => (
        <button
          className="ask-option"
          key={i}
          onClick={() =>
            op.screen
              ? go(op.screen)
              : run([op.name, op.detail].filter(Boolean).join(" · "), op.run)
          }
        >
          <span>
            <strong>{op.name}</strong>
            {op.detail && <small>{op.detail}</small>}
          </span>
          <ChevronRight size={17} />
        </button>
      ))}
      {answer.edit?.length > 0 && (
        <div className="ask-box">
          <Items items={answer.edit} edit={edit} />
        </div>
      )}
      {answer.location && (
        <button className="ask-option" onClick={location}>
          Choose location
        </button>
      )}
      {card && <Review {...{ card, edit, run, flow, location }} />}
      {receipt && (
        <div className="ask-box ask-receipt">
          <b>
            <CheckCircle2 size={17} />
            {receipt.action === "TICKET"
              ? "Ticket"
              : receipt.action === "BOOK" || receipt.action === "CANCEL_TABLE"
                ? "Reservation"
                : "Order"}{" "}
            ID
          </b>
          <span>{receipt.id}</span>
          {receipt.payment_status && (
            <strong>Test payment · {title(receipt.payment_status)}</strong>
          )}
          {receipt.payment_status && receipt.payment_status !== "SUCCEEDED" && (
            <small>Open the order to check or retry the payment.</small>
          )}
        </div>
      )}
      {o && (
        <div className="ask-box">
          <b className="ask-eyebrow">
            {orderStage(o, o.status)} · #{o.id.slice(0, 8)}
          </b>
          <h3>{o.restaurant}</h3>
          <small>
            {formatTime(o.created_at)} · {title(o.fulfillment)}
          </small>
          <Items items={o.items} />
          <b>
            {money(o.total)} · Payment {title(o.payment_status)}
          </b>
          {o.rider_name && <span>Rider · {o.rider_name}</span>}
          {o.delivery_start && (
            <span>Delivery · {formatTime(o.delivery_start)}</span>
          )}
          {o.pickup_time && <span>Pickup · {formatTime(o.pickup_time)}</span>}
          {o.eta_minutes > 0 && <span>ETA · {o.eta_minutes} min</span>}
          {o.refund_status !== "NONE" && (
            <span>Refund · {title(o.refund_status)}</span>
          )}
          <div className="ask-links">
            <button
              onClick={() =>
                run("Refresh status", () => flow.orderDetails(o.id))
              }
            >
              Refresh
            </button>
            <button
              onClick={() =>
                run("Get help", () => flow.orderDetails(o.id, "issue"))
              }
            >
              Get help
            </button>
            {answer.canCancel && (
              <button
                onClick={() =>
                  run("Cancel order", () => flow.orderDetails(o.id, "cancel"))
                }
              >
                Cancel order
              </button>
            )}
          </div>
        </div>
      )}
      {orderId && (
        <button className="ask-option" onClick={() => go("/orders/" + orderId)}>
          Open order <ChevronRight size={17} />
        </button>
      )}
    </>
  );
}

class AnswerBoundary extends React.Component {
  state = { bad: false };
  static getDerivedStateFromError() {
    return { bad: true };
  }
  render() {
    return this.state.bad ? (
      <p role="alert">{unavailable}</p>
    ) : (
      this.props.children
    );
  }
}

function Chat({ open, close }) {
  const modal = useRef(),
    scroll = useRef(),
    latest = useRef(),
    locked = useRef(false),
    sequence = useRef(0),
    queue = useRef([]);
  const [flow] = useState(() => new AskFlow());
  const app = useApp(),
    nav = useNavigate(),
    { pathname } = useLocation();
  const config = useApi("/ask/context", false, open).data;
  flow.context = {
    model: config?.model === true,
    syncProfile: app.syncProfile,
    pack: app.pack,
    setFilter: (key, value) =>
      key === "veg" ? app.setVeg(value) : app.setHealthy(value),
    place: app.place,
    healthy: app.healthy,
    veg: app.veg,
    pathId: pathname.match(/^\/orders\/([^/]+)/)?.[1],
  };
  const [history, setHistory] = useState([]),
    [input, setInput] = useState(""),
    [waiting, wait] = useState(false);
  const voice = useDictation(open, setInput);
  const answer = history.at(-1)?.answer;
  useEffect(() => {
    const d = modal.current;
    if (!open) return;
    d.showModal();
    const old = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      d.close();
      document.body.style.overflow = old;
    };
  }, [open]);
  useEffect(() => {
    if (!open) return;
    const area = scroll.current;
    if (latest.current) area.scrollTop = latest.current.offsetTop - 12;
    else area.scrollTop = 0;
  }, [history, open]);
  // Serialize typed follow-ups so each one sees the preceding turn's context.
  // Never enqueue a second click on a card that is being submitted.
  async function run(text, fn, typed = false) {
    if (locked.current && !typed) return;
    const id = ++sequence.current;
    queue.current.push({ id, fn });
    setHistory((h) => [
      ...h.map(({ id, text, reply }) => ({ id, text, reply })).slice(-29),
      { id, text },
    ]);
    if (locked.current) return;
    locked.current = true;
    wait(true);
    try {
      while (queue.current.length) {
        const job = queue.current[0];
        let result;
        try {
          if (session()?.id !== app.user.id) throw new Error("Account changed");
          result = safeAnswer(await job.fn());
        } catch (error) {
          result = { text: replyError(error) };
        }
        queue.current.shift();
        const final = queue.current.length === 0;
        setHistory((h) =>
          h.map((turn) =>
            turn.id === job.id
              ? {
                  ...turn,
                  reply: result.text,
                  answer: final ? result : undefined,
                }
              : turn,
          ),
        );
      }
    } finally {
      locked.current = false;
      wait(false);
    }
  }
  function send(text) {
    const clean = text.trim();
    if (!clean) return;
    setInput("");
    voice.clear();
    run(
      sensitive(clean) ? "Secure account or payment request" : clean,
      () => flow.say(clean),
      true,
    );
  }
  function location() {
    close();
    app.setModal("place");
  }
  function go(path) {
    close();
    if (path === "profile" || path === "place") app.setModal(path);
    else nav(path);
  }
  if (!open) return null;
  return (
    <dialog
      aria-label="Ask Tomato"
      className="ask-dialog"
      ref={modal}
      onCancel={close}
      onClick={(e) => {
        if (e.target === modal.current) close();
      }}
    >
      <div className="ask-panel">
        <div className="ask-head">
          <img src="/tomato.svg" alt="" />
          <div>
            <h2>Ask Tomato</h2>
            <small>
              {config?.model ? "AI-assisted routing" : "Local demo"} · Test
              payments
            </small>
          </div>
          <button
            aria-label="New chat"
            disabled={waiting}
            onClick={() => {
              voice.clear();
              flow.reset();
              setHistory([]);
              setInput("");
            }}
          >
            <RotateCcw size={17} />
          </button>
          <button aria-label="Close Ask Tomato" onClick={close}>
            <X size={21} />
          </button>
        </div>
        <div className="ask-feed" ref={scroll} aria-live="polite">
          {!history.length ? (
            <Welcome send={send} model={config?.model} />
          ) : (
            history.map(({ id, text, reply }, i) => (
              <div
                className="ask-turn"
                key={id}
                ref={i === history.length - 1 ? latest : null}
              >
                <div className="ask-user">{text}</div>
                <div className="ask-reply">
                  <img src="/tomato.svg" alt="" />
                  <span>{reply || "Checking…"}</span>
                </div>
              </div>
            ))
          )}
          {answer && (
            <AnswerBoundary key={history.at(-1).id}>
              <Result {...{ answer, flow, run, go, location }} />
            </AnswerBoundary>
          )}
        </div>
        <div className="ask-footer">
          <div className="ask-links">
            <button disabled={waiting} onClick={() => send("My cart")}>
              <ShoppingBag size={13} /> Cart{app.count ? " · " + app.count : ""}
            </button>
            <button disabled={waiting} onClick={() => send("My reservations")}>
              Reservations
            </button>
            <button disabled={waiting} onClick={() => send("My orders")}>
              Orders
            </button>
          </div>
          {voice.hint && (
            <small role="status" className="ask-voice-hint">
              {voice.hint}
            </small>
          )}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              send(input);
            }}
          >
            <input
              aria-label="Message Ask Tomato"
              placeholder="Ask about meals, tables, orders…"
              maxLength="300"
              value={input}
              onChange={(e) => setInput(e.target.value)}
              autoComplete="off"
            />
            {voice.available && (
              <button
                type="button"
                className="ask-mic"
                title="Dictate with browser speech recognition. Your browser may send audio to its provider."
                aria-label={voice.listening ? "Stop listening" : "Voice input"}
                aria-pressed={voice.listening}
                onClick={voice.toggle}
              >
                {voice.listening ? <Square size={15} /> : <Mic size={18} />}
              </button>
            )}
            <button aria-label="Send message" disabled={!input.trim()}>
              <ArrowUp size={20} />
            </button>
          </form>
        </div>
      </div>
    </dialog>
  );
}

export default function AskTomato() {
  const [open, toggle] = useState(false);
  return (
    <>
      <button
        className="ask-launch"
        aria-haspopup="dialog"
        onClick={() => toggle(true)}
      >
        <MessageCircleMore size={22} />
        Ask Tomato
      </button>
      <Chat open={open} close={() => toggle(false)} />
    </>
  );
}
