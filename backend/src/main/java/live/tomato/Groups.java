package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/groups")
class Groups {
  final Db db;
  final Orders orders;

  Groups(Db db, Orders orders) {
    this.db = db;
    this.orders = orders;
  }

  Map<String, Object> find(String link, boolean lock, boolean host) {
    allow("CUSTOMER");
    var g =
        db.one(
            "select g.*,u.name restaurant from group_carts g join users u on u.id=g.restaurant_id"
                + " where invite=?"
                + (lock ? " for update of g" : ""),
            link);
    boolean mine = me().equals(g.get("host"));
    require(!host || mine, 403, "Only the host can do that");
    g.put("is_host", mine);
    if (!mine) g.remove("order_id");
    return g;
  }

  List<Map<String, Object>> lines(Object id) {
    return db.rows(
        "select l.*,u.name contributor,i.name,i.price,i.available and not i.deleted available from"
            + " group_lines l join users u on l.owner_id=u.id join menu_listings i on"
            + " l.item_id=i.id where cart=? order by u.name,i.id",
        id);
  }

  @PostMapping("/{restaurant}")
  Map<String, Object> startGroup(@PathVariable String restaurant) {
    allow("CUSTOMER");
    return db.one(
        "insert into group_carts(host,restaurant_id) select ?,id from restaurants r where id=? and"
            + " taking_orders(r) returning *",
        me(),
        restaurant);
  }

  @GetMapping("/{link}")
  Map<String, Object> viewGroup(@PathVariable String link) {
    var g = find(link, false, false);
    g.put("lines", lines(g.get("id")));
    return g;
  }

  record Change(@NotBlank String item_id, @Min(-50) @Max(50) int delta) {}

  @PostMapping("/{link}/items")
  @Transactional
  Map<String, Object> adjustGroup(@PathVariable String link, @Valid @RequestBody Change x) {
    var g = find(link, true, false);
    Object id = g.get("id");
    require(!Boolean.TRUE.equals(g.get("locked")), 409, "Cart is locked");
    db.one(
        "select i.id from menu_listings i join menu_categories c on c.id=i.category_id where i.id=?"
            + " and c.restaurant_id=? and (?<0 or (available and not deleted))",
        x.item_id,
        g.get("restaurant_id"),
        x.delta);
    int n =
        db.count(
                "select coalesce(sum(quantity),0) from group_lines where cart=? and owner_id=? and"
                    + " item_id=?",
                id,
                me(),
                x.item_id)
            + x.delta;
    require(n >= 0 && n <= 50 && x.delta != 0, 409, "Check your quantity");
    if (n == 0)
      db.run(
          "delete from group_lines where cart=? and owner_id=? and item_id=?", id, me(), x.item_id);
    else
      db.run(
          "insert into group_lines values(?,?,?,?) on conflict(cart,owner_id,item_id) do update set"
              + " quantity=excluded.quantity",
          id,
          me(),
          x.item_id,
          n);
    return viewGroup(link);
  }

  @PostMapping("/{link}/revoke")
  @Transactional
  Map<String, Object> rotateInvite(@PathVariable String link) {
    var g = find(link, true, true);
    return db.one(
        "update group_carts set invite=gen_random_uuid()::text where id=? returning invite",
        g.get("id"));
  }

  @PostMapping("/{link}/lock")
  @Transactional
  Map<String, Object> lockGroup(
      @PathVariable String link, @RequestParam(defaultValue = "true") boolean locked) {
    var g = find(link, true, true);
    Object id = g.get("id");
    require(g.get("order_id") == null, 409, "Already placed");
    if (locked)
      require(
          !lines(id).isEmpty() && lines(id).stream().allMatch(l -> (boolean) l.get("available")),
          409,
          "Add available items first");
    db.run(
        "update group_carts set locked=?,locked_total=(select sum(i.price*l.quantity) from"
            + " group_lines l join menu_listings i on l.item_id=i.id where cart=?) where id=?",
        locked,
        id,
        id);
    return viewGroup(link);
  }

  record Address(@Valid @NotNull Point dropoff, @NotBlank @Size(max = 240) String address) {}

  @PostMapping("/{link}/checkout")
  @Transactional(rollbackFor = Exception.class)
  Map<String, Object> groupCheckout(@PathVariable String link, @Valid @RequestBody Address dest)
      throws Exception {
    var g = find(link, true, true);
    if (g.get("order_id") != null) return Map.of("id", g.get("order_id"));
    require((boolean) g.get("locked"), 409, "Lock the group before checkout");
    var items = new ArrayList<Orders.Line>();
    for (var row :
        db.rows(
            "select item_id,sum(quantity)::int quantity from group_lines where cart=? group by"
                + " item_id order by item_id",
            g.get("id"))) {
      int n = (int) row.get("quantity");
      require(n <= 50, 409, "Maximum 50 per dish");
      items.add(new Orders.Line((String) row.get("item_id"), n));
    }
    var order =
        orders.place(
            "group:" + g.get("id"),
            new Orders.Create(
                (String) g.get("restaurant_id"),
                items,
                dest.dropoff,
                null,
                dest.address,
                null,
                null,
                null,
                null),
            false);
    require(
        ((BigDecimal) g.get("locked_total")).compareTo((BigDecimal) order.get("subtotal")) == 0,
        409,
        "Prices changed. Unlock and review.");
    db.run("update group_carts set order_id=? where id=?", order.get("id"), g.get("id"));
    return order;
  }
}
