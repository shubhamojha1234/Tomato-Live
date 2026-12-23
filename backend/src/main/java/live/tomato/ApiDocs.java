package live.tomato;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;

@Configuration
class ApiDocs {
  record Failure(int code, String message) {}

  record ErrorEnvelope(Failure error) {}

  record Session(String id, String token, String role, String name) {}

  record Actor(String id, String token) {}

  record Courier(String id, String token, int capacity) {}

  record ActorSet(List<Courier> riders, List<Actor> restaurants, List<Actor> customers) {}

  record Offer(
      String offer_id,
      String order_id,
      Instant expires_at,
      double distance_m,
      boolean surge,
      String restaurant,
      String pickup_address,
      double pickup_lat,
      double pickup_lng,
      String address,
      double lat,
      double lng) {}

  record Inbox(List<Offer> offers) {}

  record Paid(String order_id, BigDecimal amount) {}

  record Callback(String id, String type, Paid data) {}

  record Receipt(String order_id, String payment_status, String id) {}

  record LineItem(String item_id, String name, BigDecimal price, int quantity) {}

  record Step(String status, Instant at) {}

  record Order(
      String id,
      String customer_id,
      String restaurant_id,
      String restaurant,
      String image,
      String status,
      String payment_status,
      BigDecimal total,
      BigDecimal subtotal,
      BigDecimal tax,
      BigDecimal delivery_fee,
      String address,
      double lat,
      double lng,
      String pickup_address,
      double pickup_lat,
      double pickup_lng,
      String rider_id,
      String rider_name,
      Instant assigned_at,
      Instant created_at,
      Instant updated_at,
      int prep_minutes,
      BigDecimal earnings,
      List<LineItem> items,
      List<Step> history,
      Boolean reviewed,
      Integer eta_minutes,
      Locations.Position rider_location) {}

  record Reply(
      String order_id,
      String answer,
      String status,
      String payment_status,
      String delay_reason,
      List<String> tools) {}

  record Dish(
      String id,
      String name,
      String description,
      String category_id,
      String category,
      String image,
      BigDecimal price,
      boolean available,
      boolean veg) {}

  record CartLine(
      String item_id,
      int quantity,
      String image,
      String name,
      String restaurant,
      String restaurant_id,
      BigDecimal price) {}

  record Feedback(String order_id, int rating, String comment, Instant created_at) {}

  record Place(
      String id,
      String name,
      String cuisine,
      String address,
      double lat,
      double lng,
      double rating,
      int prep_minutes,
      String image,
      boolean is_open,
      BigDecimal price,
      String dishes,
      List<Dish> menu,
      List<Feedback> reviews) {}

  record Person(
      String id,
      String name,
      String role,
      String email,
      String address,
      Double lat,
      Double lng,
      Integer capacity,
      Boolean online,
      Integer active,
      Integer reserved) {}

  record Report(
      int total_orders,
      int active_orders,
      int completed_orders,
      int cancelled_orders,
      int available_riders,
      int busy_riders,
      int online_riders,
      int pending_dispatches,
      int delayed_orders,
      Double average_delivery_minutes,
      List<Map<String, Object>> payments,
      List<Map<String, Object>> riders,
      List<Map<String, Object>> restaurants,
      List<Map<String, Object>> delays) {}

  record Performance(int completed, Integer orders, BigDecimal sales, BigDecimal earnings) {}

  record Favorite(String restaurant_id) {}

  record Technology(boolean demo) {}

  record Offline(boolean online) {}

  record Rejected(String order_id, String state) {}

  record Removed(String id) {}

  record LoggedOut(boolean logged_out) {}

  static Schema<?> ref(Class<?> t) {
    return new Schema<>().$ref("#/components/schemas/" + t.getSimpleName());
  }

  static Content content(String type, Schema<?> s) {
    return new Content().addMediaType(type, new MediaType().schema(s));
  }

  @Bean
  OpenApiCustomizer responses() {
    return api -> {
      api.setServers(List.of(new Server().url("/")));
      for (var c : ApiDocs.class.getDeclaredClasses())
        ModelConverters.getInstance().readAll(c).forEach(api.getComponents()::addSchemas);
      api.getPaths()
          .forEach(
              (path, p) ->
                  p.readOperations()
                      .forEach(
                          op -> {
                            String key = op.getOperationId();
                            Class<?> type =
                                switch (key) {
                                  case "login", "demo", "register" -> Session.class;
                                  case "actors" -> ActorSet.class;
                                  case "offers" -> Inbox.class;
                                  case "webhook", "pay" -> Receipt.class;
                                  case "ask" -> Reply.class;
                                  case "list", "list_1" ->
                                      path.equals("/api/orders") ? Order.class : Place.class;
                                  case "status", "get", "create", "track", "accept" -> Order.class;
                                  case "edit", "detail" -> Place.class;
                                  case "change", "add" -> Dish.class;
                                  case "cart", "editCart" -> CartLine.class;
                                  case "favorite", "favorites" -> Favorite.class;
                                  case "profile", "update" -> Person.class;
                                  case "dashboard" -> Report.class;
                                  case "review" -> Feedback.class;
                                  case "performance" -> Performance.class;
                                  case "ping" -> Locations.Position.class;
                                  case "offline" -> Offline.class;
                                  case "config" -> Technology.class;
                                  case "logout" -> LoggedOut.class;
                                  case "reject" -> Rejected.class;
                                  case "remove" -> Removed.class;
                                  default -> null;
                                };
                            if (type != null)
                              op.getResponses()
                                  .get("200")
                                  .setContent(
                                      content(
                                          key.equals("track")
                                              ? "text/event-stream"
                                              : "application/json",
                                          Set.of(
                                                      "list",
                                                      "list_1",
                                                      "cart",
                                                      "editCart",
                                                      "favorite",
                                                      "favorites")
                                                  .contains(key)
                                              ? new ArraySchema().items(ref(type))
                                              : ref(type)));
                            if (key.equals("webhook"))
                              op.getRequestBody()
                                  .setContent(content("application/json", ref(Callback.class)));
                            boolean guest =
                                path.startsWith("/api/restaurants")
                                    || Set.of(
                                            "login",
                                            "demo",
                                            "register",
                                            "webhook",
                                            "actors",
                                            "config")
                                        .contains(key);
                            if (guest) op.setSecurity(List.of());
                            String detail =
                                switch (key) {
                                  case "actors" ->
                                      "Evaluation only. Requires EVAL_ENABLED=true. Use individual"
                                          + " actor tokens as Bearer JWTs.";
                                  case "create" ->
                                      "Customer. Amounts in INR. Use menu item_id and quantity,"
                                          + " plus dropoff or delivery_address with lat, lng and"
                                          + " address. Evaluation restaurants include a default"
                                          + " meal. Identical repeats return the same order.";
                                  case "status" ->
                                      "Owner kitchen accepts a paid order and marks READY. Assigned"
                                          + " rider sets PICKED_UP then DELIVERED. Customer"
                                          + " cancellation only while PLACED. Kitchen and admin"
                                          + " cancellation before pickup.";
                                  case "track" ->
                                      "Owner customer or admin. Each tracking SSE event contains an"
                                          + " order snapshot with history, rider_location and"
                                          + " eta_minutes. Reconnect with a bearer token to receive"
                                          + " current state.";
                                  case "demo" ->
                                      "Mock role access requires DEMO_ENABLED=true. Private"
                                          + " demonstrations only.";
                                  case "offers", "ping", "offline", "reject", "accept" ->
                                      "Rider matching the path ID. Send lat and lng every five"
                                          + " seconds. Offer deadlines are 30 seconds measured by"
                                          + " the database.";
                                  case "ask",
                                      "review",
                                      "pay",
                                      "cart",
                                      "editCart",
                                      "favorite",
                                      "favorites" ->
                                      "Customer only. Order access is limited to your own orders.";
                                  case "add", "edit", "remove", "change" ->
                                      "Restaurant only. Only your own restaurant and dishes may be"
                                          + " modified.";
                                  case "dashboard" -> "Administrator only.";
                                  default ->
                                      guest
                                          ? "Public."
                                          : "JWT required. Data scoped to the authenticated"
                                                + " account.";
                                };
                            op.setDescription(
                                op.getDescription() == null ? detail : op.getDescription());
                            Map.of(
                                    "400",
                                    "Invalid input",
                                    "401",
                                    "Missing or invalid credentials",
                                    "403",
                                    "Role or ownership denied",
                                    "404",
                                    "Resource unavailable",
                                    "409",
                                    "Conflict, disallowed transition, expired offer or replay",
                                    "429",
                                    "Too many requests",
                                    "500",
                                    "Server error")
                                .forEach(
                                    (code, message) ->
                                        op.getResponses()
                                            .addApiResponse(
                                                code,
                                                new ApiResponse()
                                                    .description(message)
                                                    .content(
                                                        content(
                                                            "application/json",
                                                            ref(ErrorEnvelope.class)))));
                          }));
    };
  }
}
