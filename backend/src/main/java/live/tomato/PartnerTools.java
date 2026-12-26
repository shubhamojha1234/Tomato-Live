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
class PartnerTools {
  final Db db;

  PartnerTools(Db db) {
    this.db = db;
  }

  record Setup(
      @NotBlank @Size(max = 100) String cuisine,
      @NotBlank @Size(max = 240) String address,
      @NotBlank @Size(max = 50) String contact,
      @NotNull LocalTime opens,
      @NotNull LocalTime closes,
      boolean paused) {}

  @PutMapping("/restaurant/setup")
  @Transactional
  void setup(@RequestBody @Valid Setup f) {
    allow("RESTAURANT");
    require(!f.opens.equals(f.closes), 400, "Use different opening and closing times");
    db.run(
        "update restaurants set cuisine=?,contact=?,opens=?,closes=?,is_open=?,onboarded=true where"
            + " id=?",
        f.cuisine,
        f.contact,
        f.opens,
        f.closes,
        !f.paused,
        me());
    db.run("update restaurant_addresses set address=? where restaurant_id=?", f.address, me());
  }

  @GetMapping("/restaurant/report")
  Map<String, Object> reportShop() {
    allow("RESTAURANT");
    return Map.of(
        "shop",
        db.one(
            "select r.*,a.address from restaurants r join restaurant_addresses a on"
                + " a.restaurant_id=r.id where r.id=?",
            me()),
        "summary",
        db.one(
            "select count(*) filter(where status='CANCELLED') cancellations,count(*) filter(where"
                + " status='DELIVERED') completed,coalesce(sum(total) filter(where"
                + " status='DELIVERED'),0) sales,coalesce(sum(subtotal) filter(where"
                + " status='DELIVERED'),0) test_payout from orders where restaurant_id=?",
            me()),
        "dishes",
        db.rows(
            "select l.name,sum(l.quantity) sold,sum(l.quantity*l.price) gross from order_items l"
                + " join orders o on o.id=l.order_id where o.restaurant_id=? and"
                + " o.status='DELIVERED' group by l.name order by sold desc",
            me()),
        "ads",
        db.rows(
            "select a.*,count(v.customer_id) views,count(*) filter(where v.clicked) clicks from"
                + " demo_ads a left join ad_visits v on v.ad_id=a.id where a.restaurant_id=? group"
                + " by a.id",
            me()));
  }

  record Ad(@NotBlank @Size(max = 90) String headline) {}

  @PostMapping("/restaurant/ads")
  Map<String, Object> ad(@Valid @RequestBody Ad a) {
    allow("RESTAURANT");
    return db.one(
        "insert into demo_ads(restaurant_id,headline) values(?,?) returning *", me(), a.headline);
  }

  @PostMapping("/restaurant/ads/{id}")
  Map<String, Object> toggleAd(@PathVariable String id) {
    allow("RESTAURANT");
    return db.one(
        "update demo_ads set active=not active where restaurant_id=? and id=? returning *",
        me(),
        id);
  }

  @GetMapping("/demo-ads")
  List<?> ads() {
    allow("CUSTOMER");
    return db.rows(
        "select a.*,u.name from demo_ads a join restaurants r on r.id=a.restaurant_id join users u"
            + " on u.id=r.id where active and r.listed and taking_orders(r) order by a.id limit"
            + " 10");
  }

  @PostMapping("/demo-ads/{id}")
  void seen(@PathVariable String id, @RequestParam(defaultValue = "false") boolean clicked) {
    allow("CUSTOMER");
    require(
        db.run(
                "insert into ad_visits select id,?,? from demo_ads where id=? and active on"
                    + " conflict(ad_id,customer_id) do update set clicked=excluded.clicked or"
                    + " ad_visits.clicked",
                me(),
                clicked,
                id)
            == 1,
        404,
        "Ad is inactive");
  }

  record RiderSetup(
      @Pattern(regexp = "Bicycle|Scooter|Motorbike") @NotNull String vehicle,
      @NotBlank @Size(max = 100) String zone) {}

  @PutMapping("/rider/setup")
  void riderSetup(@RequestBody @Valid RiderSetup f) {
    allow("RIDER");
    db.run("update riders set vehicle=?,zone=? where id=?", f.vehicle, f.zone, me());
  }

  @GetMapping("/rider/report")
  Map<String, Object> reportRider() {
    allow("RIDER");
    return Map.of(
        "profile",
        db.one("select vehicle,zone from riders where id=?", me()),
        "trips",
        db.rows(
            "select d.order_id,d.earnings,d.ended_at,case when o.total>=500 then 10 else 0 end"
                + " incentive from deliveries d join orders o on o.id=d.order_id where d.rider_id=?"
                + " and o.status='DELIVERED' order by d.ended_at desc",
            me()),
        "requests",
        db.rows("select * from rider_cases where rider_id=? order by created_at desc", me()));
  }

  record Note(@NotBlank @Size(max = 500) String text) {}

  @PostMapping("/rider/help/{order}")
  Map<String, Object> riderHelp(@PathVariable String order, @RequestBody @Valid Note n) {
    allow("RIDER");
    return db.one(
        "insert into rider_cases(order_id,rider_id,issue) select o.id,d.rider_id,? from orders o"
            + " join deliveries d on d.order_id=o.id where d.rider_id=? and o.id=? and o.status in"
            + " ('READY','PICKED_UP') returning *",
        n.text,
        me(),
        order);
  }

  @GetMapping("/admin/rider-help")
  List<?> riderInbox() {
    allow("ADMIN");
    return db.rows("select * from rider_cases where reply is null order by created_at");
  }

  @PostMapping("/admin/rider-help/{id}")
  Map<String, Object> respond(@PathVariable String id, @RequestBody @Valid Note n) {
    allow("ADMIN");
    return db.one(
        "update rider_cases set reply=? where id=? and reply is null returning *", n.text, id);
  }
}
