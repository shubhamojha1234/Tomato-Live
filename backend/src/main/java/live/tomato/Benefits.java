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
class Benefits {
  final Db db;

  Benefits(Db db) {
    this.db = db;
  }

  record Offer(
      @NotBlank @Pattern(regexp = "[A-Za-z0-9]{3,20}") String code,
      @Min(1) int amount,
      @Min(0) int minimum,
      @NotNull OffsetDateTime expires_at,
      @Min(1) int usage_limit,
      @Min(1) int per_customer) {}

  @PostMapping("/restaurant/offers")
  Map<String, Object> addOffer(@Valid @RequestBody Offer f) {
    allow("RESTAURANT");
    require(
        f.expires_at.toInstant().isAfter(Instant.now()), 400, "Offer must expire in the future");
    return db.one(
        "insert into"
            + " promotions(restaurant_id,code,amount,minimum,expires_at,usage_limit,per_customer)"
            + " values(?,?,?,?,?,?,?) returning *",
        me(),
        f.code.toUpperCase(Locale.ROOT),
        f.amount,
        f.minimum,
        f.expires_at,
        f.usage_limit,
        f.per_customer);
  }

  @GetMapping("/restaurant/offers")
  List<?> campaigns() {
    allow("RESTAURANT");
    return db.rows(
        "select p.*,count(o.id) uses,coalesce(sum(p.amount) filter(where o.id is not null),0)"
            + " funded from promotions p left join orders o on o.promo_id=p.id and"
            + " o.status<>'CANCELLED' where p.restaurant_id=? group by p.id order by expires_at"
            + " desc",
        me());
  }

  @PostMapping("/restaurant/offers/{id}/pause")
  Map<String, Object> pauseOffer(@PathVariable String id) {
    allow("RESTAURANT");
    return db.one(
        "update promotions set active=not active where id=? and restaurant_id=? returning *",
        id,
        me());
  }

  Map<String, Object> pass() {
    var rows =
        db.rows(
            "select p.*,5-(select count(*) from orders where pass_id=p.id and status<>'CANCELLED')"
                + " remaining from passes p where customer_id=? and until_at>now() order by"
                + " until_at desc",
            me());
    return rows.isEmpty() ? Map.of() : rows.getFirst();
  }

  List<Map<String, Object>> credits() {
    return db.rows(
        "select c.* from late_credits c where customer_id=? and not exists(select 1 from orders"
            + " where credit_id=c.order_id and status<>'CANCELLED') order by c.order_id",
        me());
  }

  @GetMapping("/benefits/{restaurant}")
  Map<String, Object> benefits(@PathVariable String restaurant) {
    allow("CUSTOMER");
    return Map.of(
        "pass",
        pass(),
        "credits",
        credits().size(),
        "offers",
        db.rows(
            "select * from promotions where restaurant_id=? and active and expires_at>now()",
            restaurant));
  }

  record Consent(boolean confirm_test) {}

  @PostMapping("/membership")
  @Transactional
  Map<String, Object> joinPass(@RequestBody Consent consent) {
    allow("CUSTOMER");
    require(consent.confirm_test, 400, "Confirm the test purchase");
    db.serialize("pass:" + me());
    require(pass().isEmpty(), 409, "Membership already active");
    db.run("insert into passes(customer_id,until_at) values(?,now()+interval '30 days')", me());
    return pass();
  }

  record Use(
      @Size(max = 30) String code, boolean member, boolean credit, BigDecimal expected_total) {}

  record Price(
      BigDecimal discount,
      BigDecimal subtotal,
      BigDecimal tax,
      BigDecimal delivery_fee,
      BigDecimal total,
      String promo,
      String pass,
      String credit) {}

  record Quote(
      @NotBlank String restaurant_id,
      @Valid @NotEmpty @Size(max = 100) List<Orders.Line> items,
      boolean pickup,
      @Valid @NotNull Use benefits) {}

  @PostMapping("/benefits/quote")
  @Transactional
  Price estimate(@Valid @RequestBody Quote q) {
    allow("CUSTOMER");
    BigDecimal sub = BigDecimal.ZERO;
    for (var l : q.items) {
      var i =
          db.one(
              "select i.price from menu_listings i join menu_categories c on c.id=i.category_id"
                  + " where i.id=? and c.restaurant_id=? and i.available and not i.deleted",
              l.item_id(),
              q.restaurant_id);
      sub = sub.add(((BigDecimal) i.get("price")).multiply(BigDecimal.valueOf(l.quantity())));
    }
    return price(q.restaurant_id, sub, q.pickup, q.benefits);
  }

  Price price(String shop, BigDecimal sub, boolean pickup, Use use) {
    BigDecimal discount = BigDecimal.ZERO;
    String promo = null, pass = null, credit = null;
    boolean free = pickup || sub.compareTo(BigDecimal.valueOf(499)) >= 0;
    if (use != null) {
      db.serialize("pass:" + me());
      if (use.code != null && !use.code.isBlank()) {
        var rows =
            db.rows(
                "select *,expires_at<=clock_timestamp() expired from promotions where code=? for"
                    + " update",
                use.code.strip().toUpperCase(Locale.ROOT));
        require(!rows.isEmpty(), 409, "Coupon not found");
        var f = rows.getFirst();
        require(shop.equals(f.get("restaurant_id")), 409, "Coupon belongs to another restaurant");
        require(
            !(boolean) f.get("expired") && (boolean) f.get("active"),
            409,
            "Coupon expired or paused");
        require(
            sub.intValue() >= (int) f.get("minimum"),
            409,
            "Spend at least ₹" + f.get("minimum") + " on items");
        promo = (String) f.get("id");
        require(
            db.count("select count(*) from orders where promo_id=? and status<>'CANCELLED'", promo)
                < (int) f.get("usage_limit"),
            409,
            "Coupon fully redeemed");
        require(
            db.count(
                    "select count(*) from orders where promo_id=? and customer_id=? and"
                        + " status<>'CANCELLED'",
                    promo,
                    me())
                < (int) f.get("per_customer"),
            409,
            "Personal coupon limit reached");
        discount = BigDecimal.valueOf((int) f.get("amount"));
      }
      if (use.member) {
        var p = pass();
        require(
            !free && !p.isEmpty() && ((Number) p.get("remaining")).intValue() > 0,
            409,
            "No eligible membership delivery");
        pass = (String) p.get("id");
        free = true;
      }
      if (use.credit) {
        var cs = credits();
        require(!cs.isEmpty(), 409, "No unused late credit");
        credit = (String) cs.getFirst().get("order_id");
        discount = discount.add(BigDecimal.valueOf(30));
      }
    }
    var net = sub.subtract(discount);
    require(net.signum() > 0, 409, "Discount must be smaller than the item total");
    var fee = BigDecimal.valueOf(free ? 0 : 35);
    var tax = net.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_UP);
    var total = net.add(tax).add(fee);
    if (use != null && use.expected_total != null)
      require(total.compareTo(use.expected_total) == 0, 409, "Price changed. Review your bill.");
    return new Price(discount, net, tax, fee, total, promo, pass, credit);
  }
}
