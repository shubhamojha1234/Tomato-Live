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
@RequestMapping("/api")
class MenuOptions {
  final Db db;

  MenuOptions(Db db) {
    this.db = db;
  }

  record Profile(
      @Size(max = 50) String contact,
      @Pattern(regexp = "^$|https://[^\\s]+") @Size(max = 500) String photo) {}

  @PutMapping("/restaurant/profile")
  void profile(@RequestBody @Valid Profile p) {
    allow("RESTAURANT");
    db.run("update restaurants set contact=?,photo_url=? where id=?", p.contact, p.photo, me());
  }

  Map<String, Object> own(String id) {
    allow("RESTAURANT");
    return db.one(
        "select i.* from menu_items i join menu_categories c on c.id=i.category_id where i.id=? and"
            + " c.restaurant_id=? and not i.deleted",
        id,
        me());
  }

  record Facts(
      @Min(0) @Max(10000) Integer calories,
      @DecimalMin("0") @DecimalMax("1000") BigDecimal protein_g,
      @Pattern(regexp = "|Reusable|Plastic-free|Compostable|Sealed") String packaging,
      @Min(0) Integer stock) {}

  @PutMapping("/restaurant/menu/{id}/facts")
  @Transactional
  void facts(@PathVariable String id, @Valid @RequestBody Facts f) {
    var x = own(id);
    if (f.stock != null && x.get("stock_id") != null)
      db.run("update variant_stock set remaining=? where id=?", f.stock, x.get("stock_id"));
    db.run(
        "update menu_items set calories=?,protein_g=?,packaging=? where id=?",
        f.calories,
        f.protein_g,
        f.packaging,
        id);
  }

  record Variant(
      @NotBlank @Size(max = 40) String size,
      @Positive @NotNull @Digits(integer = 6, fraction = 2) BigDecimal price,
      @Min(0) int stock,
      @Size(max = 40) String addon,
      @Positive @Digits(integer = 6, fraction = 2) BigDecimal extra,
      boolean veg) {}

  @PostMapping("/restaurant/menu/{id}/variants")
  @Transactional
  List<?> variant(@PathVariable String id, @RequestBody @Valid Variant v) {
    var base = own(id);
    require(base.get("parent_item") == null, 409, "Choose the original dish");
    boolean add = v.addon != null && !v.addon.isBlank();
    require(add == (v.extra != null), 400, "Set both add-on and price");
    var stock = db.str("insert into variant_stock(remaining) values(?) returning id", v.stock);
    for (int i = 0; i <= (add ? 1 : 0); i++) {
      String name = base.get("name") + " · " + v.size + (i == 0 ? "" : " + " + v.addon);
      db.run(
          "insert into"
              + " menu_items(category_id,name,description,price,image,veg,parent_item,stock_id,size_label,addon,addon_price)"
              + " values(?,?,?,?,?,?,?,?,?,?,?)",
          base.get("category_id"),
          name,
          base.get("description"),
          i == 0 ? v.price : v.price.add(v.extra),
          base.get("image"),
          v.veg,
          id,
          stock,
          v.size,
          i == 0 ? null : v.addon,
          i == 0 ? null : v.extra);
    }
    return db.rows("select * from menu_listings where stock_id=? order by price", stock);
  }

  static void stock(Db db, String restaurant, List<Orders.Line> lines) {
    var amounts = new TreeMap<String, Integer>();
    for (var l : lines) {
      String sid =
          (String)
              db.one(
                      "select i.stock_id from menu_items i join menu_categories c on"
                          + " i.category_id=c.id where i.id=? and c.restaurant_id=?",
                      l.item_id(),
                      restaurant)
                  .get("stock_id");
      if (sid != null) amounts.merge(sid, l.quantity(), Integer::sum);
    }
    amounts.forEach(
        (id, n) ->
            require(
                db.run(
                        "update variant_stock set remaining=remaining-? where id=? and"
                            + " remaining>=?",
                        n,
                        id,
                        n)
                    == 1,
                409,
                "This size has insufficient stock. Choose another option."));
  }

  static void restore(Db db, String order) {
    for (var row :
        db.rows(
            "select i.stock_id,sum(l.quantity)::int n from order_items l join menu_items i on"
                + " i.id=l.item_id where l.order_id=? and i.stock_id is not null group by"
                + " i.stock_id order by i.stock_id",
            order))
      db.run(
          "update variant_stock set remaining=remaining+? where id=?",
          row.get("n"),
          row.get("stock_id"));
  }

  @GetMapping("/discover")
  List<?> discover(
      @RequestParam(defaultValue = "false") boolean veg,
      @RequestParam(defaultValue = "false") boolean healthy,
      @RequestParam(defaultValue = "") String packaging) {
    return db.rows(
        """
select i.*,r.id restaurant_id,u.name restaurant from menu_listings i join menu_categories c on i.category_id=c.id join restaurants r on r.id=c.restaurant_id join users u on u.id=r.id
where r.listed and taking_orders(r) and i.available and not i.deleted and (not ? or i.veg)
and (not ? or (i.calories<=500 and i.protein_g>=15)) and (?='' or i.packaging=?) order by i.price,i.id
""",
        veg,
        healthy,
        packaging,
        packaging);
  }
}
