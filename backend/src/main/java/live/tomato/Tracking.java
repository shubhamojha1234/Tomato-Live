package live.tomato;

import static live.tomato.Security.*;

import jakarta.servlet.http.HttpServletResponse;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
class OrderTools {
  final OrderStore orders;
  final Locations gps;
  final Db db;
  final double speed;

  OrderTools(OrderStore orders, Locations gps, Db db, @Value("${TRAVEL_KMH:22}") double speed) {
    this.orders = orders;
    this.gps = gps;
    this.db = db;
    this.speed = speed;
    if (speed <= 0) throw new IllegalArgumentException("Travel speed must be positive");
  }

  Map<String, Object> getOrderDetails(String id) {
    return orders.read(id);
  }

  String getPaymentStatus(Map<String, Object> order) {
    return (String) order.get("payment_status");
  }

  Locations.Position getRiderLocation(Map<String, Object> order) {
    if (order.get("pickup_slot_id") != null
        || Set.of("DELIVERED", "CANCELLED").contains(order.get("status"))) return null;
    return gps.current((String) order.get("rider_id"));
  }

  List<Map<String, Object>> getOrderStatusHistory(String id) {
    return db.rows("select status,at from order_history where order_id=? order by id", id);
  }

  static double km(double a, double b, double c, double d) {
    double h =
        Math.pow(Math.sin(Math.toRadians(c - a) / 2), 2)
            + Math.cos(Math.toRadians(a))
                * Math.cos(Math.toRadians(c))
                * Math.pow(Math.sin(Math.toRadians(d - b) / 2), 2);
    return 12742 * Math.asin(Math.sqrt(Math.min(1, h)));
  }

  static long age(Map<String, Object> o) {
    return Duration.between(((java.sql.Timestamp) o.get("updated_at")).toInstant(), Instant.now())
        .toMinutes();
  }

  // Same speed and road-distance factor as the live ETA, plus time to reach the kitchen.
  int dispatchLeadMinutes(double a, double b, double lat, double lng) {
    return 3 + (int) Math.ceil(60 * 1.25 * km(a, b, lat, lng) / speed);
  }

  Integer getDeliveryETA(Map<String, Object> o, Locations.Position rider) {
    if (o.get("pickup_slot_id") != null || Boolean.TRUE.equals(o.get("dispatch_waiting")))
      return null;
    String status = (String) o.get("status");
    if ("DELIVERED".equals(status)) return 0;
    if ("CANCELLED".equals(status)
        || !"SUCCEEDED".equals(getPaymentStatus(o))
        || o.get("rider_id") != null && rider == null) return null;
    double lat = (double) o.get("lat"),
        lng = (double) o.get("lng"),
        a = (double) o.get("pickup_lat"),
        b = (double) o.get("pickup_lng");
    double distance = km(a, b, lat, lng);
    long waiting =
        switch (status) {
          case "PLACED", "ACCEPTED" -> Math.max(1, (int) o.get("prep_minutes") - age(o));
          case "READY" -> rider == null ? 3 : 1;
          default -> 0;
        };
    if (rider != null)
      distance =
          "PICKED_UP".equals(status)
              ? km(rider.lat(), rider.lng(), lat, lng)
              : distance + km(rider.lat(), rider.lng(), a, b);
    return Math.max(1, (int) Math.ceil(waiting + 60 * 1.25 * distance / speed));
  }

  Map<String, Object> snapshot(String id) {
    var o = getOrderDetails(id);
    var location = getRiderLocation(o);
    o.put("rider_location", location);
    o.put("eta_minutes", getDeliveryETA(o, location));
    o.put("history", getOrderStatusHistory(id));
    return o;
  }
}

@RestController
class Tracking {
  final OrderStore orders;
  final OrderTools tools;
  final Db db;

  Tracking(OrderStore orders, OrderTools tools, Db db) {
    this.orders = orders;
    this.tools = tools;
    this.db = db;
  }

  record Listener(SseEmitter stream, String user, long version, Instant expires) {}

  static class Channel {
    final Set<Listener> clients = ConcurrentHashMap.newKeySet();
    volatile Map<String, Object> last;
    long sent;
  }

  final ConcurrentMap<String, Channel> channels = new ConcurrentHashMap<>();

  @GetMapping(value = "/api/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  SseEmitter track(@PathVariable String id, HttpServletResponse response) {
    allow("CUSTOMER", "ADMIN");
    orders.authorize(orders.read(id));
    response.setHeader("X-Accel-Buffering", "no");
    response.setHeader("Cache-Control", "no-cache, no-transform");
    var emitter = new SseEmitter(1800000L);
    var client =
        new Listener(
            emitter, me(), ((Number) jwt().getClaim("ver")).longValue(), jwt().getExpiresAt());
    channels.compute(
        id,
        (key, ch) -> {
          if (ch == null) ch = new Channel();
          ch.clients.add(client);
          ch.last = null;
          return ch;
        });
    Runnable remove =
        () ->
            channels.computeIfPresent(
                id,
                (key, ch) -> {
                  ch.clients.remove(client);
                  return ch.clients.isEmpty() ? null : ch;
                });
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError(e -> remove.run());
    return emitter;
  }

  // One authoritative read per watched order, across tabs. No work for unwatched orders.
  @Scheduled(fixedDelay = 600)
  public void push() {
    channels.forEach(
        (id, ch) -> {
          try {
            var o = tools.snapshot(id);
            long now = System.currentTimeMillis();
            boolean changed = !o.equals(ch.last);
            if (!changed && now - ch.sent < 12000) return;
            ch.last = o;
            ch.sent = now;
            for (var client : ch.clients) {
              var s = client.stream();
              try {
                if (Instant.now().isAfter(client.expires)
                    || db.count(
                            "select count(*) from users where id=? and version=?",
                            client.user,
                            client.version)
                        == 0) {
                  s.complete();
                  continue;
                }
                if (changed) {
                  s.send(
                      SseEmitter.event()
                          .name("tracking")
                          .id(Long.toString(now))
                          .reconnectTime(1500)
                          .data(o));
                  if (Set.of("DELIVERED", "CANCELLED").contains(o.get("status"))) s.complete();
                } else s.send(SseEmitter.event().comment("keepalive"));
              } catch (java.io.IOException | IllegalStateException e) {
                s.completeWithError(e);
              }
            }
          } catch (RuntimeException e) {
            LoggerFactory.getLogger(Tracking.class).warn("Cannot refresh stream {}", id, e);
          }
        });
  }
}
