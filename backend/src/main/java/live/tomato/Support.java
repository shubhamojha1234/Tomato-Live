package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

@Component
class Intent {
  @Value("${AI_API_KEY:}")
  String key;

  static final List<String> intents = List.of("payment", "delay", "location", "eta", "status");

  String classifyIntent(String question, List<String> allowed, String instruction) {
    if (!key.isBlank()) {
      try {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setReadTimeout(4000);
        factory.setConnectTimeout(2000);
        var function =
            Map.of(
                "name",
                "lookup",
                "description",
                instruction,
                "parameters",
                Map.of(
                    "type",
                    "object",
                    "properties",
                    Map.of("intent", Map.of("type", "string", "enum", allowed)),
                    "required",
                    List.of("intent")));
        var res =
            RestClient.builder()
                .requestFactory(factory)
                .build()
                .post()
                .uri("https://api.openai.com/v1/chat/completions")
                .headers(h -> h.setBearerAuth(key))
                .body(
                    Map.of(
                        "model",
                        "gpt-4o-mini",
                        "messages",
                        List.of(Map.of("role", "user", "content", question)),
                        "tools",
                        List.of(Map.of("type", "function", "function", function)),
                        "tool_choice",
                        "required"))
                .retrieve()
                .body(JsonNode.class);
        String output = res.at("/choices/0/message/tool_calls/0/function/arguments").asText();
        String intent =
            new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(output)
                .path("intent")
                .asText();
        if (allowed.contains(intent)) return intent;
      } catch (Exception e) {
        LoggerFactory.getLogger(Intent.class)
            .warn(
                "AI routing unavailable ({}). Using local routing.", e.getClass().getSimpleName());
      }
    }
    return null;
  }

  String route(String question) {
    String prediction =
        classifyIntent(
            question, intents, "Choose the order question type. Use delay for late orders.");
    if (prediction != null) return prediction;
    String q = question.toLowerCase(Locale.ROOT);
    if (q.matches(".*(late|delay|why|slow|taking).*")) return "delay";
    if (q.matches(".*(paid|pay|refund|charge).*")) return "payment";
    if (q.matches(".*(when|eta|arriv|how long|time).*")) return "eta";
    if (q.matches(".*(rider|where|locat|assign).*")) return "location";
    return "status";
  }
}

@Component
class Delays {
  final Db db;

  Delays(Db db) {
    this.db = db;
  }

  String classify(Map<String, Object> o) {
    String s = (String) o.get("status");
    long age = OrderTools.age(o);
    if (Set.of("CANCELLED", "DELIVERED").contains(s)) return "NONE";
    if ("FAILED".equals(o.get("payment_status"))) return "PAYMENT";
    if ("PENDING".equals(o.get("payment_status"))) return age >= 2 ? "PAYMENT" : "NONE";
    if (Boolean.TRUE.equals(o.get("dispatch_waiting"))) return "NONE";
    if (o.get("dispatch_at") instanceof java.sql.Timestamp release)
      age = Math.min(age, Duration.between(release.toInstant(), Instant.now()).toMinutes());
    if (o.get("pickup_time") instanceof java.sql.Timestamp pickup) {
      return !s.equals("READY") && pickup.toInstant().isBefore(Instant.now())
          ? "RESTAURANT_PREPARATION"
          : "NONE";
    }
    if (o.get("rider_id") != null && o.get("rider_location") == null) return "LOCATION_UPDATE";
    if ("READY".equals(s) && o.get("rider_id") == null && age >= 2) return "RIDER_AVAILABILITY";
    if (("ACCEPTED".equals(s) && age > (int) o.get("prep_minutes"))
        || ("PLACED".equals(s) && age > 5)) return "RESTAURANT_PREPARATION";
    if ("PICKED_UP".equals(s) && age >= 25) return "POSSIBLE_TRAFFIC";
    if (age > 45) return "UNKNOWN";
    return "NONE";
  }

  String record(Map<String, Object> o) {
    String reason = classify(o);
    if (!reason.equals("NONE"))
      db.run(
          "insert into delay_classifications(order_id,reason) values(?,?) on conflict(order_id) do"
              + " update set reason=excluded.reason,updated_at=now()",
          o.get("id"),
          reason);
    else db.run("delete from delay_classifications where order_id=?", o.get("id"));
    return reason;
  }
}

@RestController
class Support {
  final OrderTools tools;
  final OrderStore store;
  final Intent router;
  final Delays delays;
  final Db db;

  Support(OrderTools tools, OrderStore store, Intent router, Delays delays, Db db) {
    this.tools = tools;
    this.store = store;
    this.router = router;
    this.delays = delays;
    this.db = db;
  }

  record Ask(
      @NotBlank @JsonAlias("orderId") String order_id,
      @NotBlank @Size(max = 500) @JsonAlias("message") String question) {}

  @PostMapping("/api/support/ask")
  Map<String, Object> ask(@Valid @RequestBody Ask q) {
    allow("CUSTOMER");
    store.authorize(store.read(q.order_id));
    String intent = router.route(q.question);
    var o = tools.snapshot(q.order_id);
    String delay = delays.record(o);
    var calls =
        List.of(
            "getOrderDetails",
            "getPaymentStatus",
            "getOrderStatusHistory",
            "getRiderLocation",
            "getDeliveryETA");
    String status = (String) o.get("status"), payment = tools.getPaymentStatus(o);
    boolean pickup = o.get("pickup_slot_id") != null;
    String answer =
        switch (status) {
          case "PLACED" ->
              payment.equals("SUCCEEDED")
                  ? "Your payment succeeded. The restaurant hasn’t accepted your order yet."
                  : payment.equals("FAILED")
                      ? "Your test payment failed. Retry on this order."
                      : "Your order is placed and payment is pending.";
          case "ACCEPTED" -> o.get("restaurant") + " is preparing your food.";
          case "READY" ->
              o.get("delivery_slot_id") != null
                  ? "The kitchen has your order ready."
                  : "Your food is ready for pickup.";
          case "PICKED_UP" -> "Your rider has picked up your food and is on the way.";
          case "CANCELLED" -> "Your order was cancelled.";
          case "DELIVERED" ->
              pickup ? "Your order was collected." : "Your order has been delivered.";
          default -> "The order status is unavailable.";
        };
    if (intent.equals("payment"))
      answer += " Payment status is " + payment.toLowerCase(Locale.ROOT) + ".";
    if (!"NONE".equals(o.get("refund_status")))
      answer +=
          " Refund status is " + o.get("refund_status").toString().toLowerCase(Locale.ROOT) + ".";
    if (o.get("delivery_start") instanceof java.sql.Timestamp start
        && !Set.of("CANCELLED", "DELIVERED").contains(status)) {
      var fmt =
          java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)
              .withZone(ZoneId.of("Asia/Kolkata"));
      answer +=
          " Scheduled delivery from "
              + fmt.format(start.toInstant())
              + " to "
              + fmt.format(((java.sql.Timestamp) o.get("delivery_end")).toInstant())
              + " IST.";
    }
    if (Boolean.TRUE.equals(o.get("dispatch_waiting"))) {
      answer +=
          " Rider matching will wait until the scheduled dispatch time and kitchen confirmation.";
    } else if (pickup && !Set.of("CANCELLED", "DELIVERED").contains(status)) {
      var time =
          ((java.sql.Timestamp) o.get("pickup_time")).toInstant().atZone(ZoneId.of("Asia/Kolkata"));
      answer +=
          " Scheduled pickup at "
              + o.get("address")
              + " on "
              + time.format(
                  java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
              + " IST.";
      if (intent.equals("delay") && "RESTAURANT_PREPARATION".equals(delay))
        answer += " The kitchen is running late.";
    } else if (!Set.of("CANCELLED", "DELIVERED").contains(status)) {
      if (o.get("rider_id") == null) answer += " No rider has been assigned yet.";
      else {
        answer += " Your rider is " + o.get("rider_name") + ".";
        if (o.get("rider_location") instanceof Locations.Position p) {
          if (intent.equals("location"))
            answer += String.format(Locale.ROOT, " Last location (%.5f, %.5f).", p.lat(), p.lng());
        } else answer += " Live location is currently unavailable.";
      }
      answer +=
          o.get("eta_minutes") == null
              ? " The ETA is currently unavailable."
              : " Estimated arrival in " + o.get("eta_minutes") + " min.";
      if (intent.equals("delay"))
        answer +=
            " "
                + switch (delay) {
                  case "PAYMENT" -> "We’re still waiting for payment confirmation.";
                  case "RESTAURANT_PREPARATION" -> "The kitchen is taking longer than expected.";
                  case "RIDER_AVAILABILITY" ->
                      "Finding an available rider is taking longer than usual.";
                  case "LOCATION_UPDATE" -> "Your rider’s location updates have stopped.";
                  case "POSSIBLE_TRAFFIC" ->
                      "The trip is taking longer than expected. Traffic conditions are"
                          + " unconfirmed.";
                  default -> "I can’t confirm a reason for a delay from the available data.";
                };
    }
    db.run(
        "insert into support_conversations(order_id,question,answer,tools) values(?,?,?,?)",
        q.order_id,
        q.question,
        answer,
        String.join(",", calls));
    return Map.of(
        "order_id",
        q.order_id,
        "answer",
        answer,
        "suggested_issue",
        intent.equals("payment") ? "PAYMENT_ISSUE" : "LATE_ORDER",
        "status",
        status,
        "payment_status",
        payment,
        "delay_reason",
        delay,
        "tools",
        calls);
  }

  @Scheduled(fixedDelay = 30000, initialDelay = 15000)
  public void classify() {
    for (var r :
        db.rows(
            "select id from orders where status not in ('CANCELLED','DELIVERED') and"
                + " updated_at<now()-interval '1 minute'"))
      delays.record(tools.snapshot((String) r.get("id")));
  }
}
