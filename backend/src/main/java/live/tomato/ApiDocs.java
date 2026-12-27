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

  record OfferSummary(String offer_id, String order_id) {}

  record SummaryInbox(List<OfferSummary> offers) {}

  record Offer(
      String offer_id,
      String order_id,
      Instant expires_at,
      Instant delivery_start,
      Instant delivery_end,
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
      String batch_id,
      String promo_id,
      String pass_id,
      String credit_id,
      BigDecimal discount,
      String gift_recipient,
      String gift_note,
      String fulfillment,
      String pickup_slot_id,
      Instant pickup_time,
      String delivery_slot_id,
      Instant delivery_start,
      Instant delivery_end,
      Instant dispatch_at,
      boolean dispatch_waiting,
      String status,
      String payment_status,
      String payment_provider,
      String refund_status,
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

  record Ticket(
      String id,
      String order_id,
      String category,
      String description,
      String status,
      Instant created_at,
      String resolution,
      Instant resolved_at,
      String resolved_by,
      String agent_id,
      boolean escalated,
      String restaurant,
      String order_status,
      String payment_status,
      String refund_status,
      BigDecimal total) {}

  record PickupTime(
      String id, String restaurant_id, Instant starts_at, int capacity, int remaining) {}

  record DeliveryWindow(
      String id,
      String restaurant_id,
      Instant starts_at,
      Instant ends_at,
      int capacity,
      int remaining) {}

  record Acknowledgement(boolean received) {}

  record Reply(
      String order_id,
      String answer,
      String status,
      String payment_status,
      String delay_reason,
      String suggested_issue,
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
      boolean veg,
      String parent_item,
      String stock_id,
      String size_label,
      String addon,
      BigDecimal addon_price,
      Integer calories,
      BigDecimal protein_g,
      String packaging,
      Integer remaining) {}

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
      String contact,
      String photo_url,
      String address,
      double lat,
      double lng,
      double rating,
      int prep_minutes,
      String image,
      boolean is_open,
      BigDecimal price,
      String dishes,
      String dish_categories,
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

  record Technology(boolean demo, String payment_mode) {}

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
      // Immediate orders include both delivery window fields with null values.
      var schemas = api.getComponents().getSchemas();
      for (String field : List.of("delivery_start", "delivery_end")) {
        Schema<?> time = (Schema<?>) schemas.get("Offer").getProperties().get(field);
        time.setTypes(new LinkedHashSet<>(List.of("string", "null")));
      }
      for (String name : List.of("OfferSummary", "Offer", "SummaryInbox", "Inbox")) {
        Schema<?> shape = schemas.get(name);
        shape.setRequired(new ArrayList<>(shape.getProperties().keySet()));
      }
      schemas.get("OfferSummary").setAdditionalProperties(false);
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
                                  case "report", "resolve", "tickets", "inbox" -> Ticket.class;
                                  case "addSlot", "adjustSlot", "slots" -> PickupTime.class;
                                  case "addWindow", "resizeWindow", "deliveryWindows" ->
                                      DeliveryWindow.class;
                                  case "stripeNotification" -> Acknowledgement.class;
                                  case "list", "list_1" ->
                                      path.equals("/api/orders") ? Order.class : Place.class;
                                  case "status", "get", "create", "track", "testCharge", "accept" ->
                                      Order.class;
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
                            if ("offers".equals(key))
                              op.getResponses()
                                  .get("200")
                                  .setContent(
                                      content(
                                          "application/json",
                                          new ComposedSchema()
                                              .anyOf(
                                                  List.of(
                                                      ref(SummaryInbox.class),
                                                      ref(Inbox.class)))));
                            else if (type != null)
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
                                                      "slots",
                                                      "deliveryWindows",
                                                      "inbox",
                                                      "tickets",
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
                                path.equals("/api/discover")
                                    || path.equals("/api/collections")
                                    || (path.startsWith("/api/restaurants")
                                        && !path.endsWith("/pickup-slots")
                                        && !path.endsWith("/delivery-slots"))
                                    || Set.of(
                                            "login",
                                            "demo",
                                            "register",
                                            "webhook",
                                            "stripeNotification",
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
                                          + " meal. For pickup, supply pickup_slot_id instead of a"
                                          + " destination. For scheduled delivery add"
                                          + " delivery_slot_id to a delivery order. Identical"
                                          + " repeats return the same order.";
                                  case "status" ->
                                      "Owner kitchen accepts a paid order and marks READY. Assigned"
                                          + " rider sets PICKED_UP then DELIVERED. Customer"
                                          + " cancellation while PLACED or waiting for scheduled"
                                          + " dispatch. Kitchen and admin cancellation before"
                                          + " pickup. For scheduled pickup, the restaurant marks"
                                          + " READY then DELIVERED at collection.";
                                  case "track" ->
                                      "Owner customer or admin. Each tracking SSE event contains an"
                                          + " order snapshot with history, rider_location and"
                                          + " eta_minutes. Reconnect with a bearer token to receive"
                                          + " current state.";
                                  case "demo" ->
                                      "Mock role access requires DEMO_ENABLED=true. Private"
                                          + " demonstrations only.";
                                  case "offers" ->
                                      "Rider matching the path ID. By default (details=false),"
                                          + " returns only offer_id and order_id for each open,"
                                          + " unexpired offer. Pass details=true for full"
                                          + " restaurant, location, distance, surge and expiry"
                                          + " fields. Offer deadlines are 30 seconds measured by"
                                          + " the database.";
                                  case "ping", "offline", "reject", "accept" ->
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
                                  case "dashboard", "inbox", "resolve" -> "Administrator only.";
                                  case "collections" ->
                                      "Open restaurants and current available dishes. Lunch prices"
                                          + " are below INR 150 before fees. Pickup uses available"
                                          + " slots within the next 30 minutes and 3 km of Acharya"
                                          + " Institute of Technology. Set veg=true for vegetarian"
                                          + " dishes.";
                                  case "previewCart" ->
                                      "Owner customer. Compare a completed order against the"
                                          + " current menu without modifying the cart.";
                                  case "rebuildCart" ->
                                      "Owner customer. Confirm the reviewed revision and set"
                                          + " replace=true for a nonempty cart. Returns 409 if the"
                                          + " menu or cart changed. This only updates the cart.";
                                  case "tickets", "report" ->
                                      "Customer only. One open ticket per issue type and order.";
                                  case "testCharge" ->
                                      "Customer only. SUCCESS or DECLINE uses a test payment"
                                          + " method. No real cards accepted.";
                                  case "stripeNotification" ->
                                      "Signed Stripe test events only. Supply Stripe-Signature over"
                                          + " the unmodified request body.";
                                  case "deliveryWindows" ->
                                      "Customer or owning restaurant. Lists future delivery windows"
                                          + " including full ones.";
                                  case "addWindow" ->
                                      "Restaurant only. Set a future non-overlapping arrival window"
                                          + " with 1 to 500 orders.";
                                  case "resizeWindow" ->
                                      "Restaurant only. Edit capacity without displacing existing"
                                          + " orders.";
                                  case "slots" ->
                                      "Customer or owning restaurant. Lists future pickup times"
                                          + " with remaining capacity.";
                                  case "adjustSlot", "addSlot" ->
                                      "Restaurant only. Cannot reduce capacity below existing"
                                          + " bookings.";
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
