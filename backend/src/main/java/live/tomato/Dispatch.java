package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Configuration
class DispatchQueue {
  @Bean
  Declarables queues(@Value("${dispatch.queue:orders.ready}") String name) {
    return new Declarables(
        QueueBuilder.durable(name)
            .deadLetterExchange("")
            .deadLetterRoutingKey(name + ".dead")
            .build(),
        QueueBuilder.durable(name + ".dead").build());
  }
}

@Service
class Relay {
  final RabbitTemplate rabbit;
  final Db db;
  final String queue;

  Relay(RabbitTemplate rabbit, Db db, @Value("${dispatch.queue:orders.ready}") String queue) {
    this.rabbit = rabbit;
    this.db = db;
    this.queue = queue;
  }

  // Commit a short lease before publishing. Lost publications become visible again.
  @Scheduled(fixedDelay = 180)
  public void publish() {
    var due =
        db.rows(
            """
update dispatch_events set due=clock_timestamp()+interval '5 seconds'
where order_id in (select order_id from dispatch_events where due<=now() order by due limit 80 for update skip locked)
returning order_id
""");
    for (var row : due) rabbit.convertAndSend(queue, (String) row.get("order_id"));
  }
}

@Service
class Dispatch {
  final Db db;
  final OrderStore orders;
  final Locations gps;
  final double radius;

  Dispatch(Db db, OrderStore orders, Locations gps, @Value("${RADIUS_KM:5}") double radius) {
    this.db = db;
    this.orders = orders;
    this.gps = gps;
    this.radius = radius;
  }

  void finish(String id) {
    db.run("delete from dispatch_events where order_id=?", id);
  }

  void wakeAtExpiry(String id) {
    db.run(
        "update dispatch_events set due=(select expires_at from rider_offers where order_id=? and"
            + " state='OPEN') where order_id=?",
        id,
        id);
  }

  @RabbitListener(queues = "${dispatch.queue:orders.ready}", concurrency = "4")
  @Transactional
  public void match(String id) {
    var o = orders.lock(id);
    if (o.get("pickup_slot_id") != null
        || !"READY".equals(o.get("status"))
        || o.get("rider_id") != null) {
      finish(id);
      return;
    }
    // A stale or prematurely delivered broker message cannot bypass the stored cutoff.
    if (Boolean.TRUE.equals(o.get("dispatch_waiting"))) {
      orders.schedule(id);
      return;
    }
    var open =
        db.rows(
            "select rider_id,expires_at>clock_timestamp() valid from rider_offers where order_id=?"
                + " and state='OPEN'",
            id);
    if (!open.isEmpty()) {
      var current = open.getFirst();
      if ((boolean) current.get("valid") && gps.current((String) current.get("rider_id")) != null) {
        wakeAtExpiry(id);
        return;
      }
      orders.release(id, "EXPIRED");
    }
    var nearby = gps.nearby((double) o.get("pickup_lat"), (double) o.get("pickup_lng"), radius);
    var riders = nearby.stream().map(Locations.Candidate::id).collect(Collectors.joining(","));
    var eligible =
        db.rows(
            """
select id,capacity-active-reserved slots from riders where online and active+reserved<capacity
and id=any(string_to_array(?,',')) and not exists
(select 1 from rider_offers f where f.rider_id=riders.id and f.order_id=? and f.state in ('EXPIRED','REJECTED')
and f.created_at>now()-interval '60 seconds')
""",
            riders,
            id);
    var ids = eligible.stream().map(row -> row.get("id")).collect(Collectors.toSet());
    boolean surge =
        db.count(
                "select count(*) from dispatch_events e join orders o on o.id=e.order_id where"
                    + " o.dispatch_at is null or o.dispatch_at<=now()")
            > eligible.stream().mapToInt(r -> (int) r.get("slots")).sum();
    for (var c : nearby) {
      if (!ids.contains(c.id())) continue;
      var locked =
          db.rows(
              "select active+reserved load from riders where id=? and online and"
                  + " active+reserved<capacity for update skip locked",
              c.id());
      if (locked.isEmpty() || gps.current(c.id()) == null) continue;
      if ((int) locked.getFirst().get("load") > 0 && !compatible(c.id(), id, surge)) continue;
      db.run("update riders set reserved=reserved+1 where id=?", c.id());
      db.run(
          "insert into rider_offers(order_id,rider_id,state,distance_m,surge)"
              + " values(?,?,'OPEN',?,?)",
          id,
          c.id(),
          c.meters(),
          surge);
      wakeAtExpiry(id);
      return;
    }
    db.run(
        "update dispatch_events set"
            + " attempts=attempts+1,due=clock_timestamp()+least(8,1<<least(attempts,3))*interval '1"
            + " second' where order_id=?",
        id);
  }

  // Bound extra travel by grouping only nearby kitchens and drop-offs, before pickup.
  boolean compatible(String rider, String order, boolean surge) {
    return db.count(
            """
select count(*) from orders b join restaurant_addresses ba on ba.restaurant_id=b.restaurant_id,
orders a join restaurant_addresses aa on aa.restaurant_id=a.restaurant_id
where a.id=? and b.id in (select order_id from rider_offers where rider_id=? and state='OPEN'
union select order_id from deliveries where rider_id=? and ended_at is null)
and (b.status<>'READY' or not st_dwithin(aa.point,ba.point,400)
or not st_dwithin(a.destination,b.destination,?))
""",
            order,
            rider,
            rider,
            surge ? 1200 : 750)
        == 0;
  }
}

@RestController
@RequestMapping("/api/riders/{id}/offers")
class Offers {
  final Db db;
  final OrderStore orders;
  final Locations gps;

  Offers(Db db, OrderStore orders, Locations gps) {
    this.db = db;
    this.orders = orders;
    this.gps = gps;
  }

  @GetMapping
  Map<String, Object> offers(
      @PathVariable String id, @RequestParam(defaultValue = "false") boolean details) {
    rider(id);
    String columns =
        details
            ? """
f.id offer_id,f.order_id,f.expires_at,f.distance_m,f.surge,u.name restaurant,
a.address pickup_address,a.lat pickup_lat,a.lng pickup_lng,o.address,o.lat,o.lng,
w.starts_at delivery_start,w.ends_at delivery_end
"""
            : "f.id offer_id,f.order_id";
    return Map.of(
        "offers",
        db.rows(
            "select "
                + columns
                + """
 from rider_offers f join orders o on f.order_id=o.id join users u on u.id=o.restaurant_id
join restaurant_addresses a on a.restaurant_id=u.id
left join delivery_slots w on w.id=o.delivery_slot_id
where o.pickup_slot_id is null and f.rider_id=? and f.state='OPEN' and f.expires_at>clock_timestamp() order by f.expires_at
""",
            id));
  }

  @PostMapping("/{offerId}/accept")
  @Transactional
  Map<String, Object> accept(@PathVariable String id, @PathVariable String offerId) {
    return decide(id, offerId, true);
  }

  @PostMapping("/{offerId}/reject")
  @Transactional
  Map<String, Object> reject(@PathVariable String id, @PathVariable String offerId) {
    return decide(id, offerId, false);
  }

  Map<String, Object> decide(String riderId, String offer, boolean accept) {
    rider(riderId);
    var f = db.one("select order_id,rider_id from rider_offers where id=?", offer);
    require(riderId.equals(f.get("rider_id")), 403, "Offer belongs to another rider");
    String id = (String) f.get("order_id");
    var o = orders.lock(id);
    require(
        o.get("pickup_slot_id") == null
            && !Boolean.TRUE.equals(o.get("dispatch_waiting"))
            && "READY".equals(o.get("status"))
            && o.get("rider_id") == null,
        409,
        "Order no longer available");
    db.one("select id from riders where id=? for update", riderId);
    if (accept) require(gps.current(riderId) != null, 409, "Location unavailable");
    require(
        db.run(
                "update rider_offers set state=? where id=? and state='OPEN' and"
                    + " expires_at>clock_timestamp()",
                accept ? "ACCEPTED" : "REJECTED",
                offer)
            == 1,
        409,
        "Offer expired or closed");
    if (!accept) {
      db.run("update riders set reserved=reserved-1 where id=?", riderId);
      orders.schedule(id);
      return Map.of("order_id", id, "state", "REJECTED");
    }
    require(
        db.run(
                "update riders set reserved=reserved-1,active=active+1 where id=? and online and"
                    + " active<capacity and reserved>0",
                riderId)
            == 1,
        409,
        "Rider offline or full");
    db.run("insert into deliveries(order_id,rider_id,offer_id) values(?,?,?)", id, riderId, offer);
    db.run("delete from dispatch_events where order_id=?", id);
    return orders.read(id);
  }
}
