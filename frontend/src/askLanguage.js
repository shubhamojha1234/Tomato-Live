// Local intent parsing only. No text is executed or used as a request path.
const counts = [
  "zero",
  "one",
  "two",
  "three",
  "four",
  "five",
  "six",
  "seven",
  "eight",
  "nine",
  "ten",
  "eleven",
  "twelve",
];
// Correct conversational shorthand without rewriting account values or backend IDs.
const shorthand = new Map(
  Object.entries({
    bokk: "book",
    bok: "book",
    bokkng: "booking",
    boook: "book",
    bking: "booking",
    boking: "booking",
    bk: "book",
    tabel: "table",
    tble: "table",
    tabl: "table",
    tbl: "table",
    tabels: "tables",
    resrv: "reserve",
    reseravtion: "reservation",
    fr: "for",
    ppl: "people",
    pax: "people",
    tmrw: "tomorrow",
    tmr: "tomorrow",
    tom: "tomorrow",
    tmrow: "tomorrow",
    tomorow: "tomorrow",
    tonite: "tonight",
    tdy: "today",
    undr: "under",
    undar: "under",
    belw: "below",
    vegitarian: "vegetarian",
    vegtarian: "vegetarian",
    paneeer: "paneer",
    adress: "address",
    addr: "address",
    addres: "address",
    adres: "address",
    adddress: "address",
    hostl: "hostel",
    rstnt: "restaurant",
    restraunt: "restaurant",
    resturant: "restaurant",
    resto: "restaurant",
    ordr: "order",
    trck: "track",
    cncl: "cancel",
    plz: "please",
    pls: "please",
    whr: "where",
    wheres: "where is",
    whats: "what is",
    nxt: "next",
    nr: "near",
    achrya: "acharya",
    nahi: "no",
    wthout: "without",
    coupn: "coupon",
    ofers: "offers",
    tkt: "ticket",
    refnd: "refund",
    profle: "profile",
  }),
);
export function repair(text) {
  return text
    .trim()
    .toLowerCase()
    .replace(/[’]/g, "'")
    .replace(/\b[a-z]+\b/g, (w) => shorthand.get(w) || w)
    .replace(/\b(?:tmrw|tomorrow)\s+(\d{1,2})\b/g, "tomorrow at $1")
    .replace(/\s+/g, " ");
}
export function normalize(text) {
  return repair(text)
    .replace(
      /\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\b/g,
      (w) => counts.indexOf(w),
    )
    .replace(/\s+/g, " ");
}

export function findShop(text, shops) {
  return [...shops]
    .sort((a, b) => b.name.length - a.name.length)
    .find((s) => text.includes(s.name.toLowerCase()));
}

export function mealQuery(input, shops, { place, veg, healthy }) {
  let t = normalize(input).replace(
    /\b(?:and )?(?:check ?out|place (?:the |my )?order)(?: in test mode)?\b/g,
    " ",
  );
  if (
    /\b(vegan|gluten[ -]?free|dairy[ -]?free|nut[ -]?free|jain|kosher|halal|allerg\w*|keto|low[ -]carb)\b/.test(
      t,
    )
  )
    return {
      error:
        "I can’t verify that diet or allergy from the menu. Check directly with the kitchen. I can filter by vegetarian tags or Healthy Mode.",
    };
  const exclude = [];
  t = t.replace(
    /\b(?:no|without|avoid|skip|except|exclude|not)\s+(?:any\s+)?([\p{L}-]+)(?:\s+(?:or|and)\s+(?!under|below|near|in\b)([\p{L}-]+))?/gu,
    (_, a, b) => {
      exclude.push(a);
      if (b) exclude.push(b);
      return " ";
    },
  );
  const acharya = /\bacharya\b/.test(t);
  if (acharya)
    t = t.replace(
      /\bacharya(?: institute of technology| college| campus)?\b/,
      " ",
    );
  const shop = findShop(t, shops);
  if (shop) t = t.replace(shop.name.toLowerCase(), " ");
  const near =
    /\b(near me|nearby|around me|close to me|my location|near my location)\b/.test(
      t,
    );
  t = t.replace(
    /\b(near me|nearby|around me|close to me|near my location|my location)\b/g,
    " ",
  );
  const areas = [
    ...new Set(
      shops
        .flatMap((s) =>
          s.address
            .toLowerCase()
            .split(",")
            .map((a) => a.trim()),
        )
        .filter(Boolean),
    ),
  ].sort((a, b) => b.length - a.length);
  const area = areas.find((a) =>
    (" " + t.replace(/[,.?!]/g, " ") + " ").includes(" " + a + " "),
  );
  if (area) t = t.replace(area, " ");
  else if (
    !shop &&
    /\b(?:near|around|in|at|from)\s+[a-z]+/.test(
      t.replace(/in (stock|my cart|budget)/g, ""),
    )
  )
    return {
      error:
        "I couldn’t match that area or restaurant. Try a listed neighbourhood like MG Road, or say “near me”.",
    };
  const non_veg = /\bnon[ -]?veg(etarian)?\b/.test(t);
  if (non_veg && veg)
    return {
      error:
        "Veg Mode is on. Turn it off in the storefront to see non-veg dishes.",
    };
  veg = veg || (!non_veg && /\b(veg(etarian|gie)?|meatless)\b/.test(t));
  healthy = healthy || /\bhealthy\b/.test(t);
  const amount = t.match(
    /(?:under|up to|below|less than|within|budget(?: of)?|max(?:imum)?|₹|rs\.?|inr)\s*(?:₹|rs\.?|inr)?\s*([\d,]+(?:\.\d{1,2})?)|([\d,]+)\s*(?:rupees|rs\b)/,
  );
  const budget = amount
    ? Number((amount[1] || amount[2]).replaceAll(",", ""))
    : undefined;
  if (amount) t = t.replace(amount[0], " ");
  if (amount && !(budget > 0))
    return { error: "What’s your budget in rupees?" };
  const quantity = Number(t.match(/\b(\d+)\b/)?.[1] || 1);
  if (quantity < 1 || quantity > 50)
    return { error: "Choose between 1 and 50 servings." };
  t = t
    .replace(
      /\b(non[ -]?veg(etarian)?|veg(etarian|gie)?|meatless|available|open|now|right|healthy|only|just|how|about|somewhere|nearby|need|popular|priced|stock|near|around|from|at|on|in|restaurants?|places?|any|options?|can|could|i|you|like|would|want|craving|please|suggest|recommend|serve|serving|that|which|what|have|there|are|is|s|dishes|dish|deliver|delivery|good|breakfast|eat|eating|buy|choose|select|add|put|cart|for|and|with|some|the|show|me|food|meal|meals|order|find|get|under|budget|rupees|rs|inr|than|less|cost|price|a|an|to|my|menu|pick|give|out|check|test|including|fees|tax|total|today|looking|\d+)\b/g,
      " ",
    )
    .replace(/[^\p{L} ]/gu, " ")
    .trim();
  return {
    text: t || "meal",
    exclude,
    acharya,
    quantity,
    budget,
    veg,
    non_veg,
    healthy,
    area,
    restaurant_id: shop?.id,
    near: near ? { lat: place.lat, lng: place.lng } : undefined,
  };
}

const months = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ");
const weekdays = "sun mon tue wed thu fri sat".split(" ");
export const localDay = (time) =>
  new Date(time + 19800000).toISOString().slice(0, 10);
export const localTime = (time) =>
  new Date(time + 19800000).toISOString().slice(11, 16);
export function tableQuery(input, context = {}, now = Date.now()) {
  const t = normalize(input),
    q = { ...context };
  if (/\bacharya\b/.test(t)) {
    q.acharya = true;
    delete q.shop;
  }
  if (/\b(anywhere|other areas?|all areas?|elsewhere)\b/.test(t)) {
    delete q.shop;
    delete q.acharya;
    delete q.area;
  }
  const correction = t.match(
    /\b(?:make (?:that|it)|change (?:that|it) to|instead (?:at )?|actually)\s*(\d{1,2})\b(?!\s*(?:guests?|people|persons?|seats?))/,
  );
  const hourOnly = t.match(/^(\d{1,2})$/);
  const newHour = correction?.[1] || (q.party && hourOnly?.[1]);
  const previousHour = q.hour;
  const previousTime = q.time;
  if (
    newHour &&
    q.party &&
    !q.time &&
    !q.hour &&
    !/\b(?:am|pm)\b/.test(t) &&
    !q.date
  )
    q.party = +newHour;
  const count = t.match(
    /\b(?:for|party of|party size|seats for|we are)\s+(\d{1,3})\b(?![:/.-]\d|\s*(?:am|pm))|\b(\d{1,3})\s*(?:guests?|people|persons?|pax|seats?)\b/,
  );
  if (count) q.party = Number(count[1] || count[2]);
  else if (/\b(?:couple|both of us)\b/.test(t)) q.party = 2;
  else if (/^\d{1,3}$/.test(t) && !q.party) q.party = Number(t);
  const day = t.match(/\b(\d{4}-\d{2}-\d{2})\b/);
  const numeric = t.match(/\b(\d{1,2})[/.](\d{1,2})(?:[/.](\d{4}))?\b/);
  const named = t.match(
    /\b(?:(\d{1,2})(?:st|nd|rd|th)?\s+)?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s*(\d{1,2})?\b[, ]*(\d{4})?/,
  );
  const weekday = t.match(
    /\b(sun|mon|tue|wed|thu|fri|sat)(?:day|sday|nesday|rsday|urday)?\b/,
  );
  const today = localDay(now);
  if (day) q.date = day[1];
  else if (/\b(today|tonight)\b/.test(t)) q.date = today;
  else if (/\btomorrow\b/.test(t))
    q.date = localDay(now + 86400000 * (t.includes("day after") ? 2 : 1));
  else if (weekday)
    q.date = localDay(
      now +
        86400000 *
          ((weekdays.indexOf(weekday[1]) - new Date(today).getUTCDay() + 7) %
            7 || 7),
    );
  else if (numeric || named) {
    const date = numeric ? numeric[1] : named[1] || named[3];
    const month = numeric ? numeric[2] : String(months.indexOf(named[2]) + 1);
    const year = numeric ? numeric[3] : named[4];
    if (date) {
      const md = "-" + month.padStart(2, "0") + "-" + date.padStart(2, "0");
      q.date = year
        ? year + md
        : String(+today.slice(0, 4) + (md < today.slice(4) ? 1 : 0)) + md;
    }
  }
  const tm =
    t.match(/\b(\d{1,2})(?::(\d\d))?\s*([ap])\.?m\.?\b/) ||
    t.match(/\b(\d{1,2}):(\d\d)\b/) ||
    t.match(/\bat (\d{1,2})\b/) ||
    (newHour && (previousTime || previousHour || q.date)
      ? [null, newHour]
      : null);
  if (previousHour && /^(am|pm|morning|evening|night)\b/.test(t)) {
    q.time =
      String(
        (previousHour % 12) + (/^(pm|evening|night)/.test(t) ? 12 : 0),
      ).padStart(2, "0") + ":00";
    delete q.hour;
  } else if (tm) {
    const h = +tm[1],
      m = +(tm[2] || 0);
    if (!tm[3] && !tm[2] && h <= 12 && previousTime && correction)
      tm[3] = Number(previousTime.slice(0, 2)) >= 12 ? "p" : "a";
    delete q.hour;
    if (!tm[2] && !tm[3] && h > 0 && h <= 12) q.hour = h;
    const hour = tm[3] ? (h % 12) + (tm[3] === "p" ? 12 : 0) : h;
    q.time =
      m < 60 && h < (tm[3] ? 13 : 24) && (tm[3] || tm[2] || h > 12)
        ? String(hour).padStart(2, "0") + ":" + String(m).padStart(2, "0")
        : null;
  } else if (t.includes("noon")) {
    q.time = "12:00";
    delete q.hour;
  } else if (t.includes("midnight")) q.time = "00:00";
  if (
    q.date &&
    (Number.isNaN(Date.parse(q.date)) ||
      new Date(q.date).toISOString().slice(0, 10) !== q.date)
  )
    q.date = null;
  return q;
}
export function category(t) {
  if (
    /\b(missing|forgot|left out|didn.t (receive|get)|not delivered|not included|short of)\b/.test(
      t,
    )
  )
    return "MISSING_ITEM";
  if (/\b(wrong|incorrect|different item)\b/.test(t)) return "WRONG_ITEM";
  if (/\b(late|delay\w*|overdue)\b/.test(t)) return "LATE_ORDER";
  if (/\b(payment|paid|refund|charge\w*|money|debited)\b/.test(t))
    return "PAYMENT_ISSUE";
}
export function selection(t, options, key = "name") {
  const ordinal = t.match(
    /\b(first|second|third|fourth|fifth|sixth|last)\b/,
  )?.[1];
  const index = t.match(
    /(?:^|option |number |#|item |pick |choose |add |select )(\d+)$/,
  )?.[1];
  if (ordinal === "last") return options.at(-1);
  if (ordinal)
    return options[
      ["first", "second", "third", "fourth", "fifth", "sixth"].indexOf(ordinal)
    ];
  if (index) return options[index - 1];
  return (
    options.find((o) => t.includes(o[key]?.toLowerCase())) ||
    options.find((o) => o[key]?.toLowerCase().includes(t))
  );
}
