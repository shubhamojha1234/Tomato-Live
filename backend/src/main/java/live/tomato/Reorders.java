package live.tomato;

import static live.tomato.Problem.require;
import static live.tomato.Security.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders/{id}/reorder")
class Reorders {
  final Db db;
  final OrderStore orders;
  final ObjectMapper json;

  Reorders(Db db, OrderStore orders, ObjectMapper json) {
    this.db = db;
    this.orders = orders;
    this.json = json;
  }

  record ReorderLine(
      String item_id,
      String original_name,
      String name,
      int quantity,
      BigDecimal previous_price,
      BigDecimal price,
      String availability,
      boolean price_changed) {}

  record CartPreview(
      String restaurant_id,
      String restaurant,
      boolean is_open,
      String cart_restaurant,
      List<ReorderLine> items,
      String revision) {}

  record ConfirmCart(@NotBlank String revision, boolean replace) {}

  @GetMapping
  @Transactional(readOnly = true)
  CartPreview previewCart(@PathVariable String id) throws Exception {
    return review(id, false);
  }

  private CartPreview review(String id, boolean lock) throws Exception {
    allow("CUSTOMER");
    var order = orders.read(id);
    orders.authorize(order);
    require(
        "DELIVERED".equals(order.get("status")), 409, "Only completed orders can be reordered.");
    var restaurant = (String) order.get("restaurant_id");
    var kitchen =
        db.one(
            "select taking_orders(r) is_open from restaurants r where id=?"
                + (lock ? " for share" : ""),
            restaurant);
    // Order lines are historical. Only the matching dish ID at the original kitchen
    // may enter the cart. Keep deleted and missing items visible in the review.
    if (lock)
      db.rows(
          """
          select i.id from menu_items i join order_items l on l.item_id=i.id
          where l.order_id=? order by i.id for share of i
          """,
          id);
    var rows =
        db.rows(
            """
            select l.item_id,l.name original_name,l.price previous_price,l.quantity,i.name,i.price,
             case when i.id is null or i.deleted is not false then 'REMOVED'
                  when i.available is not true then 'SOLD_OUT' else 'AVAILABLE' end availability
            from order_items l left join menu_listings i on i.id=l.item_id
              and i.category_id in (select id from menu_categories where restaurant_id=?)
            where l.order_id=? order by l.item_id
            """,
            restaurant,
            id);
    var lines = new ArrayList<ReorderLine>();
    for (var row : rows) {
      String availability = (String) row.get("availability");
      boolean removed = "REMOVED".equals(availability);
      var old = (BigDecimal) row.get("previous_price");
      var price = removed ? null : (BigDecimal) row.get("price");
      String original = (String) row.get("original_name");
      lines.add(
          new ReorderLine(
              (String) row.get("item_id"),
              original,
              removed ? original : (String) row.get("name"),
              (int) row.get("quantity"),
              old,
              price,
              availability,
              price != null && price.compareTo(old) != 0));
    }
    var cart =
        db.rows(
            """
            select c.restaurant_id,u.name,i.item_id,i.quantity from carts c
            join cart_items i on i.customer_id=c.customer_id join users u on u.id=c.restaurant_id
            where c.customer_id=? order by i.item_id
            """,
            me());
    boolean open = Boolean.TRUE.equals(kitchen.get("is_open"));
    // Detect cart edits from another tab and menu changes since the review.
    var revision =
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(List.of(id, restaurant, open, cart, lines))));
    return new CartPreview(
        restaurant,
        (String) order.get("restaurant"),
        open,
        cart.isEmpty() ? null : (String) cart.getFirst().get("name"),
        lines,
        revision);
  }

  @PostMapping
  @Transactional(rollbackFor = Exception.class)
  CartPreview rebuildCart(@PathVariable String id, @Valid @RequestBody ConfirmCart confirm)
      throws Exception {
    allow("CUSTOMER");
    db.serialize("cart:" + me());
    var current = review(id, true);
    require(
        current.revision.equals(confirm.revision),
        409,
        "Your cart or the menu changed. Review the latest items.");
    require(current.is_open, 409, "This restaurant is closed.");
    var available =
        current.items.stream().filter(line -> line.availability.equals("AVAILABLE")).toList();
    require(!available.isEmpty(), 409, "No items from this order are available.");
    require(
        current.cart_restaurant == null || confirm.replace,
        409,
        "Confirm before replacing the current cart.");
    if (current.cart_restaurant != null) db.run("delete from carts where customer_id=?", me());
    db.run("insert into carts(customer_id,restaurant_id) values(?,?)", me(), current.restaurant_id);
    for (var line : available)
      db.run(
          "insert into cart_items(customer_id,item_id,quantity) values(?,?,?)",
          me(),
          line.item_id,
          line.quantity);
    return current;
  }
}
