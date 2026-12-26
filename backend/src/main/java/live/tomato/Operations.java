package live.tomato;

import static live.tomato.Security.*;

import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
class Operations {
  final Db db;

  Operations(Db db) {
    this.db = db;
  }

  @GetMapping("/api/admin/stats")
  Map<String, Object> dashboard() {
    allow("ADMIN");
    var result =
        db.one(
            """
select count(*) total_orders,count(*) filter(where status not in ('DELIVERED','CANCELLED')) active_orders,
count(*) filter(where status='CANCELLED') cancelled_orders,count(*) filter(where status='DELIVERED') completed_orders,
round(avg(extract(epoch from updated_at-greatest(created_at,dispatch_at))/60) filter(where status='DELIVERED' and pickup_slot_id is null),1) average_delivery_minutes,
(select count(*) from dispatch_events e join orders o on o.id=e.order_id where o.dispatch_at is null or o.dispatch_at<=now()) pending_dispatches,
(select count(*) from delay_classifications) delayed_orders from orders
""");
    result.putAll(
        db.one(
            """
select count(*) filter(where online) online_riders,count(*) filter(where online and active+reserved<capacity) available_riders,
count(*) filter(where active>0) busy_riders from riders
"""));
    result.put(
        "payments",
        db.rows(
            """
select case when p.status='REFUNDED' then p.status
            when r.state is not null then 'REFUND_'||r.state
            else coalesce(a.state,p.status) end status,count(*) count,sum(p.amount) amount
from (select distinct on(order_id) order_id,status,amount from payments order by order_id,created_at desc) p
left join (select distinct on(order_id) order_id,state from payment_attempts order by order_id,created_at desc) a using(order_id)
left join order_refunds r using(order_id) group by 1
"""));
    result.put(
        "restaurants",
        db.rows(
            "select u.name,u.id,count(*) orders,coalesce(sum(o.total) filter(where"
                + " status='DELIVERED'),0) sales from orders o join users u on u.id=o.restaurant_id"
                + " group by u.id order by orders desc limit 50"));
    result.put(
        "riders",
        db.rows(
            "select u.name,u.id,count(*) filter(where d.earnings>0) deliveries,sum(d.earnings)"
                + " earnings from deliveries d join users u on u.id=d.rider_id group by u.id order"
                + " by deliveries desc limit 50"));
    result.put(
        "delays",
        db.rows("select reason,count(*) count from delay_classifications group by reason"));
    return result;
  }

  @GetMapping("/api/performance")
  Map<String, Object> performance() {
    allow("RIDER", "RESTAURANT");
    return role().equals("RIDER")
        ? db.one(
            "select count(*) filter(where earnings>0) completed,coalesce(sum(earnings),0) earnings"
                + " from deliveries where rider_id=?",
            me())
        : db.one(
            "select count(*) orders,count(*) filter(where status='DELIVERED')"
                + " completed,coalesce(sum(total) filter(where status='DELIVERED'),0) sales from"
                + " orders where restaurant_id=?",
            me());
  }
}
