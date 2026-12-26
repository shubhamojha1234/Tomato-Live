package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import jakarta.validation.*;
import jakarta.validation.constraints.*;
import java.math.*;
import java.security.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
class OrderStore {
  final Db db;

  OrderStore(Db db) {
    this.db = db;
  }

  static final String SUMMARY =
      """
select o.id,o.gift_recipient,o.gift_note,o.discount,o.pass_id,o.credit_id,o.promo_id,o.batch_id,o.customer_id,o.restaurant_id,o.status,o.created_at,o.updated_at,o.subtotal,o.delivery_fee,o.tax,o.total,
o.pickup_slot_id,s.starts_at pickup_time,case when s.id is not null then 'PICKUP'
when w.id is not null then 'SCHEDULED_DELIVERY' else 'DELIVERY' end fulfillment,
o.delivery_slot_id,w.starts_at delivery_start,w.ends_at delivery_end,o.dispatch_at,
coalesce(o.status in ('PLACED','ACCEPTED','READY') and o.dispatch_at>clock_timestamp(),false) dispatch_waiting,
o.address,o.lat,o.lng,u.name restaurant,r.image,r.prep_minutes,a.address pickup_address,a.lat pickup_lat,a.lng pickup_lng,
d.rider_id,d.assigned_at,d.earnings,ru.name rider_name,
coalesce(pa.state,legacy.status) payment_status,pa.provider payment_provider,
coalesce(rf.state,case when legacy.status='REFUNDED' then 'SUCCEEDED' else 'NONE' end) refund_status
from orders o join restaurants r on o.restaurant_id=r.id join users u on u.id=r.id
left join lateral (select status from payments where order_id=o.id order by created_at desc limit 1) legacy on true
left join lateral (select state,provider from payment_attempts where order_id=o.id order by created_at desc limit 1) pa on true
left join pickup_slots s on s.id=o.pickup_slot_id
left join delivery_slots w on w.id=o.delivery_slot_id
left join order_refunds rf on rf.order_id=o.id
join restaurant_addresses a on a.restaurant_id=r.id left join deliveries d on d.order_id=o.id left join users ru on ru.id=d.rider_id
""";

  Map<String, Object> lock(String id) {
    db.one("select id from orders where id=? for update", id);
    return read(id);
  }

  Map<String, Object> read(String id) {
    return db.one(SUMMARY + " where o.id=?", id);
  }

  void authorize(Map<String, Object> order) {
    require(
        role().equals("ADMIN") || me().equals(order.get(role().toLowerCase(Locale.ROOT) + "_id")),
        403,
        "This order belongs to a different account");
  }

  Map<String, Object> details(String id) {
    var o = read(id);
    authorize(o);
    o.put(
        "items",
        db.rows("select item_id,name,price,quantity from order_items where order_id=?", id));
    o.put(
        "history", db.rows("select status,at from order_history where order_id=? order by id", id));
    o.put("reviewed", db.count("select count(*) from reviews where order_id=?", id) > 0);
    return o;
  }

  void history(String id, String status) {
    db.run("insert into order_history(order_id,status,actor) values(?,?,?)", id, status, me());
  }

  void release(String id, String state) {
    for (var r :
        db.rows(
            "update rider_offers set state=? where order_id=? and state='OPEN' returning rider_id",
            state,
            id)) db.run("update riders set reserved=reserved-1 where id=?", r.get("rider_id"));
  }

  void schedule(String id) {
    db.run(
        """
        insert into dispatch_events(order_id,due)
        select id,greatest(clock_timestamp(),dispatch_at) from orders
        where id=? and pickup_slot_id is null and status='READY'
        on conflict(order_id) do update set due=excluded.due,attempts=0
        """,
        id);
  }
}

@RestController
@RequestMapping("/api/orders")
class Orders {
  final Db db;
  final OrderStore store;
  final ObjectMapper json;
  final OrderTools tools;
  final Benefits benefits;
  final SpecialOrders specials;

  Orders(
      Db db,
      OrderStore store,
      ObjectMapper json,
      OrderTools tools,
      Benefits benefits,
      SpecialOrders specials) {
    this.specials = specials;
    this.benefits = benefits;
    this.tools = tools;
    this.db = db;
    this.store = store;
    this.json = json;
  }

  record Line(
      @JsonAlias({"menu_item_id", "id"}) @NotBlank String item_id,
      @JsonAlias("qty") @Min(1) @Max(50) int quantity) {}

  record Gift(@NotBlank @Size(max = 80) String recipient, @Size(max = 240) String note) {}

  record Create(
      @NotBlank @JsonAlias("restaurantId") String restaurant_id,
      @Size(max = 100) List<@Valid @NotNull Line> items,
      @JsonAlias({"delivery_location", "delivery", "destination"}) @Valid Point dropoff,
      JsonNode delivery_address,
      @Size(max = 240) String address,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Size(min = 1, max = 64) String pickup_slot_id,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Size(min = 1, max = 64) String delivery_slot_id,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Benefits.Use benefits,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Gift gift) {}

  record Transition(@NotBlank @JsonAlias("new_status") String status) {}

  @PostMapping
  @Transactional(rollbackFor = Exception.class)
  Map<String, Object> create(
      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Create c) throws Exception {
    return place(key, c, true);
  }

  Map<String, Object> place(String key, Create c, boolean clearCart) throws Exception {
    allow("CUSTOMER");
    require(!key.isBlank() && key.length() <= 150, 400, "Invalid Idempotency-Key");
    String digest =
        HexFormat.of()
            .formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(c)));
    db.serialize(me() + ":" + key);
    var existing =
        db.rows(
            "select * from idempotency_records where customer_id=? and request_key=?", me(), key);
    if (!existing.isEmpty()) {
      var record = existing.getFirst();
      require(
          record.get("digest").equals(digest),
          409,
          "Idempotency key reused with a different request");
      return store.details((String) record.get("order_id"));
    }
    var kitchen =
        db.one(
            "select taking_orders(r) is_open,r.listed,a.lat,a.lng,a.address from restaurants r join"
                + " restaurant_addresses a on a.restaurant_id=r.id where r.id=? for share of r",
            c.restaurant_id);
    require((boolean) kitchen.get("is_open"), 409, "Restaurant closed");
    var lines = c.items;
    if ((lines == null || lines.isEmpty()) && !(boolean) kitchen.get("listed"))
      lines =
          List.of(
              new Line(
                  db.str(
                      "select i.id from menu_items i join menu_categories c on c.id=i.category_id"
                          + " where restaurant_id=? limit 1",
                      c.restaurant_id),
                  1));
    require(lines != null && !lines.isEmpty(), 400, "Select at least one menu item");
    MenuOptions.stock(db, c.restaurant_id, lines);
    var items = new LinkedHashMap<String, Map<String, Object>>();
    BigDecimal subtotal = BigDecimal.ZERO;
    for (Line line : lines) {
      var item =
          db.one(
              "select i.id,i.price,i.name from menu_items i join menu_categories c on"
                  + " i.category_id=c.id where c.restaurant_id=? and i.id=? and available and not"
                  + " deleted for share of i",
              c.restaurant_id,
              line.item_id);
      require(items.put(line.item_id, item) == null, 400, "Duplicate item");
      subtotal =
          subtotal.add(
              ((BigDecimal) item.get("price")).multiply(BigDecimal.valueOf(line.quantity)));
    }

    boolean pickup = c.pickup_slot_id != null;
    require(!pickup || c.delivery_slot_id == null, 400, "Choose either delivery or pickup.");
    if (pickup) SlotBookings.PICKUP.reserve(db, c.restaurant_id, c.pickup_slot_id);
    var price = benefits.price(c.restaurant_id, subtotal, pickup, c.benefits);
    subtotal = price.subtotal();
    var tax = price.tax();
    var fee = price.delivery_fee();
    var total = price.total();
    Point p = c.dropoff;
    String address = c.address;
    if (pickup) {
      p = new Point((Double) kitchen.get("lat"), (Double) kitchen.get("lng"));
      address = (String) kitchen.get("address");
    } else if (c.delivery_address != null) {
      var a = c.delivery_address;
      if (a.isTextual()) address = a.asText();
      else {
        address = a.path("address").asText(address);
        if (a.has("lat") || a.has("lng")) {
          require(
              a.path("lat").isNumber() && a.path("lng").isNumber(),
              400,
              "Invalid delivery coordinates");
          p = new Point(a.path("lat").asDouble(), a.path("lng").asDouble());
        }
      }
    }
    if (p == null) {
      var home = db.one("select * from customers where id=?", me());
      p = new Point((Double) home.get("lat"), (Double) home.get("lng"));
      if (address == null) address = (String) home.get("address");
    }
    require(
        p.lat() != null
            && p.lng() != null
            && Math.abs(p.lat()) <= 85
            && Math.abs(p.lng()) <= 180
            && (address == null || address.length() <= 240),
        400,
        "Invalid destination");
    Timestamp dispatchAt = null;
    if (c.delivery_slot_id != null) {
      var start = SlotBookings.DELIVERY.reserve(db, c.restaurant_id, c.delivery_slot_id);
      int lead =
          tools.dispatchLeadMinutes(
              (double) kitchen.get("lat"), (double) kitchen.get("lng"), p.lat(), p.lng());
      dispatchAt = Timestamp.from(start.minusSeconds(lead * 60L));
    }
    var id =
        db.str(
            "insert into"
                + " orders(customer_id,restaurant_id,status,subtotal,tax,delivery_fee,total,address,lat,lng,pickup_slot_id,delivery_slot_id,dispatch_at)"
                + " values(?,?,'PLACED',?,?,?,?,?,?,?,?,?,?) returning id",
            me(),
            c.restaurant_id,
            subtotal,
            tax,
            fee,
            total,
            Objects.requireNonNullElse(address, "Delivery pin"),
            p.lat(),
            p.lng(),
            c.pickup_slot_id,
            c.delivery_slot_id,
            dispatchAt);
    if (c.gift != null) {
      require(!pickup, 400, "Choose delivery for gifts");
      db.run(
          "update orders set gift_recipient=?,gift_note=? where id=?",
          c.gift.recipient.strip(),
          c.gift.note,
          id);
    }
    if (c.benefits != null)
      db.run(
          "update orders set discount=?,promo_id=?,pass_id=?,credit_id=? where id=?",
          price.discount(),
          price.promo(),
          price.pass(),
          price.credit(),
          id);
    for (var l : lines)
      db.run(
          "insert into order_items values(?,?,?,?,?)",
          id,
          l.item_id,
          items.get(l.item_id).get("name"),
          l.quantity,
          items.get(l.item_id).get("price"));
    db.run("insert into idempotency_records values(?,?,?,?)", me(), key, digest, id);
    db.run("insert into payments(order_id,amount,status) values(?,?,'PENDING')", id, total);
    store.history(id, "PLACED");
    db.serialize("cart:" + me());
    if (clearCart)
      db.run("delete from carts where customer_id=? and restaurant_id=?", me(), c.restaurant_id);
    return store.details(id);
  }

  @GetMapping("/{id}")
  Map<String, Object> get(@PathVariable String id) {
    var o = store.details(id);
    var gps = tools.getRiderLocation(o);
    o.put("rider_location", gps);
    o.put("eta_minutes", tools.getDeliveryETA(o, gps));
    return o;
  }

  @GetMapping
  List<?> list(@RequestParam(defaultValue = "0") int page) {
    require(page >= 0 && page < 1000000, 400, "Invalid page");
    String filter =
        switch (role()) {
          case "RIDER" -> "d.rider_id";
          case "RESTAURANT" -> "o.restaurant_id";
          default -> "o.customer_id";
        };
    return db.rows(
        OrderStore.SUMMARY
            + " where (?='ADMIN' or "
            + filter
            + "=?) order by o.created_at desc limit 100 offset ?",
        role(),
        me(),
        page * 100);
  }

  static boolean customerCanCancel(Map<String, Object> o) {
    return !"PROCESSING".equals(o.get("payment_status"))
        && ("PLACED".equals(o.get("status"))
            || Boolean.TRUE.equals(o.get("dispatch_waiting"))
                && Set.of("ACCEPTED", "READY").contains(o.get("status")));
  }

  @PostMapping("/{id}/status")
  @Transactional
  Map<String, Object> status(@PathVariable String id, @Valid @RequestBody Transition t) {
    var o = store.lock(id);
    store.authorize(o);
    String prev = o.get("status").toString(), next = t.status;
    boolean pickup = o.get("pickup_slot_id") != null;
    boolean valid =
        switch (next) {
          case "ACCEPTED" -> {
            allow("RESTAURANT");
            yield prev.equals("PLACED") && "SUCCEEDED".equals(o.get("payment_status"));
          }
          case "READY" -> {
            allow("RESTAURANT");
            yield prev.equals("ACCEPTED");
          }
          case "PICKED_UP" -> {
            allow("RIDER");
            yield !pickup && prev.equals("READY") && me().equals(o.get("rider_id"));
          }
          case "DELIVERED" -> {
            if (pickup) {
              allow("RESTAURANT");
              yield prev.equals("READY");
            }
            allow("RIDER");
            yield prev.equals("PICKED_UP");
          }
          case "CANCELLED" -> {
            allow("CUSTOMER", "RESTAURANT", "ADMIN");
            require(
                !"PROCESSING".equals(o.get("payment_status")),
                409,
                "Wait for payment confirmation before cancelling");
            yield role().equals("CUSTOMER")
                ? customerCanCancel(o)
                : Set.of("PLACED", "ACCEPTED", "READY").contains(prev);
          }
          default -> false;
        };
    require(valid, 409, "Illegal order transition or unpaid order");
    db.run("update orders set status=?,updated_at=clock_timestamp() where id=?", next, id);
    store.history(id, next);
    if (next.equals("DELIVERED"))
      db.run(
          "insert into late_credits select o.id,o.customer_id from orders o join delivery_slots w"
              + " on w.id=o.delivery_slot_id where o.id=? and o.updated_at>w.ends_at on conflict do"
              + " nothing",
          id);
    if (next.equals("CANCELLED")) {
      MenuOptions.restore(db, id);
      specials.onCancellation(id);
    }
    if (next.equals("READY") && !pickup) store.schedule(id);
    if (Set.of("CANCELLED", "DELIVERED").contains(next)) {
      db.run("delete from dispatch_events where order_id=?", id);
      store.release(id, "CANCELLED");
      if (o.get("rider_id") != null) {
        db.run("update riders set active=active-1 where id=?", o.get("rider_id"));
        db.run(
            "update deliveries set ended_at=clock_timestamp(),earnings=? where order_id=?",
            next.equals("DELIVERED") ? 45 : 0,
            id);
      }
      if (next.equals("CANCELLED")
          && "SUCCEEDED".equals(o.get("payment_status"))
          && o.get("payment_provider") != null)
        db.run(
            "insert into order_refunds(order_id,attempt_id) select order_id,id from"
                + " payment_attempts where order_id=? and state='SUCCEEDED'",
            id);
      else if (next.equals("CANCELLED"))
        db.run(
            "insert into payments(order_id,amount,status) values(?,?,?)",
            id,
            o.get("total"),
            "SUCCEEDED".equals(o.get("payment_status")) ? "REFUNDED" : "VOID");
      db.run("delete from delay_classifications where order_id=?", id);
    }
    return store.details(id);
  }
}
