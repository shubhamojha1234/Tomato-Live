package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/combined")
class Combined {
  final Db db;
  final Orders orders;
  final OrderTools tools;
  final ObjectMapper json;

  Combined(Db db, Orders orders, OrderTools tools, ObjectMapper json) {
    this.db = db;
    this.orders = orders;
    this.tools = tools;
    this.json = json;
  }

  record Edit(@NotBlank String item_id, @Min(-50) @Max(50) int delta) {}

  @PostMapping("/items")
  @Transactional
  List<?> editBasket(@Valid @RequestBody Edit item) {
    allow("CUSTOMER");
    db.serialize("combined:" + me());
    db.one(
        "select id from menu_items where id=? and (?<0 or (available and not deleted))",
        item.item_id,
        item.delta);
    int n =
        db.count(
                "select coalesce(sum(quantity),0) from combined_items where customer_id=? and"
                    + " item_id=?",
                me(),
                item.item_id)
            + item.delta;
    require(n >= 0 && n <= 50, 409, "Invalid quantity");
    if (n == 0)
      db.run("delete from combined_items where customer_id=? and item_id=?", me(), item.item_id);
    else
      db.run(
          "insert into combined_items values(?,?,?) on conflict(customer_id,item_id) do update set"
              + " quantity=excluded.quantity",
          me(),
          item.item_id,
          n);
    return combinedItems();
  }

  @GetMapping("/items")
  List<Map<String, Object>> combinedItems() {
    allow("CUSTOMER");
    return db.rows(
        """
select i.id item_id,i.name,i.price,b.quantity,r.id restaurant_id,u.name restaurant,
taking_orders(r) and i.available and not i.deleted available,r.prep_minutes,a.lat,a.lng
from combined_items b join menu_listings i on i.id=b.item_id join menu_categories c on c.id=i.category_id
join restaurants r on r.id=c.restaurant_id join users u on u.id=r.id join restaurant_addresses a on a.restaurant_id=r.id
where b.customer_id=? order by r.id,i.id
""",
        me());
  }

  record Confirm(
      @Valid @NotNull Groups.Address destination, @NotBlank @Size(max = 100000) String review) {}

  record Part(
      String id,
      String restaurant,
      List<Map<String, Object>> items,
      BigDecimal subtotal,
      BigDecimal tax,
      BigDecimal fee,
      int minutes,
      BigDecimal total) {}

  record Review(List<Part> parts, BigDecimal total, String review) {}

  @PostMapping("/review")
  Review combinedReview(@Valid @RequestBody Groups.Address destination) throws Exception {
    var parts = new ArrayList<Part>();
    var byShop = new LinkedHashMap<String, List<Map<String, Object>>>();
    for (var row : combinedItems())
      byShop.computeIfAbsent((String) row.get("restaurant_id"), k -> new ArrayList<>()).add(row);
    var total = BigDecimal.ZERO;
    for (var entry : byShop.entrySet()) {
      var items = entry.getValue();
      var r = items.getFirst();
      var p = destination.dropoff();
      var sub = BigDecimal.ZERO;
      for (var i : items)
        sub =
            sub.add(
                ((BigDecimal) i.get("price"))
                    .multiply(BigDecimal.valueOf((int) i.get("quantity"))));
      var fee = BigDecimal.valueOf(sub.intValue() >= 499 ? 0 : 35);
      var tax = sub.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_UP);
      int minutes =
          (int) r.get("prep_minutes")
              + tools.dispatchLeadMinutes(
                  (double) r.get("lat"), (double) r.get("lng"), p.lat(), p.lng());
      var amount = sub.add(tax).add(fee);
      parts.add(
          new Part(
              entry.getKey(), (String) r.get("restaurant"), items, sub, tax, fee, minutes, amount));
      total = total.add(amount);
    }
    return new Review(parts, total, json.writeValueAsString(List.of(destination, parts)));
  }

  @GetMapping("/{id}")
  Map<String, Object> batch(@PathVariable String id) {
    allow("CUSTOMER");
    db.one("select id from checkout_batches where id=? and customer_id=?", id, me());
    return Map.of(
        "id",
        id,
        "orders",
        db.rows(OrderStore.SUMMARY + " where o.batch_id=? order by o.restaurant_id", id));
  }

  @PostMapping("/checkout")
  @Transactional(rollbackFor = Exception.class)
  Map<String, Object> combinedCheckout(
      @Valid @RequestBody Confirm input, @RequestHeader("Idempotency-Key") String key)
      throws Exception {
    allow("CUSTOMER");
    require(!key.isBlank() && key.length() <= 120, 400, "Choose a checkout key");
    db.serialize("combined:" + me());
    var old =
        db.rows("select * from checkout_batches where customer_id=? and request_key=?", me(), key);
    if (!old.isEmpty()) {
      require(
          input.review.equals(old.getFirst().get("review"))
              && json.readTree(input.review).get(0).equals(json.valueToTree(input.destination)),
          409,
          "Checkout key reused");
      return batch((String) old.getFirst().get("id"));
    }
    var quote = combinedReview(input.destination);
    require(
        !quote.parts.isEmpty() && quote.review.equals(input.review),
        409,
        "Your basket changed. Review the latest totals.");
    String id =
        db.str(
            "insert into checkout_batches(customer_id,request_key,review) values(?,?,?) returning"
                + " id",
            me(),
            key,
            input.review);
    for (var p : quote.parts) {
      var lines =
          p.items.stream()
              .map(i -> new Orders.Line((String) i.get("item_id"), (int) i.get("quantity")))
              .toList();
      require(
          lines.size() <= 100 && p.items.stream().allMatch(i -> (boolean) i.get("available")),
          409,
          "Review unavailable items or reduce the number of dishes.");
      var o =
          orders.place(
              "batch:" + id + ":" + p.id,
              new Orders.Create(
                  p.id,
                  lines,
                  input.destination.dropoff(),
                  null,
                  input.destination.address(),
                  null,
                  null,
                  null,
                  null),
              false);
      require(
          p.total.compareTo((BigDecimal) o.get("total")) == 0,
          409,
          "Prices changed. Review again.");
      db.run("update orders set batch_id=? where id=?", id, o.get("id"));
    }
    db.run("delete from combined_items where customer_id=?", me());
    return batch(id);
  }
}
