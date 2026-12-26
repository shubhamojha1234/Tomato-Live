// Only fixed customer APIs and in-app destinations are used here. No route from chat text.
import { api, locations, money, title } from "./base";
import { normalize, selection } from "./askLanguage";
import { formatTime } from "./pickup";

const get = async (path) => (await api.get(path)).data;
const opt = (name, detail, run) => ({ name, detail, run });
export const route = (name, screen) => ({ name, screen });
export function sensitive(text) {
  return /\b(?:pass(?:word|code)|pwd|otp|one.time code|cvv|cvc|upi pin|credit card|debit card|card number|payment method|bank account|card details|change (?:my )?(?:phone|email)|delete (?:my )?account)\b|(?:\d[ -]?){13,19}/i.test(
    text,
  );
}
export function secure(text) {
  const card = /card|payment|bank|upi|cvv|\d{10}/i.test(text);
  return card
    ? {
        text: "Don’t share card or bank details here. Only test cards are supported. Choose a test card on the unpaid order’s payment screen.",
        options: [route("My orders", "/orders")],
      }
    : {
        text: "Keep passwords and codes out of chat. Account settings show the available controls. Password resets and sensitive account changes aren’t available here.",
        options: [route("My account", "profile")],
      };
}
export function unsupported(t) {
  if (
    /\b(taxi|cab|uber|flight|hotel|train ticket|movie|laundry|grocery|groceries|weather|stock market|bitcoin|poem|essay|joke|homework|passport|tickets for|rent|transfer money|send money|loan|travel|bitcoin)\b/.test(
      t,
    )
  )
    return {
      text: "I can’t do that in Tomato. I can help with meals, restaurant tables or your orders.",
      options: [
        route("Explore restaurants", "/"),
        route("My orders", "/orders"),
      ],
    };
  if (
    /\b(other (?:customer|account|user)|someone else|friend.s orders?|another (?:user|account)|admin dashboard|other people)\b/.test(
      t,
    )
  )
    return {
      text: "I can only show information from your signed-in customer account.",
      options: [route("My orders", "/orders")],
    };
  if (
    /\b(schedule|scheduled|pickup|pick up|gift order|group order|group cart|combined basket|multiple restaurants)\b/.test(
      t,
    ) &&
    !/\b(status|track|refund|cancel|late|missing)\b/.test(t)
  )
    return {
      text: "I can prepare an immediate delivery here. Use the restaurant and checkout screens for pickup, scheduling, gifts or group orders.",
      options: [route("Explore restaurants", "/"), route("Open cart", "/cart")],
    };
  if (/\b(join|buy|renew|cancel)\b.*\b(membership|subscription|pass)\b/.test(t))
    return {
      text: "Memberships use test funds. You can check benefits and join in Offers & credits at checkout. There’s no automatic renewal.",
      options: [route("Open checkout", "/cart")],
    };
}
export function clarify(f, lead = "What would you like help with?") {
  return {
    text: lead,
    options: [
      opt("Find a meal", null, () => f.meals("food")),
      opt("Book a table", null, () => f.book("book a table")),
      opt("My orders & support", null, () => f.orders("my orders", "track")),
      opt("Account & addresses", null, () => profile(f)),
    ],
  };
}
export async function profile(f) {
  const me = await get("/me");
  f.step = "profile";
  return {
    text: "Here’s your signed-in profile.",
    facts: [
      ["Name", me.name],
      ["Email", me.email],
      ["Saved address", me.address || "None saved"],
    ],
    options: [
      opt("Change display name", null, () => changeName(f, "")),
      opt("Delivery address", null, () => addresses(f, "my address")),
      opt("Preferences", null, () => preferences(f, "preferences")),
      route("Open account settings", "profile"),
    ],
  };
}
export function changeName(f, name) {
  name = name.trim().replace(/[.!?]+$/, "");
  if (!name || name.length > 80 || /[\d@]/.test(name)) {
    f.step = "name";
    return {
      text: "Which display name should I use? Enter up to 80 characters without numbers.",
    };
  }
  return f.review(
    { action: "NAME", name },
    "Only your display name will change. Review it below.",
  );
}

const point = (p) => ({ address: p.address, lat: p.lat, lng: p.lng });
const same = (a, b) =>
  a.address === b.address && a.lat === b.lat && a.lng === b.lng;
const pin = (p) => p.lat.toFixed(5) + ", " + p.lng.toFixed(5);
export async function addresses(f, t) {
  const [me, orders] = await Promise.all([get("/me"), get("/orders")]);
  const saved = me.address ? point(me) : null;
  const candidates = [];
  function add(p, source) {
    if (
      p.address &&
      p.address !== "Delivery pin" &&
      Number.isFinite(p.lat) &&
      Number.isFinite(p.lng) &&
      !candidates.some((c) => same(c, p))
    )
      candidates.push({ ...point(p), source });
  }
  if (saved) add(saved, "Saved address");
  for (const o of orders)
    if (
      !o.gift_recipient &&
      o.fulfillment !== "PICKUP" &&
      o.status !== "CANCELLED"
    )
      add(o, "Recent delivery");
  const named = locations.find((p) => t.includes(p.address.toLowerCase()));
  if (named) add(named, "Storefront location");
  const query = t
    .replace(
      /\b(?:use|save|select|choose|deliver|delivery|switch|change|set|update|to|address|addresses|my|the|me|show|for|order|this|there|please|send|saved|location|it|one|what|is|can|you|at|a|new|list|where|do|live|i|want|current|default|that|other|different|another|instead)\b|[?.,]/g,
      " ",
    )
    .replace(/\s+/g, " ")
    .trim();
  const matches = candidates.filter(
    (p) => query && p.address.toLowerCase().includes(query),
  );
  const select = (p) => {
    if (saved && same(saved, p) && same(f.context.place, p))
      return {
        text: "You’re already using " + p.address + ". No changes made.",
        options: [route("Delivery settings", "place")],
      };
    return f.review(
      {
        action: "ADDRESS",
        destination: {
          address: p.address,
          dropoff: { lat: p.lat, lng: p.lng },
        },
      },
      "This replaces your one saved delivery address for future orders. Existing orders won’t move.",
    );
  };
  f.step = "address";
  f.addressOptions = (matches.length ? matches : candidates).slice(0, 6);
  f.selectAddress = select;
  if (
    matches.length === 1 &&
    /\b(use|save|set|deliver|switch|choose|select|change|update|send)\b/.test(t)
  )
    return select(matches[0]);
  const info =
    matches.length > 1
      ? "Which of these addresses do you mean?"
      : query && !matches.length
        ? "I couldn’t match “" +
          query +
          "” to a saved or recent delivery." +
          (candidates.length
            ? " Which address should I use?"
            : " Enter its address and pin in delivery settings.")
        : candidates.length
          ? "You can save one delivery address. Which location should I use?"
          : "There’s no address saved yet. Add the street address and a map pin in delivery settings.";
  return {
    text: info,
    options: [
      ...f.addressOptions.map((p) =>
        opt(p.address, p.source + " · " + pin(p), () => select(p)),
      ),
      route("Enter an address & pin", "place"),
    ],
  };
}
export function addressFollowup(f, t) {
  const found = selection(t, f.addressOptions || [], "address");
  if (
    found &&
    /^(?:the )?(?:first|second|third|fourth|last|[1-6])(?: 1| option)?$/.test(t)
  )
    return f.selectAddress(found);
  return addresses(f, "use " + t);
}
export function preferences(f, t) {
  const { veg, healthy, pack } = f.context;
  const target = /\bveg(?:etarian)?\b/.test(t)
    ? "veg"
    : /\bhealthy\b/.test(t)
      ? "healthy"
      : null;
  const flip = (key, value) => {
    const label = key === "veg" ? "Veg Mode" : "Healthy Mode";
    if (f.context[key] === value)
      return { text: label + " is already " + (value ? "on." : "off.") };
    return {
      text:
        "Turn " +
        label +
        " " +
        (value ? "on" : "off") +
        " in the storefront? This only changes the browsing filter.",
      options: [
        opt("Confirm filter change", null, () => {
          f.context.setFilter(key, value);
          return { text: label + " switched " + (value ? "on." : "off.") };
        }),
        opt("Leave unchanged", null, () => ({
          text: "Your filters are unchanged.",
        })),
      ],
    };
  };
  if (target && /\b(on|off|enable|disable|turn)\b/.test(t))
    return flip(target, !/\b(off|disable)\b/.test(t));
  return {
    text: "These are the current storefront filters. Healthy Mode uses restaurant nutrition data.",
    facts: [
      ["Veg Mode", veg ? "On" : "Off"],
      ["Healthy Mode", healthy ? "On" : "Off"],
      ["Packaging", pack || "Any"],
    ],
    options: [
      opt("Turn Veg Mode " + (veg ? "off" : "on"), null, () =>
        flip("veg", !veg),
      ),
      opt("Turn Healthy Mode " + (healthy ? "off" : "on"), null, () =>
        flip("healthy", !healthy),
      ),
      route("My favourites", "/saved"),
    ],
  };
}
export async function offers(f, t) {
  const cart = await get("/cart");
  if (!cart.length)
    return {
      text: "Offers depend on the restaurant. Add a dish to your cart to see current codes and eligibility.",
      options: [route("Browse restaurants", "/")],
    };
  const data = await get(
    "/benefits/" + encodeURIComponent(cart[0].restaurant_id),
  );
  const apply = async (code) => {
    const request = {
      restaurant_id: cart[0].restaurant_id,
      items: cart.map(({ item_id, quantity }) => ({ item_id, quantity })),
      pickup: false,
      benefits: { code },
    };
    await api.post("/benefits/quote", request);
    f.coupon = code;
    return f.cart("Check the discount and new total before checkout.");
  };
  if (/\b(remove|clear|drop)\b/.test(t)) {
    f.coupon = null;
    return f.cart("Review your cart without a coupon.");
  }
  const code = t.match(
    /\b(?:use|apply|try)\s+(?:(?:code|coupon|promo)\s+)?([a-z0-9]{3,20})\b/,
  )?.[1];
  if (code && !/^(coupon|code|offer|promo|my|best|any)$/.test(code))
    return apply(code.toUpperCase());
  f.step = "offers";
  f.codes = data.offers.map((o) => o.code);
  f.applyOffer = apply;
  return {
    text:
      (data.offers.length
        ? "Current codes for "
        : "I found no active codes for ") +
      cart[0].restaurant +
      ". Eligibility is checked against your cart.",
    facts: [
      ["Test fee waivers", String(data.pass?.remaining ?? 0)],
      ["Late credits", String(data.credits)],
    ],
    options: [
      ...data.offers.map((o) =>
        opt(
          o.code + " · " + money(o.amount) + " off",
          "Minimum " + money(o.minimum) + " · Ends " + formatTime(o.expires_at),
          () => apply(o.code),
        ),
      ),
      route("Offers & credits at checkout", "/cart"),
    ],
  };
}
export function ticketSummary(o, tickets) {
  return {
    text: tickets.length
      ? "Your cases for " +
        o.restaurant +
        ". Open the order to read the conversation or follow up."
      : "No support tickets on this order.",
    facts: tickets.map((t) => [
      title(t.category),
      title(t.status) +
        (t.escalated ? " · Escalated" : "") +
        " · #" +
        t.id.slice(0, 8) +
        (t.resolution ? " · " + t.resolution : ""),
    ]),
    orderId: o.id,
  };
}
