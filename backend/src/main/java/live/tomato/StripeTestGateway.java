package live.tomato;

import static live.tomato.Problem.require;

import com.stripe.StripeClient;
import com.stripe.exception.*;
import com.stripe.model.*;
import com.stripe.net.*;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.RefundCreateParams;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class StripeTestGateway {
  private final StripeClient client;
  private final String key;
  private final boolean simulated;

  StripeTestGateway(@Value("${STRIPE_TEST_SECRET_KEY:}") String secret) {
    simulated = secret.isBlank();
    if (!simulated && !secret.matches("sk_test_[a-zA-Z0-9]+"))
      throw new IllegalArgumentException("Only Stripe test secret keys are supported");
    // Supply a random, non-credential value for the SDK's in-memory transport.
    key = simulated ? UUID.randomUUID().toString() : secret;
    client =
        simulated
            ? new StripeClient(new LiveStripeResponseGetter(new LocalStripeTransport()))
            : StripeClient.builder()
                .setApiKey(key)
                .setConnectTimeout(2500)
                .setReadTimeout(6000)
                .setMaxNetworkRetries(0)
                .build();
  }

  String mode() {
    return simulated ? "LOCAL_TEST" : "STRIPE_TEST";
  }

  private RequestOptions options(String idempotency) {
    return RequestOptions.builder().setApiKey(key).setIdempotencyKey(idempotency).build();
  }

  record Result(String id, String state) {}

  static long minor(Object amount) {
    return ((BigDecimal) amount).movePointRight(2).longValueExact();
  }

  Result charge(String attempt, String order, long amount, String card) throws StripeException {
    var params =
        PaymentIntentCreateParams.builder()
            .setAmount(amount)
            .setCurrency("inr")
            .addPaymentMethodType("card")
            .setPaymentMethod(card.equals("DECLINE") ? "pm_card_chargeDeclined" : "pm_card_visa")
            .setConfirm(true)
            .putMetadata("order_id", order)
            .putMetadata("attempt_id", attempt)
            .build();
    PaymentIntent p;
    try {
      p = client.v1().paymentIntents().create(params, options("tomato-charge-" + attempt));
    } catch (CardException e) {
      p = e.getStripeError() == null ? null : e.getStripeError().getPaymentIntent();
      if (p == null) throw e;
    }
    require(
        Boolean.FALSE.equals(p.getLivemode())
            && Objects.equals(p.getAmount(), amount)
            && "inr".equals(p.getCurrency())
            && p.getId() != null,
        502,
        "Invalid test payment response");
    String status =
        switch (p.getStatus()) {
          case "succeeded" -> "SUCCEEDED";
          case "requires_payment_method", "canceled" -> "FAILED";
          default -> "PROCESSING";
        };
    return new Result(p.getId(), status);
  }

  Result refund(String order, String intent, long amount, String refundId) throws StripeException {
    var params =
        RefundCreateParams.builder()
            .setPaymentIntent(intent)
            .setAmount(amount)
            .putMetadata("order_id", order)
            .build();
    var refund =
        refundId != null
            ? client.v1().refunds().retrieve(refundId, options("tomato-check-" + order))
            : client.v1().refunds().create(params, options("tomato-refund-" + order));
    require(
        Objects.equals(refund.getAmount(), amount)
            && "inr".equals(refund.getCurrency())
            && intent.equals(refund.getPaymentIntent())
            && refund.getId() != null,
        502,
        "Invalid refund response");
    return new Result(refund.getId(), refundState(refund.getStatus()));
  }

  static String refundState(String status) {
    return switch (status) {
      case "succeeded" -> "SUCCEEDED";
      case "failed", "canceled" -> "FAILED";
      default -> "PENDING";
    };
  }
}

// Credential-free demo: the actual SDK serializes requests and decodes these local fixtures.
// There is no HTTP socket or customer-provided URL, key, amount or card number.
final class LocalStripeTransport extends HttpClient {
  @Override
  public StripeResponse request(StripeRequest req) {
    Map<String, Object> params = req.params();
    var response = new com.google.gson.JsonObject();
    String id =
        UUID.nameUUIDFromBytes(
                req.options().getIdempotencyKey().getBytes(java.nio.charset.StandardCharsets.UTF_8))
            .toString();
    response.addProperty("currency", "inr");
    response.addProperty("amount", ((Number) params.get("amount")).longValue());
    response.addProperty("livemode", false);
    response.addProperty("status", "succeeded");
    int code = 200;
    switch (req.url().getPath()) {
      case "/v1/payment_intents" -> {
        response.addProperty("object", "payment_intent");
        response.addProperty("id", "pi_local_" + id);
        if ("pm_card_chargeDeclined".equals(params.get("payment_method"))) {
          response.addProperty("status", "requires_payment_method");
          var error = new com.google.gson.JsonObject();
          error.addProperty("type", "card_error");
          error.addProperty("code", "card_declined");
          error.addProperty("message", "Test card declined");
          error.add("payment_intent", response);
          response = new com.google.gson.JsonObject();
          response.add("error", error);
          code = 402;
        }
      }
      case "/v1/refunds" -> {
        response.addProperty("object", "refund");
        response.addProperty("id", "re_local_" + id);
        response.addProperty("payment_intent", params.get("payment_intent").toString());
      }
      default -> throw new IllegalStateException("Unknown simulator request");
    }
    return new StripeResponse(code, HttpHeaders.of(Map.of()), response.toString());
  }
}
