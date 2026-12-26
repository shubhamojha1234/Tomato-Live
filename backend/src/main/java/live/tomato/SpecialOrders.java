package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/prototypes")
class SpecialOrders {
  final Db db;

  SpecialOrders(Db db) {
    this.db = db;
  }

  @Value("${DEMO_ENABLED:false}")
  boolean demo;

  @Value("${RESCUE_DEMO:true}")
  boolean rescue;

  @Value("${TRAIN_DEMO:true}")
  boolean train;

  @Value("${CORPORATE_DEMO:true}")
  boolean corporate;

  void gate(boolean enabled) {
    allow("CUSTOMER");
    require(demo && enabled, 404, "This prototype is disabled");
  }

  @GetMapping("/flags")
  Map<String, Boolean> flags() {
    allow("CUSTOMER");
    return Map.of("rescue", demo && rescue, "train", demo && train, "corporate", demo && corporate);
  }

  void onCancellation(String id) {
    if (demo && rescue)
      db.run(
          "insert into rescue_listings(source_order,expires_at) select o.id,now()+interval '20"
              + " minutes' from orders o where o.id=? and o.status='CANCELLED' and o.pickup_slot_id"
              + " is null and o.gift_recipient is null and exists(select 1 from order_history h"
              + " where h.order_id=o.id and h.status='READY' and h.at>now()-interval '20 minutes')",
          id);
  }

  @GetMapping("/rescue")
  List<?> rescueList() {
    gate(rescue);
    return db.rows(
        """
select l.id,l.expires_at,u.name restaurant,string_agg(i.quantity||' × '||i.name,', ') dishes,round(o.subtotal*0.5,2) test_price
from rescue_listings l join orders o on o.id=l.source_order join users u on u.id=o.restaurant_id join order_items i on i.order_id=o.id
where l.claimed_by is null and l.expires_at>clock_timestamp() and o.customer_id<>? group by l.id,u.name,o.subtotal
""",
        me());
  }

  @PostMapping("/rescue/{id}")
  void reserveRescue(@PathVariable String id) {
    gate(rescue);
    require(
        db.run(
                "update rescue_listings l set claimed_by=? from orders o where o.id=l.source_order"
                    + " and o.customer_id<>? and l.id=? and l.claimed_by is null and"
                    + " expires_at>clock_timestamp()",
                me(),
                me(),
                id)
            == 1,
        409,
        "Unavailable or already claimed");
  }

  record Train(
      @NotBlank String item_id,
      @Pattern(regexp = "[AB][1-9]") @NotNull String coach,
      @Min(1) @Max(72) int seat) {}

  @PostMapping("/train")
  Map<String, Object> trainSeat(@Valid @RequestBody Train t) {
    gate(train);
    return db.one(
        "insert into train_previews(customer_id,item_id,coach,seat) select ?,i.id,?,? from"
            + " menu_listings i join menu_categories c on i.category_id=c.id join restaurants r on"
            + " r.id=c.restaurant_id where i.id=? and i.available and not i.deleted and r.listed"
            + " and taking_orders(r) returning *",
        me(),
        t.coach,
        t.seat,
        t.item_id);
  }

  @GetMapping("/train")
  List<?> trainHistory() {
    gate(train);
    return db.rows(
        "select t.*,i.name from train_previews t join menu_items i on t.item_id=i.id where"
            + " customer_id=? order by t.created_at desc limit 10",
        me());
  }

  record Department(@Pattern(regexp = "Engineering|Sales|Operations") @NotNull String department) {}

  @PostMapping("/account")
  void account(@Valid @RequestBody Department d) {
    gate(corporate);
    db.run("insert into meal_accounts(customer_id,department) values(?,?)", me(), d.department);
  }

  @GetMapping("/expenses")
  Map<String, Object> expenses() {
    gate(corporate);
    return Map.of(
        "account",
        db.rows("select * from meal_accounts where customer_id=?", me()),
        "expenses",
        db.rows(
            "select o.id,o.total,e.purpose,e.created_at,u.name restaurant from meal_expenses e join"
                + " orders o on e.order_id=o.id join users u on u.id=o.restaurant_id where"
                + " e.customer_id=? order by e.created_at desc",
            me()),
        "eligible",
        db.rows(
            "select o.id,o.total,u.name restaurant from orders o join users u on"
                + " u.id=o.restaurant_id where o.customer_id=? and o.status='DELIVERED' and"
                + " o.gift_recipient is null and not exists(select 1 from meal_expenses where"
                + " order_id=o.id) order by o.created_at desc",
            me()));
  }

  record Expense(@NotBlank @Size(max = 120) String purpose) {}

  @PostMapping("/expenses/{id}")
  @Transactional
  void submitExpense(@PathVariable String id, @Valid @RequestBody Expense x) {
    gate(corporate);
    db.one("select customer_id from meal_accounts where customer_id=? for update", me());
    require(
        db.run(
                """
insert into meal_expenses(order_id,customer_id,purpose)
select o.id,o.customer_id,? from orders o join meal_accounts m on m.customer_id=o.customer_id
where o.id=? and o.customer_id=? and o.status='DELIVERED' and o.gift_recipient is null
and o.total+(select coalesce(sum(a.total),0) from meal_expenses e join orders a on a.id=e.order_id where e.customer_id=o.customer_id)<=m.allowance
""",
                x.purpose,
                id,
                me())
            == 1,
        409,
        "Ineligible order or demo allowance exceeded");
  }
}
