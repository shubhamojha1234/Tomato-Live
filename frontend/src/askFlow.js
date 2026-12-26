import {
  profile,
  addresses,
  addressFollowup,
  preferences,
  changeName,
  offers,
  ticketSummary,
  clarify,
  unsupported,
  sensitive,
  secure,
  route,
} from "./askCustomer";
import { repair } from "./askLanguage";
import { api, cache, money, title } from "./base";
import {
  category,
  findShop,
  localDay,
  localTime,
  mealQuery,
  normalize,
  selection,
  tableQuery,
} from "./askLanguage";
import { formatTime, orderStage } from "./pickup";

const get = async (path) => (await api.get(path)).data;
const post = async (path, body) => (await api.post(path, body)).data;
const uuid =
  /\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/i;
const ref = (id) => "#" + id.slice(0, 8);
const line = (i) => i.quantity + " × " + i.name;
const choices = (text, options) => ({ text, options });
const option = (name, detail, run) => ({ name, detail, run });
const eligible = (o) =>
  o.payment_status !== "PROCESSING" &&
  (o.status === "PLACED" ||
    (o.dispatch_waiting && ["ACCEPTED", "READY"].includes(o.status)));
import { replyError as errors } from "./askErrors";
export const labels = {
  NAME: "Confirm name change",
  ADDRESS: "Confirm address change",
  CHECKOUT: "Place order & pay in test mode",
  BOOK: "Confirm reservation",
  CANCEL_ORDER: "Confirm order cancellation",
  CANCEL_TABLE: "Confirm reservation cancellation",
  TICKET: "Submit ticket",
};
const done = {
  CHECKOUT: "Order placed",
  BOOK: "Table reserved",
  CANCEL_TABLE: "Reservation cancelled",
  CANCEL_ORDER: "Order cancelled",
  TICKET: "Ticket submitted",
};

// The conversation holds only UI context. All writes beyond cart edits require
// a separate click on a current review and the server-issued, owner-bound token.
export class AskFlow {
  constructor() {
    this.reset();
  }
  reset() {
    this.step = null;
    this.order = null;
    this.picks = [];
    this.slots = [];
    this.pending = null;
    this.lastSearch = null;
    this.coupon = null;
    this.lastAdd = null;
    this.addressOptions = [];
    this.codes = [];
    this.table = null;
  }
  async review(request, lead = "") {
    this.pending = null;
    try {
      const card = await post("/ask/review", request);
      if (!card?.token || !card.details || card.action !== request.action)
        throw new Error("Missing review");
      this.pending = { card, request };
      this.step =
        {
          BOOK: "tables",
          CHECKOUT: "cart",
          ADDRESS: "address",
          NAME: "profile",
        }[request.action] || null;
      return {
        text: lead || "Please check these details before confirming.",
        card,
      };
    } catch (err) {
      if (
        request.action === "BOOK" &&
        [409, 404].includes(err.response?.status)
      )
        return this.tables(this.table || { party: request.party }, errors(err));
      if (request.action === "CHECKOUT" && err.response?.status === 409) {
        const items = await get("/cart");
        return { text: errors(err), edit: items };
      }
      return {
        text: errors(err),
        orderId:
          request.action === "TICKET" || request.action === "CANCEL_ORDER"
            ? request.id
            : null,
      };
    }
  }
  async confirm(card) {
    if (!this.pending || this.pending.card.token !== card.token)
      return {
        text: "That review is no longer active. Ask for a fresh review.",
      };
    const { request } = this.pending;
    if (card.action === "CHECKOUT") {
      const { address, lat, lng } = this.context.place;
      const prior = request.destination;
      if (
        prior.address !== address ||
        prior.dropoff.lat !== lat ||
        prior.dropoff.lng !== lng
      )
        return this.cart(
          "The delivery location changed. Please check this address and confirm again.",
        );
    }
    try {
      const receipt = await post("/ask/confirm", {
        token: card.token,
        confirmed: true,
      });
      if (!receipt.id || receipt.action !== card.action)
        throw new Error("No receipt returned");
      if (card.action === "NAME" || card.action === "ADDRESS") {
        const account = await get("/me");
        if (account.id !== receipt.id) throw new Error("Account changed");
        this.context.syncProfile(account);
        this.pending = null;
        this.step = null;
        return {
          text:
            card.action === "NAME"
              ? "Your current display name is " + account.name + "."
              : "Your saved delivery address is " + account.address + ".",
        };
      }
      if (card.action === "CHECKOUT") {
        this.coupon = null;
        this.lastAdd = null;
      }
      this.pending = null;
      this.step = null;
      const orderId =
        card.action === "CHECKOUT"
          ? receipt.id
          : ["CANCEL_ORDER", "TICKET"].includes(card.action)
            ? request.id
            : null;
      this.order = orderId;
      this.table = null;
      this.picks = [];
      cache.invalidateQueries();
      return { text: done[card.action], receipt, orderId };
    } catch (err) {
      if ([404, 409].includes(err.response?.status)) {
        const old = card.details.price?.total;
        return this.review(
          request,
          errors(err) +
            (old ? " Previous total " + money(old) + "." : "") +
            " Review the latest details below.",
        );
      }
      return {
        text: "I couldn’t verify the result. Retry this same confirmation to check for a receipt.",
        card,
      };
    }
  }
  async meals(input, refine = false) {
    const shops = await get("/restaurants");
    const query = mealQuery(input, shops, this.context);
    if (query.error) return { text: query.error };
    if (refine && this.lastSearch) {
      const prev = this.lastSearch;
      if (query.text === "meal") query.text = prev.text;
      if (!query.non_veg && !query.veg) {
        query.veg = prev.veg;
        query.non_veg = prev.non_veg;
      }
      query.healthy ||= prev.healthy;
      query.budget ??= prev.budget;
      query.exclude = [...new Set([...(prev.exclude || []), ...query.exclude])];
      if (
        !query.near &&
        !query.area &&
        !query.restaurant_id &&
        !query.acharya
      ) {
        query.acharya = prev.acharya;
        query.area = prev.area;
        query.near = prev.near;
        query.restaurant_id = prev.restaurant_id;
      }
    }
    this.lastSearch = query;
    this.lastAdd = null;
    const picks = await post("/meal/suggest", query);
    this.picks = picks;
    this.step = "meals";
    const filters = [
      query.veg ? "Vegetarian" : query.non_veg ? "Non-veg" : "",
      query.healthy ? "Healthy Mode" : "",
      query.acharya ? "within 3 km of Acharya" : "",
      query.exclude.length ? "no " + query.exclude.join(" or ") : "",
      query.area &&
        (shops
          .flatMap((s) => s.address.split(",").map((a) => a.trim()))
          .find((a) => a.toLowerCase() === query.area) ||
          query.area),
      query.near ? "within 5 km of " + this.context.place.address : "",
      query.budget ? "under " + money(query.budget) : "",
    ].filter(Boolean);
    const summary = filters.length ? filters.join(" · ") + ". " : "";
    if (!picks.length)
      return {
        text:
          summary +
          "I couldn’t find a matching dish on the current menu. Try another area, dish or budget.",
        options: [route("Explore restaurants", "/")],
      };
    return {
      text:
        summary +
        "These totals include tax and delivery per option." +
        (query.exclude.length
          ? " I excluded mentions in names and descriptions. Check ingredients with the kitchen."
          : ""),
      picks,
    };
  }
  async add(p, replace = false) {
    const cart = await get("/cart");
    if (!replace && cart.length && cart[0].restaurant_id !== p.restaurant_id) {
      return choices(
        "Your cart already has items from " +
          cart[0].restaurant +
          ". Replace them with " +
          line(p) +
          " from " +
          p.restaurant +
          "?",
        [
          option("Replace cart", null, () => this.add(p, true)),
          option("Keep current cart", null, () => this.cart()),
        ],
      );
    }
    const old = cart.find((i) => i.item_id === p.id);
    if (!cart.length || replace) this.coupon = null;
    this.lastAdd = { p, before: old?.quantity || 0 };
    return this.edit(
      { item_id: p.id },
      (old?.quantity || 0) + p.quantity,
      replace,
      p,
    );
  }
  async edit(item, quantity, replace = false, pick = null) {
    if (quantity < 0 || quantity > 50)
      return { text: "Choose a quantity between 0 and 50." };
    const { data } = await api.put("/cart", {
      item_id: item.item_id,
      quantity,
      replace,
    });
    cache.invalidateQueries({ queryKey: ["/cart"] });
    const added = data.find((i) => i.item_id === item.item_id);
    if (!pick) this.lastAdd = null;
    const changed = pick && added && added.price !== pick.price;
    return this.cart(
      changed
        ? "The price changed from " +
            money(pick.price) +
            " to " +
            money(added.price) +
            ". Review the new total."
        : "",
    );
  }
  async cart(lead = "") {
    const { address, lat, lng } = this.context.place;
    const items = await get("/cart");
    if (!items.length)
      return { text: "Your cart is empty. What would you like to eat?" };
    if (!address?.trim() || lat == null || lng == null)
      return {
        text: "Choose a delivery address to review your cart.",
        location: true,
      };
    return this.review(
      {
        action: "CHECKOUT",
        coupon: this.coupon || undefined,
        destination: { address, dropoff: { lat, lng } },
      },
      lead ||
        "Here’s your draft. Adjust quantities or confirm the test checkout.",
    );
  }
  async editByText(t) {
    const cart = await get("/cart");
    if (!cart.length) return { text: "Your cart is empty." };
    const quantity = t.match(/\b(\d+)\b/)?.[1];
    const change = (i) =>
      this.edit(
        i,
        /remove|delete/.test(t)
          ? 0
          : /decrease|less|minus/.test(t)
            ? Math.max(0, i.quantity - Number(quantity || 1))
            : /more|increase|add/.test(t)
              ? i.quantity + Number(quantity || 1)
              : Number(quantity ?? i.quantity),
      );
    const item = cart.find((i) => t.includes(i.name.toLowerCase()));
    if (
      !quantity &&
      !/remove|delete|decrease|less|minus|add|increase|more/.test(t)
    )
      return this.cart("Use + or − to adjust the quantities.");
    if (item) return change(item);
    if (
      cart.length === 1 &&
      !t
        .replace(
          /\b(remove|delete|change|make|set|quantity|it|that|them|to|from|the|my|cart|please|more|of|add|less|increase|decrease|by|one|all|\d+)\b/g,
          "",
        )
        .trim()
    )
      return change(cart[0]);
    return choices(
      "Which dish should I update?",
      cart.map((i) => option(line(i), null, () => change(i))),
    );
  }

  seating(s, party, warning = "") {
    this.table = {
      party,
      shop: { id: s.restaurant_id, name: s.restaurant },
      date: localDay(Date.parse(s.starts_at)),
      time: localTime(Date.parse(s.starts_at)),
    };
    return this.review({ action: "BOOK", id: s.id, party }, warning);
  }
  async tables(q, warning = "") {
    this.slots = [];
    this.table = q;
    this.step = "tables";
    const [allSlots, bookings] = await Promise.all([
      get("/dining/slots"),
      get("/dining/reservations"),
    ]);
    const slots = allSlots.filter(
      (s) =>
        (!q.acharya || s.near_acharya === true) &&
        (!q.area || s.address.toLowerCase().includes(q.area)) &&
        s.id !== q.skip,
    );
    const area = q.acharya
      ? "within 3 km of Acharya"
      : q.area
        ? "in " + q.area
        : "";
    const where =
      area && !slots.length
        ? "No upcoming seatings " + area + " are listed. "
        : "";
    if (q.hour && !q.party) return { text: "How many guests will be dining?" };
    if (q.hour) {
      const timeChoice = (marker) => this.tables(tableQuery(marker, q));
      const who = q.party
        ? "for " +
          q.party +
          (q.date
            ? " on " +
              new Date(q.date + "T12:00:00+05:30").toLocaleDateString("en-IN", {
                day: "numeric",
                month: "short",
                timeZone: "Asia/Kolkata",
              })
            : "")
        : "";
      const options = ["pm", "am"].map((m) =>
        option(q.hour + " " + m.toUpperCase(), null, () => timeChoice(m)),
      );
      if (q.previous && q.previous.hour !== q.hour)
        options.push(
          option(q.hour + " guests", "Keep the original time", () =>
            this.tables({ ...q.previous, party: q.hour, acharya: q.acharya }),
          ),
        );
      return choices(
        where +
          "Table " +
          who +
          ". Did you mean " +
          q.hour +
          " am or " +
          q.hour +
          " pm IST?",
        options,
      );
    }
    if (!slots.length) {
      if ((area || q.skip) && allSlots.length)
        return choices(
          where +
            (q.time
              ? "Looking for " + q.party + " guests at " + q.time + " IST. "
              : "") +
            "Should I check other areas?",
          [
            option("See other areas", null, () =>
              this.tables({ ...q, acharya: false, area: null, shop: null }),
            ),
            option("Choose another date", null, () => {
              this.table = { ...q, date: undefined };
              return { text: "Which date works for you?" };
            }),
          ],
        );
      return {
        text: "No upcoming seatings are listed right now. Try Dine-in later or browse delivery.",
        options: [route("Browse restaurants", "/")],
      };
    }
    if (!q.party || q.party > 500)
      return { text: "How many guests will be dining?" };
    const clash = (s) =>
      bookings.some(
        (b) =>
          !b.cancelled &&
          Math.abs(Date.parse(b.starts_at) - Date.parse(s.starts_at)) < 3600000,
      );
    const available = slots.filter((s) => s.remaining >= q.party && !clash(s));
    const target = q.date
      ? Date.parse(q.date + "T" + (q.time || "12:00") + ":00+05:30")
      : null;
    const matches = (s) =>
      (!q.shop || s.restaurant_id === q.shop.id) &&
      (!q.date || localDay(Date.parse(s.starts_at)) === q.date) &&
      (!q.time || localTime(Date.parse(s.starts_at)) === q.time);
    const exact = available.filter(matches);
    const choose = (s) => this.seating(s, q.party);
    if (!warning && exact.length === 1 && q.date && q.time && q.shop)
      return choose(exact[0]);
    const alternatives = available.sort(
      (a, b) =>
        Number(b.restaurant_id === q.shop?.id) -
          Number(a.restaurant_id === q.shop?.id) ||
        (target
          ? Math.abs(Date.parse(a.starts_at) - target) -
            Math.abs(Date.parse(b.starts_at) - target)
          : 0),
    );
    const list = exact.length ? exact : alternatives;
    const context = [
      q.party + " guests",
      q.shop?.name,
      area,
      q.date,
      q.time ? q.time + " IST" : "",
    ]
      .filter(Boolean)
      .join(" · ");
    const text = warning
      ? warning + " "
      : exact.length
        ? ""
        : slots.some((s) => matches(s) && clash(s))
          ? "That overlaps your reservation. "
          : "That seating is unavailable. ";
    if (!list.length)
      return {
        text:
          text +
          "There are no other available tables for " +
          q.party +
          " guests.",
      };
    this.slots = list.slice(0, 8);
    return choices(
      context +
        "\n" +
        text +
        (exact.length
          ? "Choose a seating or narrow the search."
          : "Here are available alternatives."),
      this.slots.map((s) =>
        option(
          s.restaurant,
          formatTime(s.starts_at) + " · " + s.remaining + " seats left",
          () => choose(s),
        ),
      ),
    );
  }
  async book(input, continuing = false) {
    const previous = continuing ? this.table || {} : {};
    const q = tableQuery(input, previous);
    if (previous.hour && q.hour && previous.hour !== q.hour)
      q.previous = { ...previous, previous: undefined };
    const shops = await get("/restaurants");
    const shop = findShop(input.toLowerCase(), shops);
    const area = shops
      .flatMap((s) => s.address.split(",").map((a) => a.toLowerCase().trim()))
      .find((a) => a && input.toLowerCase().includes(a));
    if (shop) {
      q.shop = shop;
      delete q.acharya;
      delete q.area;
    } else if (area) {
      q.area = area;
      delete q.acharya;
      delete q.shop;
    } else if (
      !q.acharya &&
      /\b(?:at|near|in|from)\s+[a-z]/i.test(input) &&
      !/\bat (noon|midnight)\b/i.test(input)
    ) {
      this.step = "tables";
      this.table = q;
      return {
        text: "Which listed restaurant or neighbourhood did you mean?",
        options: [route("Explore restaurants", "/")],
      };
    }
    if (q.date === null || (q.time === null && !q.hour)) {
      this.step = "tables";
      this.table = q;
      return {
        text:
          q.date === null
            ? "Which date? Try 25 December or tomorrow."
            : "What time should I check? Include am or pm, or use a 24-hour time.",
      };
    }
    return this.tables(q);
  }
  async reservations(t) {
    const id = t.match(uuid)?.[0];
    const rows = (await get("/dining/reservations")).filter(
      (b) =>
        !b.cancelled &&
        Date.parse(b.starts_at) > Date.now() &&
        (!id || id === b.id),
    );
    if (!rows.length)
      return {
        text: "I found no matching upcoming reservations in your account.",
      };
    const cancel = (b) => this.review({ action: "CANCEL_TABLE", id: b.id });
    const match = rows.filter((b) => t.includes(b.restaurant.toLowerCase()));
    if (t.includes("cancel") && (match.length === 1 || rows.length === 1))
      return cancel(match[0] || rows[0]);
    return choices(
      "Your upcoming reservations. Select one to review cancellation.",
      rows.map((b) =>
        option(
          b.restaurant,
          formatTime(b.starts_at) + " · " + b.party + " guests",
          () => cancel(b),
        ),
      ),
    );
  }

  async orders(t, mode, report) {
    this.step = null;
    const id = t.match(uuid)?.[0];
    const short = t.match(/(?:#|order\s+)([0-9a-f]{6,8})\b/)?.[1];
    const current = this.context.pathId || this.order;
    const useCurrent =
      current &&
      !short &&
      !/\b(latest|last|recent|another|orders|previous|delivered|all)\b/.test(t);
    const choose = (id) => this.orderDetails(id, mode, report);
    if (id || useCurrent) return choose(id || current);
    let list = await get("/orders");
    if (short) list = list.filter((o) => o.id.startsWith(short));
    if (t.includes("delivered"))
      list = list.filter((o) => o.status === "DELIVERED");
    if (!list.length)
      return { text: "I couldn’t find any matching orders in your account." };
    if (list.length === 1 || /\b(latest|last|most recent)\b/.test(t))
      return choose(list[0].id);
    const named = list.filter((o) => t.includes(o.restaurant.toLowerCase()));
    if (named.length === 1) return choose(named[0].id);
    if (named.length) list = named;
    this.step = "orders";
    this.orderOptions = list;
    this.chooseOrder = choose;
    return choices(
      "Which order do you mean?",
      list
        .slice(0, 10)
        .map((o) =>
          option(
            o.restaurant + " · " + ref(o.id),
            orderStage(o, o.status) +
              " · " +
              money(o.total) +
              " · " +
              formatTime(o.created_at),
            () => choose(o.id),
          ),
        ),
    );
  }
  async orderDetails(id, mode = "track", report) {
    const o = await get("/orders/" + encodeURIComponent(id));
    this.step = null;
    this.order = o.id;
    if (mode === "cancel" && eligible(o))
      return this.review({ action: "CANCEL_ORDER", id: o.id });
    if (mode === "refund")
      return {
        text:
          o.refund_status === "NONE"
            ? "No refund is recorded on this order. For a payment problem, open a ticket."
            : "The recorded refund status is " + title(o.refund_status) + ".",
        tracking: o,
        orderId: o.id,
      };
    if (mode === "tickets")
      return ticketSummary(
        o,
        await get("/orders/" + encodeURIComponent(id) + "/tickets"),
      );
    if (mode === "issue") return this.issue(o, report);
    return {
      text:
        mode === "cancel"
          ? "This order can’t be cancelled now."
          : "Here’s your latest update.",
      tracking: o,
      canCancel: eligible(o),
      orderId: id,
    };
  }
  issue(o, report) {
    const category = report?.category;
    if (!category)
      return choices(
        "What went wrong with " + ref(o.id) + "?",
        ["MISSING_ITEM", "WRONG_ITEM", "LATE_ORDER", "PAYMENT_ISSUE"].map((c) =>
          option(title(c), null, () => this.issue(o, { category: c })),
        ),
      );
    const prepare = (description) =>
      this.review({
        action: "TICKET",
        id: o.id,
        report: { category, description },
      });
    if (report.description) return prepare(report.description);
    this.step = "issue";
    this.describe = prepare;
    const items = ["MISSING_ITEM", "WRONG_ITEM"].includes(category);
    return choices(
      items
        ? "Which item was " +
            (category === "MISSING_ITEM" ? "missing" : "wrong") +
            "? Select a dish or describe it."
        : "What happened? Describe the issue for support.",
      items
        ? o.items.map((i) =>
            option(i.name, "Ordered × " + i.quantity, () =>
              prepare(title(category) + ": " + i.name),
            ),
          )
        : [],
    );
  }

  async correction(pending) {
    this.pending = null;
    if (this.step === "tables" || pending?.request.action === "BOOK") {
      if (pending?.request.action === "BOOK")
        return this.tables({
          ...this.table,
          shop: null,
          skip: pending.request.id,
        });
      return choices("What would you like to change?", [
        option("Time", null, () => ({ text: "What time should I check?" })),
        option("Party size", null, () => {
          this.table = { ...this.table, party: null };
          return { text: "How many guests?" };
        }),
        option("Area", null, () => ({
          text: "Which neighbourhood or restaurant?",
        })),
      ]);
    }
    if (this.step === "address") return addresses(this, "my address");
    if (this.step === "cart" && this.lastAdd) {
      const { p, before } = this.lastAdd;
      return choices(
        "Remove the last " +
          p.name +
          " addition? Your order hasn’t been placed.",
        [
          option("Undo last addition", null, async () => {
            const line = (await get("/cart")).find((i) => i.item_id === p.id);
            if (line?.quantity !== before + p.quantity)
              return this.cart("Your cart changed. Check it before editing.");
            await this.edit(line, before);
            const others = this.picks.filter((i) => i.id !== p.id);
            this.picks = others;
            this.step = "meals";
            this.pending = null;
            return {
              text:
                "Last addition removed." +
                (others.length
                  ? " Here are the other suggestions."
                  : " What else sounds good?"),
              picks: others,
            };
          }),
          option("Keep cart", null, () => this.cart()),
        ],
      );
    }
    if (this.step === "meals" && this.picks.length) {
      this.step = "skipDish";
      return choices(
        "Which dish should I leave out?",
        this.picks.map((p) =>
          option(p.name, p.restaurant, () => this.skipDish(p)),
        ),
      );
    }
    if (this.order || pending?.request.action === "CANCEL_ORDER")
      return this.orders("my orders", "track");
    return clarify(this, "What would you like to change?");
  }

  skipDish(p) {
    this.picks = this.picks.filter((i) => i.id !== p.id);
    this.step = "meals";
    return {
      text: this.picks.length
        ? "Here are the other choices."
        : "What else would you like to try?",
      picks: this.picks,
    };
  }

  async say(input) {
    const t = normalize(input),
      raw = repair(input);
    const pending = this.pending;
    if (sensitive(input)) {
      this.pending = null;
      return secure(input);
    }
    if (
      /^(?:no[, ]+)?(?:not (?:this|that|the first)(?: 1)?|something else|wrong 1|other 1|different 1|go back|undo)(?: please)?[.!]?$/i.test(
        t,
      )
    )
      return this.correction(pending);
    if (
      /^(yes|confirm|ok|okay|pay|do it|go ahead|submit|place it|book it)[.!]?$/.test(
        t,
      )
    ) {
      return this.pending
        ? {
            text: "Use the confirmation button after reviewing these details.",
            card: this.pending.card,
          }
        : {
            text: "There’s no pending confirmation. What would you like to review?",
          };
    }
    this.pending = null;
    if (
      /^(no|stop|never mind|nevermind|cancel|start over|reset)[.!]?$/.test(t)
    ) {
      this.reset();
      return { text: "Review dismissed. Your cart is unchanged." };
    }
    if (this.step === "skipDish") {
      const skipped = selection(t, this.picks);
      this.step = "meals";
      if (skipped) return this.skipDish(skipped);
    }
    const unavailable = unsupported(t);
    if (unavailable) return unavailable;
    if (/^(hi|hello|hey|help|what can you do|thanks|thank you)[.!?]?$/.test(t))
      return clarify(
        this,
        "I can find food, check tables and help with your account or orders. Where shall we start?",
      );
    if (
      /\b(?:change|update|set|edit|rename)\b.*\bname\b|^call me /i.test(input)
    ) {
      const name = input.match(/(?:name\s+(?:to|as|is)|call me)\s+(.+)$/i)?.[1];
      return changeName(this, name || "");
    }
    if (
      this.step === "name" &&
      /^[\p{L} .'-]{1,80}$/u.test(input) &&
      !/\b(order|book|profile|cart|show|find|address|food)\b/.test(t)
    )
      return changeName(this, input);
    if (
      /\b(?:address|addresses|hostel|delivery location|where do i live|deliver to|use my home|use my office)\b/.test(
        t,
      )
    )
      return addresses(this, t);
    if (
      this.step === "address" &&
      (/^(?:use |the |no |instead )?(?:[1-6]|first|second|third|last|home|work|office|other|another|that)\b/.test(
        t,
      ) ||
        this.addressOptions.some((a) => a.address.toLowerCase() === t))
    )
      return addressFollowup(this, t);
    if (/\b(preferences?|filters?|healthy mode|veg mode)\b/.test(t))
      return preferences(this, t);
    if (/\b(favou?rites?|saved restaurants)\b/.test(t)) {
      const rows = await get("/favorites");
      return {
        text: rows.length
          ? "You have " + rows.length + " favourite restaurants."
          : "You haven’t saved any restaurants yet.",
        options: [route("Favourites", "/saved")],
      };
    }
    if (/\b(profile|account|my details|my name|my email|who am i)\b/.test(t))
      return profile(this);
    if (
      /\b(coupons?|offers?|deals?|promos?|codes?|credits?|membership|discounts?)\b/.test(
        t,
      ) ||
      /^apply /.test(t)
    )
      return offers(this, t);
    if (this.step === "offers" && this.codes.includes(input.toUpperCase()))
      return this.applyOffer(input.toUpperCase());
    if (
      /\brefunds?\b/.test(t) &&
      !/\b(issue|ticket|complaint|report)\b/.test(t)
    )
      return this.orders(t, "refund");
    if (
      /\b(tickets?|cases?)\b/.test(t) &&
      /\b(status|my|list|show|view|open tickets|check)\b/.test(t) &&
      !category(t) &&
      !/\b(submit|raise|file|create)\b/.test(t)
    )
      return this.orders(t, "tickets");
    if (
      /\b(order history|past orders|my purchases|my order|last order)\b/.test(
        t,
      ) &&
      /^(?:my order|last order|show my order|order history|my order history|past orders|my purchases)$/.test(
        t,
      )
    )
      return this.orders(t, "track");
    if (/\b(order history|past orders|my purchases)\b/.test(t))
      return this.orders("my orders", "track");
    const mealIntent =
      /\b(food|veg|veggie|vegetarian|nonveg|healthy|restaurants?|dishes|dish|lunch|dinner|breakfast|meal|snack|under|below|budget|hungry|dosa|pizza|burger|biryani|dessert|drink|eat|hungry|menu)\b/.test(
        t,
      ) &&
      !/\b(book|table|ticket|cancel|order status|missing|wrong|support|late|reservation)\b/.test(
        t,
      );
    if (
      this.step === "tables" &&
      !mealIntent &&
      /\b(?:make it|actually|instead|guests?|people|time|am|pm|tomorrow|today|near|at|evening|morning|change|area|anywhere|other areas?|[0-9]+)\b/.test(
        t,
      ) &&
      !/\b(order|my cart|ticket|cancel|refund|booking status)\b/.test(t) &&
      !/\b(first|second|third|last)\b/.test(t)
    )
      return this.book(raw, true);
    if (
      /^(?:book|reserve|find|order|show|need|i want|make it|change it|cancel it|cancel that|it|that|8)$/.test(
        t,
      ) &&
      !this.step
    )
      return clarify(this);
    if (
      (/\b(cancel|delete)\b/.test(t) &&
        /\b(table|reservation|booking|dine.in)\b/.test(t)) ||
      /\bmy (reservations|bookings)\b/.test(t)
    )
      return this.reservations(t);
    if (/\bcancel\b/.test(t)) return this.orders(t, "cancel");
    if (
      /\b(track|where is|where.s|status|eta|orders|refresh)\b/.test(t) &&
      (!category(t) || /\b(payment|refund) status\b/.test(t))
    )
      return this.orders(t, "track");
    if (/^(?:add |give me )?(?:another|1 more|another 1)$/.test(t))
      return this.editByText("add 1");
    if (
      this.step === "issue" &&
      !/\b(book|table|cart|checkout|meal|find)\b/.test(t)
    )
      return this.describe(input);
    if (this.step === "orders" && !category(t) && !mealIntent) {
      const row =
        this.orderOptions.find(
          (o) => t.includes(o.id) || t.includes(o.id.slice(0, 8)),
        ) || selection(t, this.orderOptions, "restaurant");
      if (row) return this.chooseOrder(row.id);
    }
    if (
      category(t) ||
      /\b(ticket|help|report|complain\w*|issue|problem|support)\b/.test(t)
    ) {
      const c = category(t);
      const descriptive =
        /\b(missing|wrong)\b/.test(t) &&
        t
          .replace(uuid, "")
          .replace(
            /\b(i|am|a|an|my|order|the|from|report|is|was|item|items|missing|wrong|please|open|ticket|for|on|latest|last|delivered|in|there|help|with|me|got|received)\b|[.?!#]/g,
            "",
          )
          .trim().length > 1;
      return this.orders(t, "issue", {
        category: c,
        description: descriptive ? input : null,
      });
    }
    if (/\b(table|book|reserve|reservation|dine.in|seating|tables)\b/.test(t))
      return this.book(raw, this.step === "tables");
    if (
      /\b(check ?out|place (?:the |my |an )?order|(?:show |review |my )?cart)\b/.test(
        t,
      ) &&
      !/\b(add|remove|delete|change|put|under|budget|veg|meal|vegetarian|find)\b/.test(
        t,
      )
    )
      return this.cart();
    if (
      this.step === "tables" &&
      !mealIntent &&
      /\b(first|second|third|last|fourth|seats?|pm|am|at|time|dining|today|tomorrow)\b/.test(
        t,
      )
    ) {
      const s = selection(t, this.slots || [], "restaurant");
      if (
        s &&
        /^(?:the )?(first|second|third|fourth|last)( 1| option)?$/.test(t)
      )
        return this.seating(s, this.table.party);
      return this.book(raw, true);
    }
    if (
      /\b(remove|delete|change|make it|set|increase|decrease|less|more)\b/.test(
        t,
      ) &&
      !mealIntent &&
      !t.includes("less than")
    )
      return this.editByText(t);
    // Selecting a result edits the draft. Questions about it never mutate the cart.
    if (
      ["meals", "cart"].includes(this.step) &&
      this.picks.length &&
      !/\b(under|near|below|within|price|cost|which|what|is|show|find|available|how)\b|\?/.test(
        t,
      )
    ) {
      const picked =
        this.picks.length === 1 &&
        /^(add|select|choose|pick|take)( it| that| this)?$/.test(t)
          ? this.picks[0]
          : selection(t, this.picks);
      if (
        picked &&
        (/^(add|select|choose|pick|put|get|take|i want|i'll take|give me|i would like)\b/.test(
          t,
        ) ||
          /^(the )?(first|second|third|fourth|last|\d+)( 1| option)?$/.test(
            t,
          ) ||
          t === picked.name.toLowerCase())
      ) {
        const qty = t.match(
          /^(?:add|put|get|take|give me|i want)\s+(\d+)\s+\p{L}/u,
        )?.[1];
        return this.add(qty ? { ...picked, quantity: Number(qty) } : picked);
      }
    }
    if (/^(hi|hello|hey|thanks|thank you)[.!]?$/.test(t))
      return {
        text: "I can find food, book a table or help with your orders. What do you need?",
      };
    const refine =
      this.step === "meals" &&
      /^(?:no |without |avoid |skip |exclude |only |just |what about |how about |near |in |under |below |at |veg|healthy|cheaper)/.test(
        t,
      );
    if (
      mealIntent ||
      refine ||
      /\b(?:without|avoid|skip|exclude|recommend|suggest|add|choose|near|looking for)\b/.test(
        t,
      )
    )
      return this.meals(raw, refine);
    // Query current menu terms before asking what an unfamiliar fragment means.
    if (this.step === "tables") {
      const shops = await get("/restaurants");
      if (
        findShop(t, shops) ||
        shops.some((r) => r.address.toLowerCase().includes(t))
      )
        return this.book(raw, true);
    }
    const shops = await get("/restaurants");
    const words = t.split(/\s+/).filter((w) => w.length >= 4);
    if (
      findShop(t, shops) ||
      shops.some((r) =>
        words.some((w) =>
          ((r.dishes || "") + " " + r.cuisine).toLowerCase().includes(w),
        ),
      )
    )
      return this.meals(raw);
    if (this.context.model) {
      const { topic } = await post("/ask/topic", { text: input });
      const topics = {
        food: () => this.meals(raw),
        tables: () => this.book("table"),
        orders: () => this.orders("my orders", "track"),
        offers: () => offers(this, "offers"),
        support: () => this.orders("my orders", "issue"),
        cart: () => this.cart(),
      };
      if (Object.hasOwn(topics, topic)) return topics[topic]();
    }
    return clarify(
      this,
      "I’m not sure what you mean. Which of these can I help with?",
    );
  }
}
