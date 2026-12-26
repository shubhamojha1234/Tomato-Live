package live.tomato;

import static live.tomato.Problem.require;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class OrderSupport {
  private final Db db;
  private final OrderStore orders;

  OrderSupport(Db db, OrderStore orders) {
    this.db = db;
    this.orders = orders;
  }

  enum Category {
    LATE_ORDER,
    MISSING_ITEM,
    WRONG_ITEM,
    PAYMENT_ISSUE
  }

  record TicketReport(@NotNull Category category, @NotBlank @Size(max = 1000) String description) {}

  record Resolution(@NotBlank @Size(max = 1000) String resolution) {}

  @PostMapping("/orders/{id}/tickets")
  @Transactional
  Map<String, Object> report(@PathVariable String id, @Valid @RequestBody TicketReport report) {
    allow("CUSTOMER");
    orders.authorize(orders.read(id));
    var created =
        db.rows(
            """
            insert into support_tickets(order_id,category,description)
            values(?,?,?) on conflict (order_id,category) where status='OPEN' do nothing
            returning id,order_id,category,description,status,created_at
            """,
            id,
            report.category.name(),
            report.description.strip());
    require(!created.isEmpty(), 409, "You already have an open ticket for this issue.");
    return created.getFirst();
  }

  @GetMapping("/orders/{id}/tickets")
  List<?> tickets(@PathVariable String id) {
    allow("CUSTOMER");
    orders.authorize(orders.read(id));
    return db.rows(
        """
select id,order_id,category,description,status,created_at,resolution,resolved_at,agent_id,escalated
from support_tickets where order_id=? order by created_at desc
""",
        id);
  }

  @GetMapping("/admin/tickets")
  List<?> inbox(
      @RequestParam(defaultValue = "OPEN") String status,
      @RequestParam(defaultValue = "0") int page) {
    allow("ADMIN");
    require(
        Set.of("OPEN", "RESOLVED").contains(status) && page >= 0 && page < 1000000,
        400,
        "Invalid filter");
    return db.rows(
        """
select t.*,s.restaurant,s.status order_status,s.total,s.payment_status,s.refund_status
from (select * from support_tickets where status=? order by escalated desc,created_at desc,id limit 25 offset ?) t
join (
"""
            + OrderStore.SUMMARY
            + ") s on s.id=t.order_id order by t.escalated desc,t.created_at desc,t.id",
        status,
        page * 25);
  }

  Map<String, Object> ticket(String id, boolean lock) {
    allow("CUSTOMER", "ADMIN");
    var t = db.one("select * from support_tickets where id=?" + (lock ? " for update" : ""), id);
    orders.authorize(orders.read((String) t.get("order_id")));
    return t;
  }

  @GetMapping("/tickets/{id}/messages")
  List<?> conversation(@PathVariable String id) {
    ticket(id, false);
    return db.rows(
        "select m.id,m.kind,m.message,m.sent_at,u.name,u.role from case_messages m join users u on"
            + " u.id=m.actor where ticket_id=? order by m.id",
        id);
  }

  enum Action {
    MESSAGE,
    ESCALATE,
    TAKEOVER
  }

  record Chat(@NotNull Action action, @Size(max = 1000) String message) {}

  @PostMapping("/tickets/{id}/messages")
  @Transactional
  List<?> reply(@PathVariable String id, @Valid @RequestBody Chat body) {
    var t = ticket(id, true);
    require("OPEN".equals(t.get("status")), 409, "This case is resolved");
    String message =
        switch (body.action) {
          case MESSAGE -> {
            require(body.message != null && !body.message.isBlank(), 400, "Write a message");
            require(
                !role().equals("ADMIN") || me().equals(t.get("agent_id")),
                409,
                "Take over this case first");
            yield body.message.strip();
          }
          case ESCALATE -> {
            require(!(boolean) t.get("escalated"), 409, "Already escalated");
            db.run("update support_tickets set escalated=true where id=?", id);
            yield "Escalated for priority review";
          }
          case TAKEOVER -> {
            allow("ADMIN");
            require(!me().equals(t.get("agent_id")), 409, "Already assigned");
            db.run("update support_tickets set agent_id=? where id=?", me(), id);
            yield "Agent joined the conversation";
          }
        };
    db.run(
        "insert into case_messages(ticket_id,actor,kind,message) values(?,?,?,?)",
        id,
        me(),
        body.action.name(),
        message);
    return conversation(id);
  }

  @PostMapping("/admin/tickets/{id}/resolve")
  @Transactional
  Map<String, Object> resolve(@PathVariable String id, @Valid @RequestBody Resolution body) {
    allow("ADMIN");
    var rows =
        db.rows(
            """
update support_tickets set status='RESOLVED',resolution=?,resolved_by=?,resolved_at=clock_timestamp()
where id=? and status='OPEN' returning *
""",
            body.resolution.strip(),
            me(),
            id);
    require(!rows.isEmpty(), 409, "Ticket is no longer open.");
    db.run(
        "insert into case_messages(ticket_id,actor,kind,message) values(?,?,'RESOLVED',?)",
        id,
        me(),
        body.resolution.strip());
    return rows.getFirst();
  }
}
