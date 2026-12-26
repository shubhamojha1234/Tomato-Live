package live.tomato;

import static live.tomato.Problem.require;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class DeliverySlots {
  private final Db db;

  DeliverySlots(Db db) {
    this.db = db;
  }

  record NewWindow(
      @NotNull OffsetDateTime starts_at,
      @NotNull OffsetDateTime ends_at,
      @Min(1) @Max(500) int capacity) {}

  record WindowCapacity(@Min(1) @Max(500) int capacity) {}

  @PostMapping("/restaurant/delivery-slots")
  @Transactional
  Map<String, Object> addWindow(@Valid @RequestBody NewWindow body) {
    allow("RESTAURANT");
    db.serialize("delivery-windows:" + me());
    require(
        body.starts_at.toInstant().isAfter(Instant.now()) && body.ends_at.isAfter(body.starts_at),
        400,
        "Choose a future delivery window with an end after the start.");
    require(
        db.count(
                "select count(*) from delivery_slots where restaurant_id=? and starts_at<? and"
                    + " ends_at>?",
                me(),
                body.ends_at,
                body.starts_at)
            == 0,
        409,
        "This delivery window overlaps an existing one.");
    return db.one(
        """
        insert into delivery_slots(restaurant_id,starts_at,ends_at,capacity) values(?,?,?,?)
        returning *,capacity remaining
        """,
        me(),
        body.starts_at,
        body.ends_at,
        body.capacity);
  }

  @GetMapping("/restaurants/{id}/delivery-slots")
  List<?> deliveryWindows(@PathVariable String id) {
    allow("RESTAURANT", "CUSTOMER");
    if (role().equals("RESTAURANT"))
      require(id.equals(me()), 403, "Only your own restaurant can be managed.");
    return db.rows(
        """
select s.*,s.capacity-(select count(*) from orders o where o.delivery_slot_id=s.id and o.status<>'CANCELLED') remaining
from delivery_slots s where s.restaurant_id=? and s.starts_at>clock_timestamp() order by s.starts_at
""",
        id);
  }

  @PutMapping("/restaurant/delivery-slots/{id}")
  @Transactional
  Map<String, Object> resizeWindow(
      @PathVariable String id, @Valid @RequestBody WindowCapacity body) {
    allow("RESTAURANT");
    return SlotBookings.DELIVERY.resize(db, me(), id, body.capacity);
  }
}
