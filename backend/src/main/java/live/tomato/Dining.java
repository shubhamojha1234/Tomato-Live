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
@RequestMapping("/api/dining")
class Dining {
  final Db db;

  Dining(Db db) {
    this.db = db;
  }

  record Seating(
      @NotNull OffsetDateTime starts_at,
      @Min(1) @Max(500) int seats,
      @Size(max = 150) String deal) {}

  @PostMapping("/slots")
  @Transactional
  Map<String, Object> seating(@Valid @RequestBody Seating s) {
    allow("RESTAURANT");
    db.serialize("dining:" + me());
    require(s.starts_at.toInstant().isAfter(Instant.now()), 400, "Choose a future seating");
    require(
        db.count(
                "select count(*) from dining_slots where restaurant_id=? and abs(extract(epoch from"
                    + " starts_at-?::timestamptz))<3600",
                me(),
                s.starts_at)
            == 0,
        409,
        "Allow an hour between seatings");
    return db.one(
        "insert into dining_slots(restaurant_id,starts_at,seats,deal) values(?,?,?,?) returning *",
        me(),
        s.starts_at,
        s.seats,
        s.deal);
  }

  @GetMapping("/slots")
  List<?> seatings() {
    allow("RESTAURANT", "CUSTOMER");
    return db.rows(
        "select s.*,u.name"
            + " restaurant,a.address,st_dwithin(a.point,st_setsrid(st_makepoint(?,?),4326)::geography,?)"
            + " near_acharya,s.seats-coalesce((select sum(party) from reservations where"
            + " slot_id=s.id and not cancelled),0) remaining from dining_slots s join users u on"
            + " u.id=s.restaurant_id join restaurant_addresses a on a.restaurant_id=s.restaurant_id"
            + " where starts_at>clock_timestamp() and (? or s.restaurant_id=?) order by starts_at",
        StorefrontCollections.LONGITUDE,
        StorefrontCollections.LATITUDE,
        StorefrontCollections.RADIUS_METRES,
        role().equals("CUSTOMER"),
        me());
  }

  int booked(String id, boolean kitchen) {
    var slot =
        db.one(
            "select *,starts_at>clock_timestamp() future from dining_slots where id=? for update",
            id);
    require(
        !kitchen || me().equals(slot.get("restaurant_id")),
        403,
        "Another restaurant owns this seating");
    require((boolean) slot.get("future"), 409, "This seating has started");
    return db.count(
        "select coalesce(sum(party),0) from reservations where slot_id=? and not cancelled", id);
  }

  record Count(@Min(1) @Max(500) int count) {}

  @PutMapping("/slots/{id}")
  @Transactional
  void resizeDining(@PathVariable String id, @Valid @RequestBody Count n) {
    allow("RESTAURANT");
    require(booked(id, true) <= n.count, 409, "Capacity cannot displace existing guests");
    db.run("update dining_slots set seats=? where id=?", n.count, id);
  }

  @PostMapping("/slots/{id}/book")
  @Transactional
  Map<String, Object> book(@PathVariable String id, @RequestBody @Valid Count n) {
    allow("CUSTOMER");
    db.serialize("reserve:" + me());
    var used = booked(id, false);
    require(
        used + n.count <= db.count("select seats from dining_slots where id=?", id),
        409,
        "Not enough seats left");
    require(
        db.count(
                "select count(*) from reservations b join dining_slots s on s.id=b.slot_id join"
                    + " dining_slots target on target.id=? where b.customer_id=? and not"
                    + " b.cancelled and abs(extract(epoch from s.starts_at-target.starts_at))<3600",
                id,
                me())
            == 0,
        409,
        "You already have an overlapping booking");
    return db.one(
        "insert into reservations(customer_id,slot_id,party) values(?,?,?) returning *",
        me(),
        id,
        n.count);
  }

  @GetMapping("/reservations")
  List<?> bookings() {
    allow("CUSTOMER", "RESTAURANT");
    return db.rows(
        "select b.*,s.starts_at,s.deal,k.name restaurant,u.name guest from reservations b join"
            + " dining_slots s on b.slot_id=s.id join users k on k.id=s.restaurant_id join users u"
            + " on u.id=b.customer_id where (case when ? then b.customer_id else s.restaurant_id"
            + " end)=? order by s.starts_at desc",
        role().equals("CUSTOMER"),
        me());
  }

  @PostMapping("/reservations/{id}/cancel")
  @Transactional
  void cancelTable(@PathVariable String id) {
    allow("CUSTOMER", "RESTAURANT");
    require(
        db.run(
                "update reservations b set cancelled=true from dining_slots s where b.slot_id=s.id"
                    + " and b.id=? and ? in (b.customer_id,s.restaurant_id) and"
                    + " s.starts_at>clock_timestamp() and not b.cancelled",
                id,
                me())
            == 1,
        409,
        "Cannot cancel this booking");
  }
}
