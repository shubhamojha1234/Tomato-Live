package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Catalog {
  final Db db;

  Catalog(Db db) {
    this.db = db;
  }

  static final String BASE =
      """
select r.id,u.name,r.contact,r.photo_url,r.cuisine,case when ? then m.photo else r.image end image,r.prep_minutes,taking_orders(r) is_open,a.address,a.lat,a.lng,
coalesce((select round(avg(v.rating),1) from reviews v join orders o on v.order_id=o.id where o.restaurant_id=r.id),r.rating) as rating,
m.price,m.dishes,m.dish_categories
from restaurants r join users u on u.id=r.id join restaurant_addresses a on a.restaurant_id=r.id
cross join lateral (
  select min(i.price) price,string_agg(i.name,', ' order by i.id) dishes,
  string_agg(distinct i.image,',') dish_categories,(array_agg(i.image order by i.id))[1] photo
  from menu_listings i join menu_categories c on c.id=i.category_id
  where c.restaurant_id=r.id and i.deleted is false and i.available is true and (not ? or i.veg is true)
) m
""";

  @GetMapping("/restaurants")
  List<?> list(@RequestParam(defaultValue = "false") boolean veg) {
    return db.rows(
        BASE + " where r.listed and (not ? or m.price is not null) order by r.id", veg, veg, veg);
  }

  @GetMapping("/restaurants/{id}")
  Map<String, Object> detail(
      @PathVariable String id, @RequestParam(defaultValue = "false") boolean veg) {
    var r = db.one(BASE + " where r.id=?", veg, veg, id);
    r.put(
        "menu",
        db.rows(
            "select i.*,c.name category from menu_listings i join menu_categories c on"
                + " c.id=i.category_id where c.restaurant_id=? and not deleted"
                + " and (not ? or (i.veg is true and i.available is true)) order by c.name,i.id",
            id,
            veg));
    r.put(
        "reviews",
        db.rows(
            "select u.name,v.rating,v.comment,v.created_at from reviews v join orders o on"
                + " o.id=v.order_id join users u on u.id=o.customer_id where o.restaurant_id=?"
                + " order by v.created_at desc limit 50",
            id));
    return r;
  }

  record Kitchen(
      @NotBlank @Size(max = 100) String cuisine,
      @NotBlank @Size(max = 240) String address,
      @Valid @NotNull Point location,
      boolean is_open,
      @Min(1) @Max(120) int prep_minutes) {}

  @PutMapping("/restaurant")
  @Transactional
  Map<String, Object> edit(@RequestBody @Valid Kitchen k) {
    allow("RESTAURANT");
    db.run(
        "update restaurants set cuisine=?,is_open=?,prep_minutes=? where id=?",
        k.cuisine,
        k.is_open,
        k.prep_minutes,
        me());
    db.run(
        "update restaurant_addresses set address=?,lat=?,lng=? where restaurant_id=?",
        k.address,
        k.location.lat(),
        k.location.lng(),
        me());
    return detail(me(), false);
  }

  record Food(
      @NotBlank @Size(max = 100) String name,
      @NotNull @Size(max = 500) String description,
      @NotNull @Positive @Digits(integer = 6, fraction = 2) BigDecimal price,
      @NotBlank @Pattern(regexp = "[a-z]{2,20}") String image,
      boolean veg,
      boolean available) {}

  @PostMapping("/restaurant/menu")
  @Transactional
  Map<String, Object> add(@Valid @RequestBody Food f) {
    allow("RESTAURANT");
    String id =
        db.str(
            "insert into menu_items(category_id,name,description,price,image,veg,available)"
                + " values((select id from menu_categories where restaurant_id=? order by id limit"
                + " 1),?,?,?,?,?,?) returning id",
            me(),
            f.name,
            f.description,
            f.price,
            f.image,
            f.veg,
            f.available);
    return db.one("select * from menu_items where id=?", id);
  }

  @PutMapping("/restaurant/menu/{id}")
  Map<String, Object> change(@PathVariable String id, @Valid @RequestBody Food f) {
    allow("RESTAURANT");
    return db.one(
        "update menu_items set name=?,description=?,price=?,image=?,veg=?,available=? where id=?"
            + " and not deleted and category_id in(select id from menu_categories where"
            + " restaurant_id=?) returning *",
        f.name,
        f.description,
        f.price,
        f.image,
        f.veg,
        f.available,
        id,
        me());
  }

  @DeleteMapping("/restaurant/menu/{id}")
  Map<String, Object> remove(@PathVariable String id) {
    allow("RESTAURANT");
    return db.one(
        "update menu_items set deleted=true where id=? and category_id in(select id from"
            + " menu_categories where restaurant_id=?) returning id",
        id,
        me());
  }

  @GetMapping("/favorites")
  List<?> favorites() {
    allow("CUSTOMER");
    return db.rows("select restaurant_id from favorites where customer_id=?", me());
  }

  @PostMapping("/favorites/{id}")
  @Transactional
  List<?> favorite(@PathVariable String id) {
    allow("CUSTOMER");
    if (db.run("delete from favorites where customer_id=? and restaurant_id=?", me(), id) == 0)
      db.run("insert into favorites values(?,?)", me(), id);
    return favorites();
  }

  record Review(@Min(1) @Max(5) int rating, @NotBlank @Size(max = 500) String comment) {}

  @PostMapping("/orders/{id}/review")
  Map<String, Object> review(@PathVariable String id, @Valid @RequestBody Review r) {
    allow("CUSTOMER");
    return db.one(
        "insert into reviews(order_id,rating,comment) select id,?,? from orders where id=? and"
            + " status='DELIVERED' and customer_id=? returning *",
        r.rating,
        r.comment,
        id,
        me());
  }

  @GetMapping("/cart")
  List<Map<String, Object>> cart() {
    allow("CUSTOMER");
    return db.rows(
        "select i.id item_id,i.name,i.image,i.price,ci.quantity,c.restaurant_id,u.name restaurant"
            + " from cart_items ci join menu_listings i on i.id=ci.item_id join menu_categories c"
            + " on c.id=i.category_id join users u on u.id=c.restaurant_id where ci.customer_id=?"
            + " order by i.id",
        me());
  }

  record CartItem(@NotBlank String item_id, @Min(0) @Max(50) int quantity, boolean replace) {}

  @PutMapping("/cart")
  @Transactional
  List<?> editCart(@Valid @RequestBody CartItem item) {
    allow("CUSTOMER");
    db.serialize("cart:" + me());
    if (item.replace) db.run("delete from carts where customer_id=?", me());
    if (item.quantity == 0)
      db.run("delete from cart_items where customer_id=? and item_id=?", me(), item.item_id);
    else {
      String restaurant =
          (String)
              db.one(
                      "select restaurant_id from menu_categories c join menu_listings i on"
                          + " i.category_id=c.id where i.id=? and i.available and not i.deleted",
                      item.item_id)
                  .get("restaurant_id");
      db.run("insert into carts values(?,?) on conflict do nothing", me(), restaurant);
      require(
          restaurant.equals(db.str("select restaurant_id from carts where customer_id=?", me())),
          409,
          "Start a new cart to switch restaurants");
      db.run(
          "insert into cart_items values(?,?,?) on conflict(customer_id,item_id) do update set"
              + " quantity=excluded.quantity",
          me(),
          item.item_id,
          item.quantity);
    }
    db.run(
        "delete from carts where customer_id=? and not exists(select 1 from cart_items where"
            + " customer_id=?)",
        me(),
        me());
    return cart();
  }
}
