import React, { useContext, createContext, useEffect, useRef } from "react";
import axios from "axios";
import { QueryClient, useQuery } from "@tanstack/react-query";
import {
  X,
  LoaderCircle,
  Heart,
  ChevronLeft,
  Check,
  Minus,
  Plus,
} from "lucide-react";
import { useNavigate } from "react-router-dom";
export const session = () =>
  JSON.parse(sessionStorage.getItem("tomato") || "null");
export const api = axios.create({ baseURL: "/api", timeout: 15000 });
api.interceptors.request.use((c) => {
  if (session()?.token) c.headers.Authorization = "Bearer " + session().token;
  return c;
});
export const cache = new QueryClient({
  defaultOptions: { queries: { retry: false, staleTime: 8000 } },
});
export function useApi(path, interval = false, enabled = true) {
  return useQuery({
    queryKey: [path, session()?.id],
    queryFn: async () => (await api.get(path)).data,
    enabled: !!enabled,
    refetchInterval: interval,
  });
}
export const message = (e) =>
  e.response?.data?.error?.message || e.message || "Please try again";
export const Context = createContext(null);
export const useApp = () => useContext(Context);
export const money = (n) =>
  "₹" + Number(n).toLocaleString("en-IN", { maximumFractionDigits: 2 });
export const names = {
  biryani: "Biryani",
  pizza: "Pizza",
  burger: "Burgers",
  curry: "North Indian",
  dosa: "South Indian",
  noodles: "Chinese",
  rolls: "Rolls",
  cake: "Desserts",
  momos: "Momos",
  salad: "Healthy",
  coffee: "Coffee",
  pasta: "Pasta",
};
export const locations = [
  { address: "Indiranagar", lat: 12.9784, lng: 77.6408 },
  { address: "Koramangala", lat: 12.9352, lng: 77.6245 },
  { address: "MG Road", lat: 12.975, lng: 77.606 },
  { address: "Church Street", lat: 12.9738, lng: 77.604 },
  { address: "Richmond Town", lat: 12.961, lng: 77.6005 },
  { address: "Jayanagar", lat: 12.929, lng: 77.582 },
];
export function Food({ id, cut = false, style = {} }) {
  const i = Math.max(0, Object.keys(names).indexOf(id));
  return (
    <div
      role="img"
      aria-label={names[id] || "Food"}
      className={cut ? "cut" : "food"}
      style={{
        backgroundPosition:
          ((i % 4) * 100) / 3 + "% " + Math.floor(i / 4) * 50 + "%",
        ...style,
      }}
    />
  );
}
export function Modal({ title, close, children }) {
  const ref = useRef();
  useEffect(() => {
    ref.current.showModal();
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = "";
    };
  }, []);
  return (
    <dialog
      ref={ref}
      onCancel={close}
      onMouseDown={(e) => {
        if (e.target === ref.current) close();
      }}
      aria-label={title}
    >
      <div className="modal">
        <div className="between mb-5">
          <h2>{title}</h2>
          <button className="circle" onClick={close} aria-label="Close">
            <X size={19} />
          </button>
        </div>
        {children}
      </div>
    </dialog>
  );
}
export function Status({ q, children }) {
  if (q.isPending)
    return (
      <div className="empty">
        <LoaderCircle className="animate-spin" aria-label="Loading" />
      </div>
    );
  if (q.error)
    return (
      <div className="empty">
        {message(q.error)}
        <button className="pill" onClick={() => q.refetch()}>
          Try again
        </button>
      </div>
    );
  return children;
}
export function Empty({
  title,
  detail,
  action = "Explore restaurants",
  go = "/",
}) {
  const nav = useNavigate();
  return (
    <div className="empty">
      <img width="54" src="/tomato.svg" alt="" />
      <h2>{title}</h2>
      {detail && <p>{detail}</p>}
      {action && (
        <button className="primary" onClick={() => nav(go)}>
          {action}
        </button>
      )}
    </div>
  );
}
export function Back({ to = "/", label = "Back to restaurants" }) {
  const nav = useNavigate();
  return (
    <button className="back" onClick={() => nav(to)}>
      <ChevronLeft size={17} />
      {label}
    </button>
  );
}
export function Fav({ id }) {
  const { favorites, guard, run } = useApp();
  const active = favorites.some((x) => x.restaurant_id === id);
  return (
    <button
      className={"favorite " + (active ? "saved" : "")}
      aria-label={active ? "Remove from favourites" : "Save to favourites"}
      onClick={() =>
        guard(() =>
          run(
            () => api.post("/favorites/" + id),
            active ? "Removed from favourites" : "Saved to favourites",
          ),
        )
      }
    >
      <Heart
        size={19}
        strokeWidth={2}
        fill={active ? "currentColor" : "none"}
      />
    </button>
  );
}
export function Qty({ id, max = false }) {
  const { cart, guard, run, busy } = useApp();
  const n = cart.find((x) => x.item_id === id)?.quantity || 0;
  function change(quantity) {
    guard(() =>
      run(async () => {
        try {
          await api.put("/cart", { item_id: id, quantity });
        } catch (e) {
          if (e.response?.status !== 409) throw e;
          if (
            window.confirm(
              "Start a new cart? This replaces your items from another restaurant.",
            )
          )
            await api.put("/cart", { item_id: id, quantity, replace: true });
        }
      }),
    );
  }
  if (n === 0)
    return (
      <button disabled={max || busy} className="add" onClick={() => change(1)}>
        Add <Plus size={15} />
      </button>
    );
  return (
    <div className="qty">
      <button
        disabled={busy}
        aria-label="Decrease quantity"
        onClick={() => change(n - 1)}
      >
        <Minus size={15} />
      </button>
      {n}
      <button
        disabled={n >= 50 || busy}
        aria-label="Increase quantity"
        onClick={() => change(n + 1)}
      >
        <Plus size={15} />
      </button>
    </div>
  );
}
export function Field({ label, ...props }) {
  return (
    <label className="field">
      {label}
      <input {...props} />
    </label>
  );
}
export function Option({ label, active, choose }) {
  return (
    <button className={"option " + (active ? "selected" : "")} onClick={choose}>
      {label}
      {active && <Check size={17} />}
    </button>
  );
}
export const title = (s) =>
  s
    .toLowerCase()
    .replaceAll("_", " ")
    .replace(/^./, (c) => c.toUpperCase());
export function Tag({ status }) {
  return <span className={"tag " + status}>{title(status)}</span>;
}
