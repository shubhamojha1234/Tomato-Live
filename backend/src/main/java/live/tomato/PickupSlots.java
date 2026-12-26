package live.tomato;

import static live.tomato.Problem.require;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class PickupSlots {
  final Db db;

  PickupSlots(Db db) {
    this.db = db;
  }

  record NewSlot(@NotNull OffsetDateTime starts_at, @Min(1) @Max(500) int capacity) {}

  record Capacity(@Min(1) @Max(500) int capacity) {}

  @PostMapping("/restaurant/pickup-slots")
  Map<String, Object> addSlot(@Valid @RequestBody NewSlot body) {
    allow("RESTAURANT");
    var time = body.starts_at.truncatedTo(ChronoUnit.MINUTES);
    require(time.toInstant().isAfter(Instant.now()), 400, "Choose a future pickup time.");
    var slots =
        db.rows(
            """
            insert into pickup_slots(restaurant_id,starts_at,capacity) values(?,?,?)
            on conflict (restaurant_id,starts_at) do nothing returning *,capacity remaining
            """,
            me(),
            time,
            body.capacity);
    require(!slots.isEmpty(), 409, "This time already exists. Edit its capacity instead.");
    return slots.getFirst();
  }

  // Pickup suggestions and checkout must agree about which orders consume capacity.
  static final String UPCOMING =
      """
select s.id,s.restaurant_id,s.starts_at,s.capacity,
  s.capacity-(select count(*) from orders o where o.pickup_slot_id=s.id and o.status<>'CANCELLED') remaining
from pickup_slots s where s.starts_at>now()
""";

  @GetMapping("/restaurants/{id}/pickup-slots")
  List<?> slots(@PathVariable String id) {
    allow("RESTAURANT", "CUSTOMER");
    if (role().equals("RESTAURANT"))
      require(id.equals(me()), 403, "Only your restaurant's slots are available.");
    return db.rows(UPCOMING + " and s.restaurant_id=? order by s.starts_at", id);
  }

  @PutMapping("/restaurant/pickup-slots/{id}")
  @Transactional
  Map<String, Object> adjustSlot(@PathVariable String id, @Valid @RequestBody Capacity body) {
    allow("RESTAURANT");
    return SlotBookings.PICKUP.resize(db, me(), id, body.capacity);
  }
}
