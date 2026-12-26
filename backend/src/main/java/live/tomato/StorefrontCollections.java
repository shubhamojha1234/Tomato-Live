package live.tomato;

import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
class StorefrontCollections {
  private final Db db;

  StorefrontCollections(Db db) {
    this.db = db;
  }

  // Acharya Institute of Technology, Bengaluru. PostGIS takes longitude first.
  static final double LATITUDE = 13.0833861, LONGITUDE = 77.4840194;
  static final int RADIUS_METRES = 3000, WINDOW_MINUTES = 30;

  static final String DISHES =
      """
select r.id restaurant_id,u.name restaurant,i.id item_id,i.name,i.price,i.image,i.veg
from restaurants r join users u on u.id=r.id
join menu_categories c on c.restaurant_id=r.id join menu_listings i on i.category_id=c.id
where r.listed and taking_orders(r) and i.available is true and i.deleted is false and (not ? or i.veg is true)
""";

  record Suggestions(
      List<Map<String, Object>> lunch,
      List<Map<String, Object>> quick_pickup,
      int radius_metres,
      int window_minutes) {}

  @GetMapping("/api/collections")
  Suggestions collections(@RequestParam(defaultValue = "false") boolean veg) {
    // Show different dishes first when multiple restaurants offer the same item.
    var lunch =
        db.rows(
            "with dishes as ("
                + DISHES
                + """
and i.price<150)
select * from dishes order by row_number() over(partition by lower(name) order by price,item_id),price,item_id
""",
            veg);

    // One row per restaurant, using its first available time and cheapest qualifying dish.
    var nearby =
        db.rows(
            "with dishes as ("
                + DISHES
                + "), upcoming as ("
                + PickupSlots.UPCOMING
                + """
                and s.starts_at<=now()+make_interval(mins=>?)),
                campus as (select st_setsrid(st_makepoint(?,?),4326)::geography point)
                select d.*,p.id pickup_slot_id,p.starts_at,p.remaining,
                  round(st_distance(a.point,campus.point))::int distance_metres
                from restaurant_addresses a cross join campus
                cross join lateral (select * from upcoming where restaurant_id=a.restaurant_id
                  and remaining>0 order by starts_at limit 1) p
                cross join lateral (select * from dishes where restaurant_id=a.restaurant_id
                  order by price,item_id limit 1) d
                where st_dwithin(a.point,campus.point,?)
                order by p.starts_at,distance_metres,d.restaurant_id
                """,
            veg,
            WINDOW_MINUTES,
            LONGITUDE,
            LATITUDE,
            RADIUS_METRES);
    return new Suggestions(lunch, nearby, RADIUS_METRES, WINDOW_MINUTES);
  }
}
