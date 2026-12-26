package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import com.fasterxml.jackson.databind.*;
import io.swagger.v3.oas.annotations.Operation;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import javax.crypto.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
class SignedProvider {
  final byte[] key;

  SignedProvider(@Value("${WEBHOOK_SECRET}") String secret) {
    require(!secret.isBlank(), 500, "Missing webhook secret");
    key = secret.getBytes(StandardCharsets.UTF_8);
  }

  byte[] sign(String t, byte[] raw) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
      return mac.doFinal(raw);
    } catch (java.security.GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  void verify(String header, byte[] raw) {
    var m = Pattern.compile("t=([0-9]{1,12}),\\s*v1=([a-fA-F0-9]{64})").matcher(header);
    require(
        m.matches()
            && Math.abs(Instant.now().getEpochSecond() - Long.parseLong(m.group(1))) <= 300
            && MessageDigest.isEqual(sign(m.group(1), raw), HexFormat.of().parseHex(m.group(2))),
        401,
        "Invalid or stale webhook signature");
  }
}

@Service
class Webhook {
  @org.springframework.beans.factory.annotation.Value("${STRIPE_TEST_SECRET_KEY:}")
  String stripeKey;

  final OrderStore orders;
  final Db db;
  final ObjectMapper json;
  final SignedProvider provider;

  Webhook(OrderStore orders, Db db, ObjectMapper json, SignedProvider provider) {
    this.orders = orders;
    this.db = db;
    this.json = json;
    this.provider = provider;
  }

  @Transactional
  Map<String, Object> receive(String header, byte[] raw) {
    require(stripeKey.isBlank(), 404, "Legacy checkout disabled in Stripe test mode");
    provider.verify(header, raw);
    JsonNode event;
    try {
      event =
          json.reader()
              .with(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
              .readTree(raw);
    } catch (java.io.IOException e) {
      throw new Problem(400, "Invalid payment JSON");
    }
    require(event != null, 400, "Missing payment event");
    var data = event.path("data");
    String id = data.path("order_id").asText("");
    String eid = event.path("id").asText("");
    require(
        !id.isBlank()
            && event.path("id").isTextual()
            && !eid.isBlank()
            && eid.length() <= 200
            && "payment.succeeded".equals(event.path("type").asText())
            && data.path("amount").isNumber(),
        400,
        "Invalid payment event");
    var o = orders.lock(id);
    require(
        ((BigDecimal) o.get("total")).compareTo(data.get("amount").decimalValue()) == 0,
        400,
        "Incorrect amount");
    require(
        "PLACED".equals(o.get("status")) && "PENDING".equals(o.get("payment_status")),
        409,
        "Order already paid or closed");
    require(
        db.run(
                "insert into webhook_events(id,order_id) values(?,?) on conflict do nothing",
                eid,
                id)
            == 1,
        409,
        "Replayed payment event");
    db.run(
        "insert into payments(order_id,amount,status) values(?,?,'SUCCEEDED')", id, o.get("total"));
    return Map.of("order_id", id, "payment_status", "SUCCEEDED", "id", eid);
  }
}

@RestController
@RequestMapping("/api/payments")
class Payments {
  final Webhook hook;
  final OrderStore orders;
  final ObjectMapper json;
  final SignedProvider provider;

  Payments(Webhook hook, OrderStore orders, ObjectMapper json, SignedProvider provider) {
    this.hook = hook;
    this.orders = orders;
    this.json = json;
    this.provider = provider;
  }

  @Operation(
      description =
          "Sign the exact raw JSON bytes. Body {id,type:payment.succeeded,data:{order_id,amount}}."
              + " X-Signature: t=unix_seconds,v1=hex(HMAC-SHA256(secret,t + '.' + raw_body)).")
  @PostMapping("/webhook")
  Map<String, Object> webhook(@RequestHeader("X-Signature") String h, @RequestBody byte[] raw) {
    return hook.receive(h, raw);
  }

  @PostMapping("/mock/{id}")
  Map<String, Object> pay(@PathVariable String id, jakarta.servlet.http.HttpServletRequest request)
      throws Exception {
    allow("CUSTOMER");
    var order = orders.details(id);
    byte[] raw =
        json.writeValueAsBytes(
            Map.of(
                "id",
                UUID.randomUUID().toString(),
                "type",
                "payment.succeeded",
                "data",
                Map.of("order_id", id, "amount", order.get("total"))));
    String t = "" + Instant.now().getEpochSecond();
    return org.springframework.web.client.RestClient.create()
        .post()
        .uri("http://127.0.0.1:" + request.getLocalPort() + "/api/payments/webhook")
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .header("X-Signature", "t=" + t + ",v1=" + HexFormat.of().formatHex(provider.sign(t, raw)))
        .body(raw)
        .retrieve()
        .onStatus(
            status -> status.isError(),
            (req, res) -> {
              throw new Problem(
                  res.getStatusCode().value(), "Payment declined or already processed");
            })
        .body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {});
  }
}
