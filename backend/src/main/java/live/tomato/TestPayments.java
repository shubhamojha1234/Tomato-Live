package live.tomato;

import static live.tomato.Problem.require;
import static live.tomato.Security.*;

import com.fasterxml.jackson.databind.*;
import com.stripe.exception.StripeException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
class PaymentLedger {
  private final Db db;
  private final OrderStore orders;
  private final StripeTestGateway gateway;

  PaymentLedger(Db db, OrderStore orders, StripeTestGateway gateway) {
    this.db = db;
    this.orders = orders;
    this.gateway = gateway;
  }

  record Attempt(String id, String order, long amount, String card) {}

  // Commit the provider idempotency key before the network call. On ambiguous
  // errors, a retry always uses the very same parameters and provider key.
  @Transactional
  Attempt prepare(String id, String card) {
    allow("CUSTOMER");
    var o = orders.lock(id);
    orders.authorize(o);
    require("PLACED".equals(o.get("status")), 409, "Order is closed");
    String status = (String) o.get("payment_status");
    require(Set.of("FAILED", "PENDING", "PROCESSING").contains(status), 409, "Order already paid");
    if ("PROCESSING".equals(status)) {
      var row =
          db.one(
              "select id,test_card,provider,created_at>now()-interval '23 hours' recent from"
                  + " payment_attempts where order_id=? and state='PROCESSING'",
              id);
      require(
          gateway.mode().equals(row.get("provider")) && Boolean.TRUE.equals(row.get("recent")),
          409,
          "Review this payment with support before retrying");
      return new Attempt(
          (String) row.get("id"),
          id,
          StripeTestGateway.minor(o.get("total")),
          (String) row.get("test_card"));
    }
    String attempt =
        db.str(
            "insert into payment_attempts(order_id,provider,test_card) values(?,?,?) returning id",
            id,
            gateway.mode(),
            card);
    return new Attempt(attempt, id, StripeTestGateway.minor(o.get("total")), card);
  }

  @Transactional
  Map<String, Object> settle(String id, String attempt, StripeTestGateway.Result outcome) {
    var o = orders.lock(id);
    var a = db.one("select * from payment_attempts where id=? and order_id=?", attempt, id);
    require(
        gateway.mode().equals(a.get("provider"))
            && (a.get("intent_id") == null || outcome.id().equals(a.get("intent_id"))),
        409,
        "Wrong payment intent");
    if (!"PROCESSING".equals(a.get("state"))) return o;
    require("PLACED".equals(o.get("status")), 409, "Order is closed");
    db.run(
        "update payment_attempts set intent_id=?,state=? where id=?",
        outcome.id(),
        outcome.state(),
        attempt);
    if ("SUCCEEDED".equals(outcome.state()))
      db.run(
          "insert into payments(order_id,amount,status) values(?,?,'SUCCEEDED') on conflict do"
              + " nothing",
          id,
          o.get("total"));
    return orders.read(id);
  }

  @Transactional
  void notify(String event, String kind, JsonNode data) {
    String id = data.at("/metadata/order_id").asText("");
    String externalId = data.path("id").asText("");
    require(
        !id.isBlank() && !event.isBlank() && !externalId.isBlank(),
        400,
        "Missing notification reference");
    var o = orders.lock(id);
    require(
        "inr".equals(data.path("currency").asText())
            && data.path("amount").isIntegralNumber()
            && data.path("amount").asLong() == StripeTestGateway.minor(o.get("total")),
        400,
        "Wrong currency or amount");
    if (db.run(
            "insert into stripe_notifications(event_id,order_id,kind) values(?,?,?) on conflict do"
                + " nothing",
            event,
            id,
            kind)
        == 0) return;
    if (kind.startsWith("refund.")) {
      require(
          db.count(
                  "select count(*) from order_refunds r join payment_attempts a on"
                      + " a.id=r.attempt_id where r.order_id=? and a.intent_id=? and a.provider=?"
                      + " and (r.refund_id is null or r.refund_id=?)",
                  id,
                  data.path("payment_intent").asText(),
                  gateway.mode(),
                  externalId)
              == 1,
          409,
          "Unknown refund");
      recordRefund(
          id,
          new StripeTestGateway.Result(
              externalId, StripeTestGateway.refundState(data.path("status").asText())));
    } else {
      boolean success = kind.equals("payment_intent.succeeded");
      require(
          success
              ? "succeeded".equals(data.path("status").asText())
                  && data.path("amount_received").asLong(-1)
                      == StripeTestGateway.minor(o.get("total"))
              : "requires_payment_method".equals(data.path("status").asText()),
          400,
          "Payment state mismatch");
      settle(
          id,
          data.at("/metadata/attempt_id").asText(),
          new StripeTestGateway.Result(externalId, success ? "SUCCEEDED" : "FAILED"));
    }
  }

  private void recordRefund(String order, StripeTestGateway.Result r) {
    int updated =
        db.run(
            "update order_refunds set refund_id=?,state=?,updated_at=clock_timestamp() where"
                + " order_id=? and state='PENDING'",
            r.id(),
            r.state(),
            order);
    if (updated == 1 && r.state().equals("SUCCEEDED"))
      db.run(
          "insert into payments(order_id,amount,status) select id,total,'REFUNDED' from orders"
              + " where id=? on conflict do nothing",
          order);
  }

  // The order transaction records the refund request. Never send one for a rolled-back
  // cancellation.
  @Scheduled(fixedDelay = 1250)
  @Transactional
  public void refunds() {
    var due =
        db.rows(
            """
            select r.order_id,r.refund_id,a.intent_id,o.total from order_refunds r
            join payment_attempts a on a.id=r.attempt_id join orders o on o.id=r.order_id
            where r.state='PENDING' and r.retry_at<=now() and a.provider=?
            order by r.retry_at limit 1 for update of o,r skip locked
            """,
            gateway.mode());
    if (due.isEmpty()) return;
    var row = due.getFirst();
    String id = (String) row.get("order_id");
    db.run(
        "update order_refunds set retry_at=clock_timestamp()+interval '30 seconds' where"
            + " order_id=?",
        id);
    try {
      recordRefund(
          id,
          gateway.refund(
              id,
              (String) row.get("intent_id"),
              StripeTestGateway.minor(row.get("total")),
              (String) row.get("refund_id")));
    } catch (StripeException e) {
      LoggerFactory.getLogger(PaymentLedger.class)
          .warn("Test refund {} returned HTTP {}", id, e.getStatusCode());
      if (e.getStatusCode() == 400 || e.getStatusCode() == 402)
        db.run("update order_refunds set state='FAILED',updated_at=now() where order_id=?", id);
    }
  }
}

@RestController
@RequestMapping("/api/payments")
class TestPayments {
  final PaymentLedger ledger;
  final StripeTestGateway gateway;
  final ObjectMapper json;

  @Value("${STRIPE_TEST_WEBHOOK_SECRET:}")
  String secret;

  TestPayments(PaymentLedger ledger, StripeTestGateway gateway, ObjectMapper json) {
    this.ledger = ledger;
    this.gateway = gateway;
    this.json = json;
  }

  enum Card {
    SUCCESS,
    DECLINE
  }

  record Charge(@NotNull Card card) {}

  @PostMapping("/test/{id}")
  Map<String, Object> testCharge(@PathVariable String id, @Valid @RequestBody Charge body) {
    var a = ledger.prepare(id, body.card.name());
    try {
      var result = gateway.charge(a.id(), id, a.amount(), a.card());
      return ledger.settle(id, a.id(), result);
    } catch (StripeException e) {
      LoggerFactory.getLogger(TestPayments.class)
          .warn("Test payment {} returned HTTP {}", id, e.getStatusCode());
      throw new Problem(502, "Test provider unavailable. Retry to check the same payment.");
    }
  }

  @PostMapping("/stripe/webhook")
  Map<String, Boolean> stripeNotification(
      @RequestHeader("Stripe-Signature") String header, @RequestBody byte[] raw) {
    require(!secret.isBlank(), 404, "Stripe notifications disabled");
    String payload = new String(raw, StandardCharsets.UTF_8);
    JsonNode event;
    try {
      com.stripe.net.Webhook.constructEvent(payload, header, secret, 300);
      event = json.readTree(raw);
    } catch (com.stripe.exception.SignatureVerificationException e) {
      throw new Problem(401, "Invalid Stripe signature");
    } catch (Exception e) {
      throw new Problem(400, "Malformed Stripe notification");
    }
    require(
        event.path("livemode").isBoolean() && !event.path("livemode").asBoolean(),
        400,
        "Test events only");
    String kind = event.path("type").asText("");
    if (Set.of(
            "payment_intent.succeeded",
            "payment_intent.payment_failed",
            "refund.created",
            "refund.updated",
            "refund.failed")
        .contains(kind)) ledger.notify(event.path("id").asText(""), kind, event.at("/data/object"));
    return Map.of("received", true);
  }
}
