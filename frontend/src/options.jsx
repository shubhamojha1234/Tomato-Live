import React, { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, useApi, useApp, money, Modal, Status, Back, title } from "./base";
import { HeartPulse, MapPin } from "lucide-react";
const labels = ["Reusable", "Plastic-free", "Compostable", "Sealed"];
export function eligible(x, healthy, pack) {
  return (
    (!healthy ||
      (x.calories != null &&
        x.protein_g != null &&
        x.calories <= 500 &&
        x.protein_g >= 15 &&
        x.available)) &&
    (!pack || (x.packaging === pack && x.available))
  );
}
export function Filters() {
  const { healthy, setHealthy, pack, setPack } = useApp();
  return (
    <div className="stack discovery-tools">
      <div className="tools">
        <button
          className={"pill " + (healthy ? "fresh" : "")}
          role="switch"
          aria-checked={healthy}
          onClick={() => setHealthy(!healthy)}
        >
          <HeartPulse size={17} />
          Healthy Mode
        </button>
        <select
          aria-label="Packaging"
          className="pill"
          value={pack}
          onChange={(e) => setPack(e.target.value)}
        >
          <option value="">All packaging</option>
          {labels.map((l) => (
            <option key={l}>{l}</option>
          ))}
        </select>
      </div>
      {healthy && (
        <p className="small">
          Restaurant reports per serving · Up to 500 kcal and at least 15 g
          protein. Dishes with unavailable values are hidden.
        </p>
      )}
    </div>
  );
}
export function MorePicks({ rows }) {
  const picks = rows.filter((i) => i.protein_g >= 20).slice(0, 6),
    eco = rows
      .filter((i) =>
        ["Reusable", "Plastic-free", "Compostable"].includes(i.packaging),
      )
      .slice(0, 6);
  return [
    [picks, "20 g+ protein"],
    [eco, "Packaging picks"],
  ].map(([list, label]) =>
    list.length ? (
      <section className="stack menu-tools" key={label}>
        <h2>{label}</h2>
        <div className="tools">
          {list.map((i) => (
            <Link
              className="pill"
              key={i.id}
              to={"/restaurants/" + i.restaurant_id + "?dish=" + i.id}
            >
              {i.name} · {money(i.price)} · {i.restaurant}
            </Link>
          ))}
        </div>
      </section>
    ) : null,
  );
}
export function Facts({ x }) {
  return (
    <div className="small">
      {x.addon && (
        <p>
          Includes {x.addon} (+{money(x.addon_price)})
        </p>
      )}
      {x.remaining != null && <b>{x.remaining} left · </b>}
      {x.packaging || "Packaging unavailable"}
      <p>
        {x.calories == null && x.protein_g == null
          ? "Nutrition unavailable"
          : (x.calories == null
              ? "Calories unavailable"
              : x.calories + " kcal") +
            " · " +
            (x.protein_g == null
              ? "Protein unavailable"
              : x.protein_g + " g protein") +
            " per serving"}
      </p>
    </div>
  );
}
export function Info({ r }) {
  return (
    <>
      <div className="tools">
        <a
          className="pill"
          rel="noreferrer"
          target="_blank"
          href={
            "https://www.google.com/maps/dir/?api=1&destination=" +
            r.lat +
            "," +
            r.lng
          }
        >
          <MapPin size={16} />
          Directions
        </a>
        <small>{r.contact || "Contact unavailable"}</small>
      </div>
      {r.photo_url && (
        <img
          className="kitchen-photo"
          referrerPolicy="no-referrer"
          src={r.photo_url}
          alt={r.name}
          onError={(e) => (e.target.hidden = true)}
        />
      )}
    </>
  );
}
export function Options({ item: x, profile = false }) {
  const [open, set] = useState(false),
    { run, busy } = useApp();
  function save(e) {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.target)),
      path = "/restaurant/menu/" + x.id;
    const number = (v) => (v === "" ? null : +v);
    run(async () => {
      if (profile) await api.put("/restaurant/profile", f);
      else if (f.size)
        await api.post(path + "/variants", {
          ...f,
          veg: !!f.veg,
          extra: number(f.extra),
        });
      else
        await api.put(path + "/facts", {
          calories: number(f.calories),
          protein_g: number(f.protein_g),
          stock: f.stock == null ? null : number(f.stock),
          packaging: f.packaging,
        });
      set(false);
    }, "Saved");
  }
  return (
    <>
      <button className="textbtn" onClick={() => set(true)}>
        {profile ? "Photo & contact" : "Options & stock"}
      </button>
      {open && (
        <Modal title={x.name} close={() => set(false)}>
          {profile ? (
            <form onSubmit={save} className="stack">
              <label className="field">
                Public contact
                <input name="contact" maxLength={50} defaultValue={x.contact} />
              </label>
              <label className="field">
                Photo URL (HTTPS)
                <input
                  type="url"
                  name="photo"
                  pattern="https://.*"
                  defaultValue={x.photo_url}
                />
              </label>
              <button className="primary" disabled={busy}>
                Save profile
              </button>
            </form>
          ) : (
            <div className="stack">
              <form onSubmit={save} className="stack">
                <p>Per serving · Leave unknown values blank.</p>
                <div className="pair">
                  <label className="field">
                    Calories (kcal)
                    <input
                      name="calories"
                      type="number"
                      min="0"
                      defaultValue={x.calories}
                    />
                  </label>
                  <label className="field">
                    Protein (g)
                    <input
                      name="protein_g"
                      type="number"
                      step=".01"
                      min="0"
                      defaultValue={x.protein_g}
                    />
                  </label>
                </div>
                <label className="field">
                  Packaging label
                  <select name="packaging" defaultValue={x.packaging || ""}>
                    <option value="">Unavailable</option>
                    {labels.map((l) => (
                      <option key={l}>{l}</option>
                    ))}
                  </select>
                </label>
                {x.stock_id && (
                  <label className="field">
                    Size stock (shared with add-on)
                    <input
                      name="stock"
                      required
                      type="number"
                      min="0"
                      defaultValue={x.remaining}
                    />
                  </label>
                )}
                <button className="pill" disabled={busy}>
                  Save dish facts
                </button>
              </form>
              {!x.parent_item && (
                <form onSubmit={save} className="stack">
                  <h3>New size or variant</h3>
                  <input
                    aria-label="Variant"
                    name="size"
                    required
                    placeholder="Large, spicy or family size"
                  />
                  <div className="pair">
                    <label className="field">
                      Price ₹
                      <input
                        name="price"
                        type="number"
                        required
                        min=".01"
                        step=".01"
                      />
                    </label>
                    <label className="field">
                      Stock
                      <input name="stock" required type="number" min="0" />
                    </label>
                  </div>
                  <div className="pair">
                    <label className="field">
                      Optional add-on
                      <input name="addon" />
                    </label>
                    <label className="field">
                      Extra ₹
                      <input name="extra" type="number" min=".01" step=".01" />
                    </label>
                  </div>
                  <label>
                    <input name="veg" type="checkbox" /> All options are
                    vegetarian
                  </label>
                  <button className="primary" disabled={busy}>
                    Create variant
                  </button>
                </form>
              )}
            </div>
          )}
        </Modal>
      )}
    </>
  );
}
