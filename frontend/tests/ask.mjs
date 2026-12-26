import { test } from "node:test";
import assert from "node:assert/strict";
import {
  mealQuery,
  tableQuery,
  category,
  normalize,
  selection,
} from "../src/askLanguage.js";

const shops = [
  { id: "d", name: "Dosa District", address: "MG Road, Bengaluru" },
];
const app = { place: { lat: 12.98, lng: 77.6 }, veg: false, healthy: false };
const ask = (t) => mealQuery(t, shops, app);

test("meal filters and quantities work together", () => {
  const query = ask("Find two vegetarian dosas near MG Road under ₹300");
  assert.equal(query.text, "dosas");
  assert.equal(query.veg, true);
  assert.equal(query.area, "mg road");
  assert.equal(query.budget, 300);
  assert.equal(query.quantity, 2);
  assert.deepEqual(ask("healthy food near me").near, app.place);
  assert.equal(ask("What is available at Dosa District?").restaurant_id, "d");
  assert.equal(ask("non-veg under 300").non_veg, true);
  assert.equal(ask("non-veg under 300").veg, false);
  assert.equal(
    ask("Choose a veg meal under ₹300 and check out in test mode").text,
    "meal",
  );
});
test("no guess for an unknown area, unsupported diet or conflicting filters", () => {
  assert.ok(ask("restaurant near nowhere").error);
  assert.ok(ask("vegan bowl").error);
  assert.ok(mealQuery("non veg", shops, { ...app, veg: true }).error);
});
test("seating times are IST and missing answers preserve prior information", () => {
  const now = Date.parse("2026-12-24T21:00Z");
  const q = tableQuery("Book a table tomorrow at 8:30 pm", {}, now);
  assert.deepEqual(tableQuery("four", q, now), {
    date: "2026-12-26",
    party: 4,
    time: "20:30",
  });
  assert.equal(tableQuery("at 20:00", q, now).time, "20:00");
  assert.equal(tableQuery("at 9", q, now).time, null);
  assert.equal(tableQuery("at 7pm on 31 February", {}, now).date, null);
  assert.equal(
    tableQuery("Dosa District on December 26 at 8pm for four", {}, now).party,
    4,
  );
});
test("local selections and issue categories", () => {
  const options = [{ name: "Masala Dosa" }, { name: "Roast Dosa" }];
  assert.equal(selection(normalize("Add the second one"), options), options[1]);
  assert.equal(category("missing dosa"), "MISSING_ITEM");
  assert.equal(category("wrong order"), "WRONG_ITEM");
  assert.equal(category("my lunch is late"), "LATE_ORDER");
  assert.equal(category("charged twice"), "PAYMENT_ISSUE");
});

test("typos preserve party, date and a corrected time with a campus filter", () => {
  const now = Date.parse("2026-12-24T12:00Z");
  const q = tableQuery("bokk tabel fr 4 tmrw 7", {}, now);
  assert.equal(q.hour, 7);
  assert.equal(q.party, 4);
  assert.equal(q.date, "2026-12-25");
  const edit = tableQuery("make it 8 and near Acharya", q, now);
  assert.equal(edit.hour, 8);
  assert.equal(edit.acharya, true);
  assert.equal(edit.party, 4);
  assert.equal(edit.date, q.date);
  assert.equal(tableQuery("pm", edit, now).time, "20:00");
  assert.equal(
    tableQuery(
      "make it 8",
      tableQuery("table for 4 tomorrow at 7pm", {}, now),
      now,
    ).time,
    "20:00",
  );
});
test("menu exclusions are separate from budget and positive search terms", () => {
  const query = ask("veg food undr 300 no paneer");
  assert.equal(query.budget, 300);
  assert.equal(query.quantity, 1);
  assert.equal(query.veg, true);
  assert.equal(query.text, "meal");
  assert.deepEqual(query.exclude, ["paneer"]);
  assert.equal(normalize("use my hostel adress"), "use my hostel address");
});
test("empty or malformed responses always yield a safe reply", async () => {
  const { safeAnswer, replyError } = await import("../src/askErrors.js");
  for (const v of [
    undefined,
    null,
    {},
    { text: "   " },
    { text: { detail: 1 } },
  ])
    assert.ok(safeAnswer(v).text.length > 4);
  for (const code of [400, 401, 404, 403, 409, 429, 502]) {
    const text = replyError({
      response: { status: code, data: { error: { message: { bad: 1 } } } },
    });
    assert.equal(typeof text, "string");
    assert.ok(text.trim());
  }
});
