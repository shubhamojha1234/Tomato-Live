import React, { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { LifeBuoy } from "lucide-react";
import {
  api,
  useApi,
  useApp,
  Modal,
  Status,
  Tag,
  message,
  title,
  money,
} from "./base";

const issues = {
  LATE_ORDER: "Late order",
  MISSING_ITEM: "Missing item",
  WRONG_ITEM: "Wrong item",
  PAYMENT_ISSUE: "Payment issue",
};

function TicketForm({ ticket, order, close, initial }) {
  const { run, busy } = useApp();
  const [error, setError] = useState("");
  async function submit(e) {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.currentTarget));
    const path = ticket
      ? "/admin/tickets/" + ticket.id + "/resolve"
      : "/orders/" + order + "/tickets";
    setError("");
    const ok = await run(
      async () => {
        try {
          await api.post(path, data);
        } catch (e) {
          setError(message(e));
          throw e;
        }
      },
      ticket ? "Ticket resolved" : "Support ticket opened",
    );
    if (ok) close();
  }
  return (
    <Modal title={ticket ? "Resolve ticket" : "Get help"} close={close}>
      <form className="stack" onSubmit={submit}>
        {ticket ? (
          <div className="ticket-copy">
            <b>
              {issues[ticket.category]} · #{ticket.order_id.slice(0, 8)}
            </b>
            <p>{ticket.description}</p>
          </div>
        ) : (
          <>
            <p>
              Order #{order.slice(0, 8)} · Our support team will respond on this
              page.
            </p>
            <label className="field">
              Issue type
              <select name="category" defaultValue={initial || ""} required>
                <option value="" disabled>
                  Select an issue
                </option>
                {Object.entries(issues).map(([key, label]) => (
                  <option key={key} value={key}>
                    {label}
                  </option>
                ))}
              </select>
            </label>
          </>
        )}
        <label className="field">
          {ticket ? "Resolution for the customer" : "What happened?"}
          <textarea
            name={ticket ? "resolution" : "description"}
            rows={4}
            required
            maxLength={1000}
            placeholder={
              ticket
                ? "Explain how the issue was resolved"
                : "Include any relevant items or details."
            }
          />
        </label>
        <p className="small">
          Keep card numbers, passwords and verification codes private.
        </p>
        {error && (
          <div className="failure" role="alert">
            {error}
          </div>
        )}
        <button className="primary" disabled={busy}>
          {ticket ? "Send resolution" : "Submit ticket"}
        </button>
      </form>
    </Modal>
  );
}

function Conversation({ t, agent }) {
  const { user, run, busy } = useApp(),
    [open, set] = useState(false);
  const path = "/tickets/" + t.id + "/messages",
    active = t.status === "OPEN";
  const q = useApi(path, active ? 2500 : false, open),
    mine = user.id === t.agent_id;
  const send = (action, message) =>
    run(() => api.post(path, { action, message }));
  return (
    <div className="stack mt-3">
      {t.escalated && <b className="red">Escalated</b>}
      {active && (
        <small>
          {t.agent_id ? "Agent handling this case" : "Waiting for an agent"}
        </small>
      )}
      <button className="textbtn" onClick={() => set(!open)}>
        {open
          ? "Hide conversation"
          : active
            ? "Chat with support"
            : "Conversation history"}
      </button>
      {open && (
        <>
          <p className="small">
            Case opened · {new Date(t.created_at).toLocaleString()}
          </p>
          <Status q={q}>
            {q.data?.map((m) => (
              <div key={m.id} className={"chat-line " + m.role}>
                <small>
                  {m.role === "ADMIN" ? "Agent" : m.name} ·{" "}
                  {new Date(m.sent_at).toLocaleString()}
                </small>
                <p>
                  {m.kind === "RESOLVED" ? "Resolved · " : ""}
                  {m.message}
                </p>
              </div>
            ))}
          </Status>
          {active && (
            <>
              {agent && !mine ? (
                <button
                  className="pill"
                  disabled={busy}
                  onClick={() => send("TAKEOVER")}
                >
                  Take over
                </button>
              ) : (
                <form
                  className="stack"
                  onSubmit={async (e) => {
                    e.preventDefault();
                    const form = e.target;
                    if (await send("MESSAGE", form.elements.text.value))
                      form.reset();
                  }}
                >
                  <textarea
                    name="text"
                    required
                    maxLength={1000}
                    aria-label="Case message"
                    placeholder={
                      agent ? "Reply to customer" : "Message the support team"
                    }
                  />
                  <button className="primary" disabled={busy}>
                    Send message
                  </button>
                </form>
              )}
              {!t.escalated && (
                <button
                  className="textbtn"
                  disabled={busy}
                  onClick={() => send("ESCALATE")}
                >
                  Escalate case
                </button>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}
function TicketSummary({ t, resolve }) {
  return (
    <article className="ticket-copy">
      <div className="between">
        <b>{issues[t.category]}</b>
        <Tag status={t.status} />
      </div>
      {resolve && (
        <>
          <p>
            #{t.order_id.slice(0, 8)} · {t.restaurant} · {money(t.total)}
          </p>
          <small>
            {title(t.order_status)} · Payment {title(t.payment_status)}
            {t.refund_status !== "NONE" &&
              " · Refund " + title(t.refund_status)}
          </small>
        </>
      )}
      <p className="issue">{t.description}</p>
      <small>
        #{t.id.slice(0, 8)} · {new Date(t.created_at).toLocaleString()}
      </small>
      <Conversation agent={!!resolve} t={t} />
      {t.resolution ? (
        <div className="answer">
          <b>Support reply</b>
          <p>{t.resolution}</p>
        </div>
      ) : (
        resolve && (
          <div className="mt-3">
            <button className="pill" onClick={() => resolve(t)}>
              Resolve ticket
            </button>
          </div>
        )
      )}
    </article>
  );
}

export function OrderTickets({ id, initial }) {
  const [params, setParams] = useSearchParams();
  const q = useApi("/orders/" + id + "/tickets", (q) =>
    q.state.data?.some((t) => t.status === "OPEN") ? 4000 : false,
  );
  function toggle(on) {
    const next = new URLSearchParams(params);
    if (on) next.set("help", "1");
    else next.delete("help");
    setParams(next, { replace: true, preventScrollReset: true });
  }
  return (
    <section className="tickets">
      <div className="between">
        <h3>Your tickets</h3>
        <button className="pill" onClick={() => toggle(true)}>
          <LifeBuoy size={16} />
          Get help
        </button>
      </div>
      <Status q={q}>
        {q.data?.length ? (
          q.data.map((t) => <TicketSummary key={t.id} t={t} />)
        ) : (
          <p className="small mt-2">Report an issue to the support team.</p>
        )}
      </Status>
      {params.has("help") && (
        <TicketForm order={id} initial={initial} close={() => toggle(false)} />
      )}
    </section>
  );
}

export function SupportInbox() {
  const [status, setStatus] = useState("OPEN"),
    [page, setPage] = useState(0),
    [ticket, resolve] = useState();
  const q = useApi("/admin/tickets?status=" + status + "&page=" + page, 5000);
  return (
    <section className="panel my-6">
      <h2>Support tickets</h2>
      <div className="tabs">
        {["OPEN", "RESOLVED"].map((s) => (
          <button
            key={s}
            className={s === status ? "on" : ""}
            onClick={() => {
              setStatus(s);
              setPage(0);
            }}
          >
            {title(s)}
          </button>
        ))}
      </div>
      <Status q={q}>
        {q.data?.length ? (
          <div className="board">
            {q.data.map((t) => (
              <TicketSummary key={t.id} t={t} resolve={resolve} />
            ))}
          </div>
        ) : (
          <p>No {status.toLowerCase()} tickets on this page.</p>
        )}
        <div className="flex gap-2">
          {page > 0 && (
            <button className="pill" onClick={() => setPage(page - 1)}>
              Previous
            </button>
          )}
          {q.data?.length === 25 && (
            <button className="pill" onClick={() => setPage(page + 1)}>
              Next page
            </button>
          )}
        </div>
      </Status>
      {ticket && <TicketForm ticket={ticket} close={() => resolve(null)} />}
    </section>
  );
}
