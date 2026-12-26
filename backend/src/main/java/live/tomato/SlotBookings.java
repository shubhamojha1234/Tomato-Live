package live.tomato;

import static live.tomato.Problem.require;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

// SQL identifiers are fixed by these two constants, never read from request data.
enum SlotBookings {
  PICKUP("pickup"),
  DELIVERY("delivery");
  final String kind;

  SlotBookings(String kind) {
    this.kind = kind;
  }

  record Locked(Instant starts, int capacity, int booked) {}

  // Checkout and capacity edits share a row lock. Count in a separate statement
  // after taking the lock to see competing commits under READ COMMITTED.
  private Locked lock(Db db, String restaurant, String id) {
    var row =
        db.one(
            "select starts_at,capacity from "
                + kind
                + "_slots where restaurant_id=? and id=? for update",
            restaurant,
            id);
    var start = ((Timestamp) row.get("starts_at")).toInstant();
    require(start.isAfter(Instant.now()), 409, "This " + kind + " time has passed.");
    int booked =
        db.count(
            "select count(*) from orders where " + kind + "_slot_id=? and status<>'CANCELLED'", id);
    return new Locked(start, (int) row.get("capacity"), booked);
  }

  Instant reserve(Db db, String restaurant, String id) {
    var slot = lock(db, restaurant, id);
    require(
        slot.booked < slot.capacity,
        409,
        "This " + kind + " time just filled up. Choose another time.");
    return slot.starts;
  }

  Map<String, Object> resize(Db db, String restaurant, String id, int capacity) {
    var slot = lock(db, restaurant, id);
    require(capacity >= slot.booked, 409, "Capacity cannot be smaller than the number of orders.");
    return db.one(
        "update " + kind + "_slots set capacity=? where id=? returning *,capacity-? remaining",
        capacity,
        id,
        slot.booked);
  }
}
