import React, { useEffect, useState, useRef } from "react";
import { cache, session } from "./base";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
export function useStream(id) {
  const [live, online] = useState(false);
  useEffect(() => {
    const ctrl = new AbortController();
    const key = ["/orders/" + id, session()?.id];
    let timer,
      last = "";
    async function subscribe() {
      try {
        const res = await fetch("/api/orders/" + id + "/track", {
          signal: ctrl.signal,
          headers: {
            Authorization: "Bearer " + session().token,
            Accept: "text/event-stream",
            ...(last ? { "Last-Event-ID": last } : {}),
          },
        });
        if (!res.ok) {
          if ([401, 403, 404].includes(res.status)) return;
          throw Error("Live updates unavailable");
        }
        const reader = res.body
          .pipeThrough(new TextDecoderStream())
          .getReader();
        let buffer = "";
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += value;
          let items = buffer.replaceAll("\r", "").split("\n\n");
          buffer = items.pop();
          for (const item of items) {
            const lines = item.split("\n"),
              data = lines.find((line) => line.startsWith("data:"));
            if (!data) continue;
            const order = JSON.parse(data.slice(5));
            last = lines.find((line) => line.startsWith("id:"))?.slice(3) || "";
            if (!ctrl.signal.aborted)
              cache.setQueryData(key, (old) =>
                old ? { ...old, ...order } : undefined,
              );
            online(true);
            if (["CANCELLED", "DELIVERED"].includes(order.status)) {
              reader.cancel();
              return;
            }
          }
        }
      } catch (e) {
        if (e.name !== "AbortError")
          console.warn("Tracking disconnected", e.message);
      } finally {
        online(false);
      }
      if (!ctrl.signal.aborted) timer = setTimeout(subscribe, 1500);
    }
    subscribe();
    return () => {
      ctrl.abort();
      clearTimeout(timer);
    };
  }, [id]);
  return live;
}
export function LiveMap({ order: o }) {
  const ref = useRef(),
    map = useRef(),
    layer = useRef();
  useEffect(() => {
    const m = L.map(ref.current, {
      scrollWheelZoom: false,
      attributionControl: true,
    });
    map.current = m;
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      attribution:
        '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
    }).addTo(m);
    layer.current = L.layerGroup().addTo(m);
    return () => m.remove();
  }, []);
  useEffect(() => {
    const g = layer.current;
    g.clearLayers();
    const marker = (coord, text, k) =>
      L.marker(coord, {
        icon: L.divIcon({
          className: "pin " + k,
          html: "<b>" + text + "</b>",
          iconSize: [76, 26],
          iconAnchor: [38, 13],
        }),
      }).addTo(g);
    const dest = [o.lat, o.lng],
      pickup = [o.pickup_lat, o.pickup_lng],
      points = [pickup, dest];
    if (o.rider_location) {
      const rider = [o.rider_location.lat, o.rider_location.lng];
      marker(rider, "Rider", "rider-pin");
      points.unshift(rider);
      if (o.status === "PICKED_UP") points.splice(1, 1);
    }
    if (o.status !== "PICKED_UP") marker(pickup, "Kitchen", "kitchen-pin");
    marker(dest, "You", "home-pin");
    L.polyline(points, { color: "#ec343c", weight: 3, dashArray: "6,8" }).addTo(
      g,
    );
    map.current.fitBounds(points, {
      padding: [48, 36],
      maxZoom: 16,
      animate: false,
    });
  }, [o.lat, o.lng, o.status, o.rider_location?.timestamp]);
  return <div className="map" ref={ref} aria-label="Delivery map" />;
}
