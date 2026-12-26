import { Group } from "./groups";
import { Combined } from "./combined";
import React, { useEffect, useState, useRef } from "react";
import { createRoot } from "react-dom/client";
import {
  BrowserRouter,
  Link,
  Routes,
  Route,
  Navigate,
  useNavigate,
  useLocation,
} from "react-router-dom";
import { QueryClientProvider } from "@tanstack/react-query";
import {
  MapPin,
  ChevronDown,
  Search,
  ShoppingBag,
  UserRound,
  X,
  ArrowRight,
  LocateFixed,
  Heart,
  LogOut,
  History,
  ChefHat,
  Bike,
  LayoutDashboard,
  ChevronRight,
  RefreshCw,
} from "lucide-react";
import {
  session,
  api,
  cache,
  useApi,
  message,
  Context,
  useApp,
  locations,
  Modal,
  Field,
  Option,
  Empty,
  title,
} from "./base";
import { Discover, Restaurant, Checkout, Orders, Order } from "./shop";
import { Kitchen, Rider, Admin } from "./dashboards";
import "@fontsource-variable/dm-sans";
import "@fontsource-variable/plus-jakarta-sans";
import "./style.css";

const AskTomato = React.lazy(() => import("./AskTomato"));

function Auth() {
  const { modal, setModal, login, config, busy, catalog } = useApp();
  const [join, setJoin] = useState(false),
    [role, setRole] = useState("CUSTOMER"),
    [kitchen, setKitchen] = useState(localStorage.lastKitchen || "kitchen-01");
  function submit(e) {
    e.preventDefault();
    login(
      "/auth/" + (join ? "register" : "login"),
      Object.fromEntries(new FormData(e.target)),
    );
  }
  return (
    <Modal
      title={
        modal === "demo"
          ? "Try a demo account"
          : join
            ? "Create your account"
            : "Sign in"
      }
      close={() => setModal("")}
    >
      {modal === "demo" ? (
        <div className="stack">
          <p>
            Choose a role to explore the live order flow. Demo accounts share
            data.
          </p>
          {Object.entries({
            CUSTOMER: UserRound,
            RESTAURANT: ChefHat,
            RIDER: Bike,
            ADMIN: LayoutDashboard,
          }).map(([r, Icon]) => (
            <div key={r}>
              <button
                className="option"
                disabled={busy}
                onClick={() =>
                  login("/auth/demo?role=" + r + "&kitchen=" + kitchen, {})
                }
              >
                <span className="flex gap-3">
                  <Icon size={20} />
                  {title(r)}
                </span>
                <ArrowRight size={18} />
              </button>
              {r === "RESTAURANT" && (
                <select
                  aria-label="Demo restaurant"
                  value={kitchen}
                  onChange={(e) => setKitchen(e.target.value)}
                >
                  {catalog.data
                    ?.filter((x) => x.id.startsWith("kitchen-"))
                    .map((x) => (
                      <option key={x.id} value={x.id}>
                        {x.name}
                      </option>
                    ))}
                </select>
              )}
            </div>
          ))}
          <button className="textbtn" onClick={() => setModal("auth")}>
            Use email and password
          </button>
        </div>
      ) : (
        <>
          <form className="stack" onSubmit={submit}>
            {join && (
              <>
                <Field label="Name" name="name" maxLength={80} required />
                <label className="field">
                  Account type
                  <select
                    name="role"
                    value={role}
                    onChange={(e) => setRole(e.target.value)}
                  >
                    {["CUSTOMER", "RESTAURANT", "RIDER"].map((r) => (
                      <option key={r} value={r}>
                        {title(r)}
                      </option>
                    ))}
                  </select>
                </label>
              </>
            )}
            <Field
              label="Email address"
              name="email"
              type="email"
              autoComplete="email"
              required
            />
            <Field
              label="Password"
              type="password"
              name="password"
              minLength={8}
              maxLength={72}
              autoComplete={join ? "new-password" : "current-password"}
              required
            />
            <button disabled={busy} className="primary">
              {join ? "Create account" : "Sign in"} <ArrowRight size={17} />
            </button>
            <button
              type="button"
              className="textbtn"
              onClick={() => setJoin(!join)}
            >
              {join
                ? "Already registered? Sign in"
                : "New to Tomato? Create an account"}
            </button>
          </form>
          {config?.demo && (
            <button className="pill wide mt-5" onClick={() => setModal("demo")}>
              Try a demo account <ChevronRight size={16} />
            </button>
          )}
        </>
      )}
    </Modal>
  );
}
function Place() {
  const { place, savePlace, setModal, notify } = useApp();
  const [custom, setCustom] = useState({ ...place });
  function locate() {
    if (!navigator.geolocation) return notify("Location services unavailable");
    navigator.geolocation.getCurrentPosition(
      ({ coords }) =>
        setCustom({
          lat: coords.latitude,
          lng: coords.longitude,
          address: "Current location",
        }),
      () =>
        notify(
          "Location unavailable. Enter your address and coordinates below.",
        ),
    );
  }
  return (
    <Modal title="Delivery location" close={() => setModal("")}>
      <button className="textbtn mb-4" onClick={locate}>
        <LocateFixed size={17} />
        Use my current location
      </button>
      <div className="grid grid-cols-2 gap-2">
        {locations.map((p) => (
          <Option
            key={p.address}
            label={p.address}
            active={p.address === place.address}
            choose={() => savePlace(p)}
          />
        ))}
      </div>
      <hr />
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault();
          savePlace({ ...custom, lat: +custom.lat, lng: +custom.lng });
        }}
      >
        <Field
          label="Street address or apartment"
          required
          value={custom.address}
          maxLength={240}
          onChange={(e) => setCustom({ ...custom, address: e.target.value })}
        />
        <div className="flex gap-3">
          {["lat", "lng"].map((k, i) => (
            <Field
              key={k}
              type="number"
              required
              step="any"
              min={i ? -180 : -85}
              max={i ? 180 : 85}
              label={i ? "Longitude" : "Latitude"}
              value={custom[k]}
              onChange={(e) => setCustom({ ...custom, [k]: e.target.value })}
            />
          ))}
        </div>
        <button className="primary">Save address</button>
      </form>
    </Modal>
  );
}
function Profile() {
  const { user, logout, setModal, run, config, setUser } = useApp(),
    nav = useNavigate();
  return (
    <Modal title="My account" close={() => setModal("")}>
      <p className="mb-5">{title(user.role)} account</p>
      <form
        className="flex gap-2 items-end mb-6"
        onSubmit={(e) => {
          e.preventDefault();
          const name = e.target.elements.name.value;
          run(async () => {
            await api.put("/me", { name });
            setUser({ ...user, name });
          }, "Name updated");
        }}
      >
        <Field label="Name" name="name" required defaultValue={user.name} />
        <button className="primary">Save</button>
      </form>
      <div className="stack">
        {user.role === "CUSTOMER" && (
          <>
            <button
              className="pill"
              onClick={() => {
                nav("/orders");
                setModal("");
              }}
            >
              <History size={17} />
              My orders
            </button>
            <button
              className="pill"
              onClick={() => {
                nav("/saved");
                setModal("");
              }}
            >
              <Heart size={17} />
              Favourites
            </button>
            <button className="pill" onClick={() => setModal("place")}>
              <MapPin size={17} />
              Delivery address
            </button>
          </>
        )}
        {config?.demo && (
          <button className="pill" onClick={() => setModal("demo")}>
            <RefreshCw size={17} />
            Switch demo role
          </button>
        )}
        <button className="textbtn" onClick={logout}>
          <LogOut size={16} /> Sign out
        </button>
      </div>
    </Modal>
  );
}
function Header() {
  const { user, place, setModal, count, search, setSearch, veg, setVeg, cart } =
      useApp(),
    nav = useNavigate(),
    { pathname, search: query } = useLocation();
  const pickup = new URLSearchParams(query).get("pickup");
  const cartPath =
    pickup &&
    cart.length &&
    pathname === "/restaurants/" + cart[0].restaurant_id
      ? "/cart?pickup=" + encodeURIComponent(pickup)
      : "/cart";
  const shop = !user || user.role === "CUSTOMER";
  return (
    <header>
      <div className="wrap navbar">
        <Link
          className="brand"
          to="/"
          onClick={() => {
            setSearch("");
            window.scrollTo(0, 0);
          }}
        >
          <img src="/tomato.svg" alt="" />
          tomato<span>LIVE</span>
        </Link>
        {shop ? (
          <>
            <button className="location" onClick={() => setModal("place")}>
              <MapPin size={21} className="red" />
              <span>
                <strong>{place.address}</strong>
                <small>Bengaluru, Karnataka</small>
              </span>
              <ChevronDown size={15} strokeWidth={2.5} />
            </button>
            <div className="store-search">
              <div className="searchbar">
                <Search size={20} />
                <input
                  value={search}
                  onChange={(e) => {
                    setSearch(e.target.value);
                    if (pathname !== "/") nav("/");
                  }}
                  placeholder="Search for restaurants or dishes"
                  aria-label="Search for restaurants or dishes"
                />
                {search && (
                  <button
                    aria-label="Clear search"
                    onClick={() => setSearch("")}
                  >
                    <X size={17} />
                  </button>
                )}
              </div>
              {(pathname === "/" ||
                pathname === "/saved" ||
                pathname.startsWith("/restaurants/")) && (
                <button
                  className="veg-switch"
                  role="switch"
                  aria-checked={veg}
                  onClick={() => setVeg(!veg)}
                >
                  <span className="veg-symbol" aria-hidden="true" /> Veg Mode{" "}
                  <span className="switch-track" aria-hidden="true" />
                </button>
              )}
            </div>
          </>
        ) : (
          <b className="flex-1 muted">{title(user.role)} dashboard</b>
        )}
        <div className="actions">
          {user && shop && (
            <Link to="/orders" className="orders-link" aria-label="Orders">
              <History size={21} />
            </Link>
          )}
          <button
            className="profile"
            aria-label={user ? "My account" : "Sign in"}
            onClick={() => setModal(user ? "profile" : "auth")}
          >
            <UserRound size={21} />
            <span>{user ? user.name.split(" ")[0] : "Sign in"}</span>
          </button>
          {shop && (
            <Link to={cartPath} className="cart">
              <ShoppingBag size={19} />
              <span>Cart</span>
              {count > 0 && <em>{count}</em>}
            </Link>
          )}
        </div>
      </div>
    </header>
  );
}
const placeKey = (user) => "tomato.place." + (user?.id || "guest");
const vegKey = (user) => "tomato.veg." + (user?.id || "guest");
function App() {
  const [user, updateUser] = useState(session),
    [modal, setModal] = useState(""),
    [toast, notify] = useState(""),
    [busy, setBusy] = useState(false),
    [search, setSearch] = useState("");
  const [veg, setVeg] = useState(
    () => localStorage.getItem(vegKey(user)) === "true",
  );
  useEffect(() => {
    localStorage.setItem(vegKey(user), String(veg));
  }, [veg, user?.id]);
  const [healthy, setHealthy] = useState(false),
    [pack, setPack] = useState("");
  const [place, setPlace] = useState(
    () =>
      JSON.parse(localStorage.getItem(placeKey(user)) || "null") ||
      locations[0],
  );
  const customer = user?.role === "CUSTOMER",
    nav = useNavigate(),
    { pathname } = useLocation();
  const catalog = useApi("/restaurants"),
    config = useApi("/config").data,
    cart = useApi("/cart", false, customer).data || [],
    favorites = useApi("/favorites", false, customer).data || [];
  const count = cart.reduce((n, x) => n + x.quantity, 0);
  useEffect(() => {
    window.scrollTo(0, 0);
    if (pathname !== "/") setSearch("");
  }, [pathname]);
  useEffect(() => {
    if (toast) {
      const t = setTimeout(() => notify(""), 3600);
      return () => clearTimeout(t);
    }
  }, [toast]);
  function setUser(u) {
    if (u) sessionStorage.setItem("tomato", JSON.stringify(u));
    else sessionStorage.removeItem("tomato");
    if (user?.id !== u?.id) {
      setVeg(localStorage.getItem(vegKey(u)) === "true");
      setHealthy(false);
      setPack("");
      setPlace(
        JSON.parse(localStorage.getItem(placeKey(u)) || "null") || locations[0],
      );
    }
    updateUser(u);
  }
  useEffect(() => {
    const id = api.interceptors.response.use(undefined, (e) => {
      if (
        e.response?.status === 401 &&
        session() &&
        !e.config.url.startsWith("/auth/")
      ) {
        setUser(null);
        notify("Session expired. Sign in to continue.");
        setModal("auth");
        nav("/");
      }
      return Promise.reject(e);
    });
    return () => api.interceptors.response.eject(id);
  }, []);
  async function run(fn, success) {
    setBusy(true);
    try {
      await fn();
      await cache.invalidateQueries();
      if (success) notify(success);
      return true;
    } catch (e) {
      notify(message(e));
      return false;
    } finally {
      setBusy(false);
    }
  }
  function guard(fn) {
    if (customer) return fn();
    setModal("auth");
  }
  function login(path, body) {
    run(async () => {
      const u = (await api.post(path, body)).data;
      cache.clear();
      setUser(u);
      setModal("");
      if (u.role === "CUSTOMER") {
        const { data } = await api.get("/me");
        if (data.address) {
          const p = { address: data.address, lat: data.lat, lng: data.lng };
          setPlace(p);
          localStorage.setItem(placeKey(u), JSON.stringify(p));
        }
      }
      if (u.role !== "CUSTOMER" || pathname.startsWith("/dashboard")) nav("/");
      notify("Welcome, " + u.name);
    });
  }
  function logout() {
    run(async () => {
      await api.post("/auth/logout");
      setUser(null);
      cache.clear();
      setModal("");
      nav("/");
    });
  }
  function syncProfile(data) {
    if (session()?.id !== data.id || data.id !== user?.id) return;
    if (data.name !== user.name) setUser({ ...user, name: data.name });
    if (data.address) {
      const p = { address: data.address, lat: data.lat, lng: data.lng };
      setPlace(p);
      localStorage.setItem(placeKey(user), JSON.stringify(p));
    }
  }
  useEffect(() => {
    if (customer)
      api
        .get("/me")
        .then((r) => syncProfile(r.data))
        .catch(() => {});
  }, [user?.id]);
  function savePlace(p) {
    run(async () => {
      if (customer)
        await api.put("/me", {
          name: user.name,
          address: p.address,
          location: { lat: p.lat, lng: p.lng },
        });
      localStorage.setItem(placeKey(user), JSON.stringify(p));
      setPlace(p);
      setModal("");
    }, "Delivery address updated");
  }
  const dashboard = {
    RESTAURANT: <Kitchen />,
    RIDER: <Rider />,
    ADMIN: <Admin />,
  }[user?.role];
  return (
    <Context.Provider
      value={{
        user,
        setUser,
        modal,
        setModal,
        place,
        savePlace,
        syncProfile,
        busy,
        run,
        notify,
        login,
        logout,
        guard,
        catalog,
        veg,
        setVeg,
        healthy,
        setHealthy,
        pack,
        setPack,
        config,
        cart,
        count,
        favorites,
        search,
        setSearch,
      }}
    >
      <Header />
      {customer && (
        <React.Suspense fallback={null}>
          <AskTomato key={user.id} />
        </React.Suspense>
      )}
      <main className="wrap">
        {dashboard ? (
          <Routes>
            <Route path="/" element={dashboard} />
            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        ) : (
          <Routes>
            <Route path="/" element={<Discover key="all" />} />
            <Route path="/restaurants/:id" element={<Restaurant />} />
            <Route path="/group/:link" element={<Group />} />
            <Route path="/cart" element={<Checkout />} />
            {customer && (
              <>
                <Route path="/combined/:id?" element={<Combined />} />
                <Route path="/saved" element={<Discover key="saved" saved />} />
                <Route path="/orders" element={<Orders />} />
                <Route path="/orders/:id" element={<Order />} />
              </>
            )}
            <Route
              path="*"
              element={
                <Empty
                  title="Page unavailable"
                  detail="Sign in with the right account or return to the menu."
                />
              }
            />
          </Routes>
        )}
      </main>
      <footer className="wrap between">
        <span>© Tomato Live</span>
        <div className="flex gap-5">
          {config?.demo && (
            <button onClick={() => setModal("demo")}>Demo accounts</button>
          )}
          <a href="/docs" target="_blank" rel="noreferrer">
            API docs
          </a>
        </div>
      </footer>
      {["auth", "demo"].includes(modal) && <Auth />}
      {modal === "profile" && <Profile />}
      {modal === "place" && <Place />}
      {toast && <Toast text={toast} close={() => notify("")} />}
    </Context.Provider>
  );
}
function Toast({ text, close }) {
  const ref = useRef();
  useEffect(() => {
    ref.current.showPopover?.();
  }, [text]);
  return (
    <button
      ref={ref}
      popover="manual"
      role="status"
      className="toast"
      onClick={close}
    >
      {text}
    </button>
  );
}
createRoot(document.getElementById("root")).render(
  <QueryClientProvider client={cache}>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </QueryClientProvider>,
);
