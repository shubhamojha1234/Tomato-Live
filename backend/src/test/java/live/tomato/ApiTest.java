package live.tomato;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.*;
import org.testcontainers.containers.*;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "EVAL_ENABLED=true",
      "DEMO_ENABLED=false",
      "AI_API_KEY=",
      "STRIPE_TEST_SECRET_KEY=",
      "dispatch.queue=tests.ready",
      "TRAVEL_KMH=22",
      "server.shutdown=immediate"
    })
class ApiTest {
  @DynamicPropertySource
  static void services(DynamicPropertyRegistry r) {
    String signing = UUID.randomUUID().toString(), jwt = UUID.randomUUID().toString();
    r.add("WEBHOOK_SECRET", () -> signing);
    r.add("STRIPE_TEST_WEBHOOK_SECRET", () -> signing);
    r.add("JWT_SECRET", () -> jwt);
    if ("true".equals(System.getenv("TEST_LOCAL"))) {
      r.add("spring.datasource.url", () -> "jdbc:postgresql://localhost:5432/tomato_test");
      r.add("spring.data.redis.database", () -> 14);
      return;
    }
    var pg =
        new PostgreSQLContainer<>(
            DockerImageName.parse(
                    System.getenv()
                        .getOrDefault("TEST_POSTGIS_IMAGE", "postgis/postgis:16-3.5-alpine"))
                .asCompatibleSubstituteFor("postgres"));
    var redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    var mq = new RabbitMQContainer("rabbitmq:4-alpine");
    pg.start();
    redis.start();
    mq.start();
    r.add("spring.datasource.url", pg::getJdbcUrl);
    r.add("spring.datasource.username", pg::getUsername);
    r.add("spring.datasource.password", pg::getPassword);
    r.add("spring.data.redis.host", redis::getHost);
    r.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    r.add("spring.rabbitmq.host", mq::getHost);
    r.add("spring.rabbitmq.port", mq::getAmqpPort);
    r.add("spring.rabbitmq.username", mq::getAdminUsername);
    r.add("spring.rabbitmq.password", mq::getAdminPassword);
  }

  @Autowired Db db;
  @Autowired ObjectMapper json;
  @LocalServerPort int port;
  static final HttpClient client = HttpClient.newHttpClient();

  String url(String path) {
    return "http://localhost:" + port + "/api/" + path;
  }

  JsonNode api(int status, String path, String token, Object body, String... headers) {
    try {
      var b =
          HttpRequest.newBuilder(URI.create(url(path)))
              .timeout(Duration.ofSeconds(10))
              .header("Content-Type", "application/json");
      if (token != null) b.header("Authorization", "Bearer " + token);
      if (headers.length > 0) b.headers(headers);
      if (body != null)
        b.POST(
            HttpRequest.BodyPublishers.ofString(
                body instanceof String s ? s : json.writeValueAsString(body)));
      var res = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
      if (status != 0) assertEquals(status, res.statusCode(), path + " " + res.body());
      return json.readTree(res.body());
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void auth() {
    String email = UUID.randomUUID() + "@example.com";
    var input = Map.of("name", "Asha", "email", email, "password", "test-password");
    api(200, "auth/register", null, input);
    api(409, "auth/register", null, input);
    api(401, "auth/login", null, Map.of("email", email, "password", "wrong"));
    String t = api(200, "auth/login", null, input).get("token").asText();
    api(401, "me", null, null);
    assertEquals("CUSTOMER", api(200, "me", t, null).get("role").asText());
    api(200, "auth/logout", t, Map.of());
    api(401, "me", t, null);
    api(
        400,
        "auth/register",
        null,
        Map.of("name", "Bad", "email", email, "password", "test-password", "role", "ADMIN"));
  }

  JsonNode actors(int n, int cap, double lat) {
    return api(
        200,
        "eval/actors",
        null,
        Map.of(
            "riders",
            n,
            "restaurants",
            1,
            "customers",
            2,
            "near",
            Map.of("lat", lat, "lng", 77.59),
            "rider_capacity",
            cap));
  }

  @Test
  void prototypesDisabledOutsideDemo() {
    var accounts = actors(0, 1, 39);
    String customer = accounts.at("/customers/0/token").asText();
    var flags = api(200, "prototypes/flags", customer, null);
    assertEquals(3, flags.size());
    flags.forEach(value -> assertFalse(value.asBoolean()));
    for (String endpoint : List.of("train", "rescue", "expenses"))
      api(404, "prototypes/" + endpoint, customer, null);
    api(
        404,
        "orders",
        customer,
        Map.of(
            "restaurant_id",
            accounts.at("/restaurants/0/id").asText(),
            "items",
            List.of(Map.of("item_id", "missing", "quantity", 1))),
        "Idempotency-Key",
        "missing-dish");
  }

  @Test
  void evaluation() {
    var a = actors(2, 2, 12.97);
    assertEquals(2, a.get("riders").size());
    assertEquals(2, a.at("/riders/0/capacity").asInt());
    api(200, "me", a.at("/customers/0/token").asText(), null);
  }

  record Case(JsonNode a, String customer, String shop, String id, JsonNode order) {}

  Case place(JsonNode a) {
    String c = a.at("/customers/0/token").asText(), s = a.at("/restaurants/0/token").asText();
    var o =
        api(
            200,
            "orders",
            c,
            Map.of("restaurant_id", a.at("/restaurants/0/id").asText()),
            "Idempotency-Key",
            UUID.randomUUID().toString());
    return new Case(a, c, s, o.get("id").asText(), o);
  }

  void transition(Case x, int status, String token, String state) {
    api(status, "orders/" + x.id + "/status", token, Map.of("status", state));
  }

  void ready(Case x) {
    api(200, "payments/mock/" + x.id, x.customer, Map.of());
    transition(x, 200, x.shop, "ACCEPTED");
    transition(x, 200, x.shop, "READY");
  }

  @Test
  void idempotent() throws Exception {
    var a = actors(0, 1, 10);
    var c = a.at("/customers/0/token").asText();
    var input = Map.of("restaurant_id", a.at("/restaurants/0/id").asText());
    api(400, "orders", c, input);
    api(403, "orders", a.at("/restaurants/0/token").asText(), input, "Idempotency-Key", "x");
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var results = new ArrayList<Future<String>>();
      for (int i = 0; i < 12; i++)
        results.add(
            pool.submit(
                () -> api(200, "orders", c, input, "Idempotency-Key", "x").get("id").asText()));
      var ids = new HashSet<String>();
      for (var result : results) ids.add(result.get());
      assertEquals(1, ids.size());
    }
    api(409, "orders", c, Map.of("restaurant_id", "other"), "Idempotency-Key", "x");
  }

  @Test
  void lifecycle() {
    var x = place(actors(0, 1, 11));
    transition(x, 409, x.shop, "ACCEPTED");
    transition(x, 403, x.customer, "READY");
    api(403, "orders/" + x.id, x.a.at("/customers/1/token").asText(), null);
    ready(x);
    transition(x, 409, x.shop, "READY");
    transition(x, 409, x.customer, "CANCELLED");
    transition(x, 200, x.shop, "CANCELLED");
    assertEquals(
        "REFUNDED", api(200, "orders/" + x.id, x.customer, null).get("payment_status").asText());
    var y = place(x.a);
    transition(y, 200, y.customer, "CANCELLED");
    transition(y, 409, y.customer, "CANCELLED");
  }

  @Autowired SignedProvider signer;

  String sign(String body, long offset) {
    String t = "" + (Instant.now().getEpochSecond() + offset);
    return "t=" + t + ",v1=" + HexFormat.of().formatHex(signer.sign(t, body.getBytes()));
  }

  @Test
  void payments() throws Exception {
    var x = place(actors(0, 1, 11));
    String event =
        json.writeValueAsString(
            Map.of(
                "id",
                UUID.randomUUID(),
                "type",
                "payment.succeeded",
                "data",
                Map.of("order_id", x.id, "amount", x.order.get("total"))));
    String path = "payments/webhook", h = "X-Signature", bad = event.replace("140.0", "180.0");
    api(401, path, null, event + " ", h, sign(event, 0));
    api(401, path, null, event, h, sign(event, -301));
    api(400, path, null, bad, h, sign(bad, 0));
    api(200, path, null, event, h, sign(event, 0));
    api(409, path, null, event, h, sign(event, 0));
    var fresh = event.replace(x.id, "absent");
    api(404, path, null, fresh, h, sign(fresh, 0));
    assertEquals(
        1, db.count("select count(*) from payments where order_id=? and status='SUCCEEDED'", x.id));
  }

  String riderPath(JsonNode a, int i) {
    return "riders/" + a.at("/riders/" + i + "/id").asText();
  }

  String rt(JsonNode a, int i) {
    return a.at("/riders/" + i + "/token").asText();
  }

  void ping(JsonNode a, int i, double lat) {
    api(200, riderPath(a, i) + "/location", rt(a, i), Map.of("lat", lat, "lng", 77.59));
  }

  JsonNode inbox(JsonNode a, int i) {
    return api(200, riderPath(a, i) + "/offers", rt(a, i), null).get("offers");
  }

  JsonNode awaitOffer(JsonNode a, int i) throws Exception {
    for (int n = 0; n < 80; n++) {
      var offers = inbox(a, i);
      if (!offers.isEmpty()) return offers.get(0);
      Thread.sleep(100);
    }
    fail("No offer for rider " + i);
    return null;
  }

  String decide(JsonNode a, int i, JsonNode offer, String action) {
    return riderPath(a, i) + "/offers/" + offer.get("offer_id").asText() + "/" + action;
  }

  JsonNode offerDetails(JsonNode a, int i, String offerId) {
    var offers =
        api(200, riderPath(a, i) + "/offers?details=true", rt(a, i), null).get("offers");
    for (var f : offers) if (offerId.equals(f.get("offer_id").asText())) return f;
    fail("No detailed offer " + offerId + " for rider " + i);
    return null;
  }

  @Autowired Dispatch dispatch;
  @Autowired Locations gps;

  @Test
  void assignmentRace() throws Exception {
    var a = actors(2, 1, 18);
    ping(a, 0, 18.001);
    ping(a, 1, 18.005);
    var x = place(a);
    ready(x);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<?>> tasks = new ArrayList<>();
      for (int n = 0; n < 10; n++) tasks.add(pool.submit(() -> dispatch.match(x.id)));
      for (var task : tasks) task.get();
      var offer = awaitOffer(a, 0);
      var fields = new HashSet<String>();
      offer.fieldNames().forEachRemaining(fields::add);
      assertEquals(Set.of("offer_id", "order_id"), fields);
      var detailed =
          api(200, riderPath(a, 0) + "/offers?details=true", rt(a, 0), null).get("offers").get(0);
      assertTrue(detailed.has("expires_at"));
      assertTrue(detailed.has("distance_m"));
      assertTrue(detailed.has("surge"));
      assertTrue(detailed.has("restaurant"));
      assertTrue(detailed.has("pickup_address"));
      assertTrue(detailed.has("pickup_lat"));
      assertTrue(detailed.has("pickup_lng"));
      assertTrue(detailed.has("address"));
      assertTrue(detailed.has("lat"));
      assertTrue(detailed.has("lng"));
      assertTrue(detailed.has("delivery_start"));
      assertTrue(detailed.has("delivery_end"));
      api(403, riderPath(a, 0) + "/offers", rt(a, 1), null);
      assertTrue(inbox(a, 1).isEmpty());
      var path = decide(a, 0, offer, "accept");
      api(403, path, rt(a, 1), Map.of());
      List<Future<JsonNode>> claims = new ArrayList<>();
      for (int n = 0; n < 12; n++) claims.add(pool.submit(() -> api(0, path, rt(a, 0), Map.of())));
      int successes = 0;
      for (var claim : claims) {
        var res = claim.get();
        if (res.has("rider_id")) successes++;
        else assertEquals(409, res.at("/error/code").asInt());
      }
      assertEquals(1, successes);
      assertEquals(1, db.count("select count(*) from deliveries where order_id=?", x.id));
      transition(x, 200, rt(a, 0), "PICKED_UP");
      transition(x, 200, rt(a, 0), "DELIVERED");
      assertEquals(
          0, db.count("select active from riders where id=?", a.at("/riders/0/id").asText()));
    }
  }

  @Test
  void expirationAndRotation() throws Exception {
    var a = actors(3, 1, 21);
    for (int i = 0; i < 3; i++) ping(a, i, 21 + i * 0.002);
    var x = place(a);
    ready(x);
    api(200, decide(a, 0, awaitOffer(a, 0), "reject"), rt(a, 0), Map.of());
    var late = awaitOffer(a, 1);
    db.run(
        "update rider_offers set expires_at=clock_timestamp()-interval '1 second' where id=?",
        late.get("offer_id").asText());
    assertTrue(inbox(a, 1).isEmpty());
    assertTrue(
        api(200, riderPath(a, 1) + "/offers?details=true", rt(a, 1), null).get("offers").isEmpty());
    api(409, decide(a, 1, late, "accept"), rt(a, 1), Map.of());
    dispatch.match(x.id);
    awaitOffer(a, 2);
    transition(x, 200, x.shop, "CANCELLED");
  }

  @Test
  void staleAndCapacity() throws Exception {
    var a = actors(2, 1, 24);
    api(
        400,
        riderPath(a, 0) + "/location",
        rt(a, 0),
        Map.of("lat", 24, "lng", 77.59, "timestamp", Instant.now().minusSeconds(61).toString()));
    api(403, riderPath(a, 0) + "/location", rt(a, 1), Map.of("lat", 24, "lng", 77.59));
    api(
        200,
        riderPath(a, 0) + "/location",
        rt(a, 0),
        Map.of("lat", 24, "lng", 77.59, "timestamp", Instant.now().minusMillis(59000).toString()));
    Thread.sleep(1200);
    gps.sweep();
    assertNull(gps.current(a.at("/riders/0/id").asText()));
    ping(a, 1, 24.001);
    var x = place(a);
    var y = place(a);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var first = pool.submit(() -> ready(x));
      var second = pool.submit(() -> ready(y));
      first.get();
      second.get();
    }
    var f = awaitOffer(a, 1);
    api(200, decide(a, 1, f, "accept"), rt(a, 1), Map.of());
    dispatch.match(x.id);
    dispatch.match(y.id);
    assertTrue(inbox(a, 1).isEmpty());
    assertEquals(
        1,
        db.count("select active+reserved from riders where id=?", a.at("/riders/1/id").asText()));
    transition(x, 200, x.shop, "CANCELLED");
    transition(y, 200, y.shop, "CANCELLED");
  }

  @Test
  void support() {
    var x = place(actors(0, 1, 15));
    var q = Map.of("order_id", x.id, "question", "Why is my order late?");
    api(403, "support/ask", x.a.at("/customers/1/token").asText(), q);
    api(403, "admin/stats", x.customer, null);
    db.run("update orders set updated_at=now()-interval '5 minutes' where id=?", x.id);
    var reply = api(200, "support/ask", x.customer, q);
    assertEquals("PAYMENT", reply.get("delay_reason").asText());
    assertTrue(reply.get("answer").asText().contains("unavailable"));
    assertEquals("PENDING", reply.get("payment_status").asText());
    ready(x);
    assertEquals("READY", api(200, "support/ask", x.customer, q).get("status").asText());
    transition(x, 200, x.shop, "CANCELLED");
  }

  JsonNode event(java.util.Iterator<String> lines) throws Exception {
    while (lines.hasNext()) {
      String line = lines.next();
      if (line.startsWith("data:")) return json.readTree(line.substring(5));
    }
    fail("Stream closed");
    return null;
  }

  @Test
  @Timeout(25)
  void tracking() throws Exception {
    var a = actors(1, 1, 28);
    var x = place(a);
    String path = "orders/" + x.id + "/track";
    api(403, path, a.at("/customers/1/token").asText(), null);
    ping(a, 0, 28.02);
    ready(x);
    api(200, decide(a, 0, awaitOffer(a, 0), "accept"), rt(a, 0), Map.of());
    var req =
        HttpRequest.newBuilder(URI.create(url(path)))
            .header("Authorization", "Bearer " + x.customer)
            .header("Accept", "text/event-stream")
            .build();
    try (var stream = client.send(req, HttpResponse.BodyHandlers.ofLines()).body()) {
      var lines = stream.iterator();
      var first = event(lines);
      assertEquals("READY", first.get("status").asText());
      ping(a, 0, 28.001);
      var moved = event(lines);
      assertEquals(28.001, moved.at("/rider_location/lat").asDouble());
      assertTrue(moved.get("eta_minutes").asInt() < first.get("eta_minutes").asInt());
      transition(x, 200, rt(a, 0), "PICKED_UP");
      assertEquals("PICKED_UP", event(lines).get("status").asText());
      transition(x, 200, rt(a, 0), "DELIVERED");
      assertEquals(0, event(lines).get("eta_minutes").asInt());
    }
  }

  @Test
  void compatibleBatch() throws Exception {
    var a = actors(1, 2, 31);
    ping(a, 0, 31);
    var x = place(a);
    var y = place(a);
    ready(x);
    ready(y);
    for (int n = 0; n < 2; n++) {
      var f = awaitOffer(a, 0);
      api(200, decide(a, 0, f, "accept"), rt(a, 0), Map.of());
    }
    assertEquals(
        2, db.count("select active from riders where id=?", a.at("/riders/0/id").asText()));
    transition(x, 200, x.shop, "CANCELLED");
    transition(y, 200, y.shop, "CANCELLED");
  }

  @Test
  void documentation() throws Exception {
    var response =
        client.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs")).build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode());
    JsonNode spec = json.readTree(response.body());
    for (var ref : spec.findValuesAsText("$ref"))
      if (ref.startsWith("#/")) assertFalse(spec.at(ref.substring(1)).isMissingNode(), ref);
    assertTrue(
        spec.at("/paths/~1api~1orders/post/responses/200/content/application~1json/schema/$ref")
            .asText()
            .endsWith("Order"));
    assertTrue(
        spec.at(
                "/paths/~1api~1payments~1webhook/post/requestBody/content/application~1json/schema/$ref")
            .asText()
            .endsWith("Callback"));
  }

  @Test
  void acrossOrdersAndAccounts() throws Exception {
    var a = actors(1, 2, 8);
    var b = actors(0, 2, 7);
    var x = place(a);
    var y = place(b);
    transition(x, 403, y.shop, "CANCELLED");
    var event = UUID.randomUUID().toString();
    String body =
        json.writeValueAsString(
            Map.of(
                "type",
                "payment.succeeded",
                "id",
                event,
                "data",
                Map.of("order_id", x.id, "amount", x.order.get("total"))));
    api(
        401,
        "payments/webhook",
        null,
        body,
        "X-Signature",
        "t=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64));
    api(200, "payments/webhook", null, body, "X-Signature", sign(body, 0));
    String replay = body.replace(x.id, y.id);
    api(409, "payments/webhook", null, replay, "X-Signature", sign(replay, 0));
    assertEquals(
        "PENDING", api(200, "orders/" + y.id, y.customer, null).get("payment_status").asText());
    transition(x, 200, x.customer, "CANCELLED");
    transition(y, 200, y.customer, "CANCELLED");
  }

  @Test
  void revokedAndFullRider() throws Exception {
    var a = actors(1, 1, 32);
    var x = place(a);
    ping(a, 0, 32);
    ready(x);
    var offer = awaitOffer(a, 0);
    api(200, riderPath(a, 0) + "/offline", rt(a, 0), Map.of());
    api(409, decide(a, 0, offer, "accept"), rt(a, 0), Map.of());
    transition(x, 200, x.shop, "CANCELLED");
    assertEquals(
        0, db.count("select reserved from riders where id=?", a.at("/riders/0/id").asText()));
  }

  @Test
  void distantBatchNotEligible() throws Exception {
    var a = actors(1, 2, 35);
    ping(a, 0, 35);
    var x = place(a);
    ready(x);
    api(200, decide(a, 0, awaitOffer(a, 0), "accept"), rt(a, 0), Map.of());
    var o =
        api(
            200,
            "orders",
            x.customer,
            Map.of(
                "restaurant_id",
                a.at("/restaurants/0/id").asText(),
                "dropoff",
                Map.of("lat", 35.05, "lng", 77.59)),
            "Idempotency-Key",
            "distant");
    var y = new Case(a, x.customer, x.shop, o.get("id").asText(), o);
    ready(y);
    dispatch.match(y.id);
    assertTrue(inbox(a, 0).isEmpty());
    transition(x, 200, x.shop, "CANCELLED");
    transition(y, 200, y.shop, "CANCELLED");
  }

  @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;
  @Autowired org.springframework.amqp.rabbit.core.RabbitTemplate broker;

  @Test
  void rateLimit() {
    var a = actors(0, 1, 40);
    String token = a.at("/customers/0/token").asText();
    String bucket = "limit:" + a.at("/customers/0/id").asText() + ":me:";
    long minute = Instant.now().getEpochSecond() / 60;
    for (long n : List.of(minute, minute + 1))
      redis.opsForValue().set(bucket + n, "600", Duration.ofSeconds(10));
    api(429, "me", token, null);
  }

  @Test
  void failedWorkGoesToDeadLetterQueue() {
    String missing = UUID.randomUUID().toString();
    broker.convertAndSend("tests.ready", missing);
    assertEquals(missing, broker.receiveAndConvert("tests.ready.dead", 6500));
  }

  @Test
  void demandWidensBatchWithinBounds() throws Exception {
    var a = actors(1, 2, 41);
    ping(a, 0, 41);
    var x = place(a);
    ready(x);
    api(200, decide(a, 0, awaitOffer(a, 0), "accept"), rt(a, 0), Map.of());
    var other = place(actors(0, 1, 43));
    ready(other);
    var o =
        api(
            200,
            "orders",
            x.customer,
            Map.of(
                "restaurant_id",
                a.at("/restaurants/0/id").asText(),
                "dropoff",
                Map.of("lat", 41.009, "lng", 77.59)),
            "Idempotency-Key",
            "surge");
    var y = new Case(a, x.customer, x.shop, o.get("id").asText(), o);
    ready(y);
    var surgeOffer = awaitOffer(a, 0);
    assertTrue(offerDetails(a, 0, surgeOffer.get("offer_id").asText()).get("surge").asBoolean());
    for (var item : List.of(x, y, other)) transition(item, 200, item.shop, "CANCELLED");
  }

  @Test
  void testModePayments() throws Exception {
    assertThrows(
        IllegalArgumentException.class,
        () -> new StripeTestGateway("sk_live_" + UUID.randomUUID()));
    var x = place(actors(0, 1, 12));
    String path = "payments/test/" + x.id;
    api(403, path, x.a.at("/customers/1/token").asText(), Map.of("card", "SUCCESS"));
    api(400, path, x.customer, Map.of("card", "UNSUPPORTED"));
    assertEquals(
        "FAILED",
        api(200, path, x.customer, Map.of("card", "DECLINE")).get("payment_status").asText());
    transition(x, 409, x.shop, "ACCEPTED");
    var paid = api(200, path, x.customer, Map.of("card", "SUCCESS"));
    assertEquals("SUCCEEDED", paid.get("payment_status").asText());
    api(409, path, x.customer, Map.of("card", "SUCCESS"));
    var a =
        db.one(
            "select id,intent_id from payment_attempts where order_id=? and state='SUCCEEDED'",
            x.id);
    var obj =
        Map.of(
            "object",
            "payment_intent",
            "id",
            a.get("intent_id"),
            "amount",
            14000,
            "amount_received",
            14000,
            "currency",
            "inr",
            "status",
            "succeeded",
            "metadata",
            Map.of("order_id", x.id, "attempt_id", a.get("id")));
    String event =
        json.writeValueAsString(
            Map.of(
                "object",
                "event",
                "type",
                "payment_intent.succeeded",
                "id",
                "evt_" + UUID.randomUUID(),
                "livemode",
                false,
                "data",
                Map.of("object", obj)));
    String route = "payments/stripe/webhook", h = "Stripe-Signature";
    int count = db.count("select count(*) from orders");
    api(401, route, null, event + " ", h, sign(event, 0));
    String live = event.replace("\"livemode\":false", "\"livemode\":true");
    api(400, route, null, live, h, sign(live, 0));
    for (int i = 0; i < 2; i++) api(200, route, null, event, h, sign(event, 0));
    assertEquals(count, db.count("select count(*) from orders"));
    assertEquals(1, db.count("select count(*) from stripe_notifications where order_id=?", x.id));
    assertEquals(
        1, db.count("select count(*) from payments where order_id=? and status='SUCCEEDED'", x.id));
    transition(x, 200, x.customer, "CANCELLED");
    transition(x, 409, x.customer, "CANCELLED");
    for (int i = 0;
        i < 50
            && db.count(
                    "select count(*) from order_refunds where order_id=? and state='SUCCEEDED'",
                    x.id)
                == 0;
        i++) Thread.sleep(150);
    var refunded = api(200, "orders/" + x.id, x.customer, null);
    assertEquals("SUCCEEDED", refunded.get("refund_status").asText());
    assertEquals(
        1, db.count("select count(*) from payments where order_id=? and status='REFUNDED'", x.id));
  }

  @Autowired AuthApi auth;
  @Autowired Accounts accounts;

  @Test
  void orderTickets() {
    var admin =
        accounts.saveAndFlush(
            new Account("Operations", UUID.randomUUID() + "@example.com", "!", "ADMIN"));
    var token = (String) auth.session(admin).get("token");
    var x = place(actors(0, 1, 44));
    var path = "orders/" + x.id + "/tickets";
    String other = x.a.at("/customers/1/token").asText();
    transition(x, 200, x.customer, "CANCELLED");
    var report = Map.of("category", "PAYMENT_ISSUE", "description", "Please check payment");
    api(403, path, x.shop, report);
    api(403, path, other, report);
    api(403, path, other, null);
    api(403, "admin/tickets", x.customer, null);
    api(400, path, x.customer, Map.of("category", "OTHER", "description", "Question"));
    api(400, path, x.customer, Map.of("category", "WRONG_ITEM", "description", " "));
    for (String issue : List.of("MISSING_ITEM", "LATE_ORDER", "WRONG_ITEM", "PAYMENT_ISSUE")) {
      var ticket = api(200, path, x.customer, Map.of("category", issue, "description", "Details"));
      assertEquals("OPEN", ticket.get("status").asText());
      var inbox = api(200, "admin/tickets", token, null);
      assertEquals(ticket.get("id"), inbox.get(0).get("id"));
    }
    api(409, path, x.customer, report);
    var list = api(200, path, x.customer, null);
    assertEquals(4, list.size());
    String route = "admin/tickets/" + list.at("/0/id").asText() + "/resolve";
    var result = Map.of("resolution", "Refund confirmed");
    api(403, route, x.customer, result);
    api(400, route, token, Map.of("resolution", " "));
    api(200, route, token, result);
    api(409, route, token, result);
    var updated = api(200, path, x.customer, null).get(0);
    assertEquals("RESOLVED", updated.get("status").asText());
    assertEquals("Refund confirmed", updated.get("resolution").asText());
    assertFalse(updated.has("resolved_by"));
    assertTrue(
        api(200, "admin/tickets?status=RESOLVED", token, null)
            .toString()
            .contains(updated.get("id").asText()));
  }

  String slotRoute = "restaurant/pickup-slots";

  void capacity(int expected, String slot, String token, int amount) throws Exception {
    setCapacity(expected, slotRoute, slot, token, amount);
  }

  void setCapacity(int expected, String route, String slot, String token, int amount)
      throws Exception {
    var req =
        HttpRequest.newBuilder(URI.create(url(route + "/" + slot)))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "application/json")
            .PUT(
                HttpRequest.BodyPublishers.ofString(
                    json.writeValueAsString(Map.of("capacity", amount))))
            .build();
    assertEquals(expected, client.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @Test
  void pickupRace() throws Exception {
    var a = actors(1, 1, 47);
    String c = a.at("/customers/0/token").asText(),
        c2 = a.at("/customers/1/token").asText(),
        shop = a.at("/restaurants/0/token").asText(),
        rid = a.at("/restaurants/0/id").asText(),
        listing = "restaurants/" + rid + "/pickup-slots";
    var time = Instant.now().plusSeconds(7200).toString();
    var slotBody = Map.of("starts_at", time, "capacity", 2);
    api(403, slotRoute, c, slotBody);
    api(
        400,
        slotRoute,
        shop,
        Map.of("starts_at", Instant.now().minusSeconds(3600).toString(), "capacity", 1));
    api(400, slotRoute, shop, Map.of("starts_at", time, "capacity", 0));
    String slot = api(200, slotRoute, shop, slotBody).get("id").asText();
    api(409, slotRoute, shop, slotBody);
    var another = actors(0, 1, 48);
    capacity(404, slot, another.at("/restaurants/0/token").asText(), 5);
    capacity(200, slot, shop, 1);
    api(
        404,
        "orders",
        c,
        Map.of("restaurant_id", another.at("/restaurants/0/id").asText(), "pickup_slot_id", slot),
        "Idempotency-Key",
        "bad");
    assertEquals(1, api(200, listing, c, null).at("/0/remaining").asInt());
    var input = Map.of("restaurant_id", rid, "pickup_slot_id", slot);
    var start = new CyclicBarrier(2);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var results = new ArrayList<Future<JsonNode>>();
      for (String who : List.of(c, c2))
        results.add(
            pool.submit(
                () -> {
                  start.await(3, TimeUnit.SECONDS);
                  return api(0, "orders", who, input, "Idempotency-Key", "race");
                }));
      var responses = List.of(results.getFirst().get(), results.getLast().get());
      assertEquals(1, responses.stream().filter(r -> r.has("id")).count());
      assertEquals(1, responses.stream().filter(r -> r.at("/error/code").asInt() == 409).count());
    }
    assertEquals(1, db.count("select count(*) from orders where pickup_slot_id=?", slot));
    String winner =
        db.str("select customer_id from orders where pickup_slot_id=?", slot)
                .equals(a.at("/customers/0/id").asText())
            ? c
            : c2;
    var winning = api(200, "orders", winner, input, "Idempotency-Key", "race");
    assertEquals(0, api(200, listing, shop, null).at("/0/remaining").asInt());
    api(409, "orders", winner, Map.of("restaurant_id", rid), "Idempotency-Key", "race");
    transition(
        new Case(a, winner, shop, winning.get("id").asText(), winning), 200, winner, "CANCELLED");
    assertEquals(1, api(200, listing, c, null).at("/0/remaining").asInt());
    capacity(200, slot, shop, 2);
    for (String who : List.of(c, c2)) api(200, "orders", who, input, "Idempotency-Key", "rebook");
    capacity(409, slot, shop, 1);
    assertEquals(0, api(200, listing, c, null).at("/0/remaining").asInt());
  }

  @Test
  void pickupLifecycle() throws Exception {
    var a = actors(1, 1, 49);
    String c = a.at("/customers/0/token").asText(),
        shop = a.at("/restaurants/0/token").asText(),
        rid = a.at("/restaurants/0/id").asText();
    String slot =
        api(
                200,
                slotRoute,
                shop,
                Map.of("starts_at", Instant.now().plusSeconds(5400).toString(), "capacity", 1))
            .get("id")
            .asText();
    var order =
        api(
            200,
            "orders",
            c,
            Map.of("restaurant_id", rid, "pickup_slot_id", slot, "address", "Wrong address"),
            "Idempotency-Key",
            "pickup");
    String id = order.get("id").asText();
    var x = new Case(a, c, shop, id, order);
    assertEquals("PICKUP", order.get("fulfillment").asText());
    assertEquals(order.get("pickup_address"), order.get("address"));
    assertEquals(0, order.get("delivery_fee").asInt());
    assertEquals(105, order.get("total").asInt());
    ping(a, 0, 49);
    api(200, "payments/test/" + id, c, Map.of("card", "SUCCESS"));
    transition(x, 200, shop, "ACCEPTED");
    transition(x, 409, shop, "DELIVERED");
    transition(x, 200, shop, "READY");
    assertEquals(0, db.count("select count(*) from dispatch_events where order_id=?", id));
    dispatch.match(id);
    assertEquals(0, db.count("select count(*) from rider_offers where order_id=?", id));
    assertEquals(0, db.count("select count(*) from deliveries where order_id=?", id));
    var current = api(200, "orders/" + id, c, null);
    assertTrue(current.path("eta_minutes").isNull());
    assertTrue(current.path("rider_id").isNull());
    String reply =
        api(200, "support/ask", c, Map.of("order_id", id, "question", "Where is my order?"))
            .get("answer")
            .asText();
    assertTrue(reply.contains("Scheduled pickup"));
    assertFalse(reply.contains("rider"));
    transition(x, 403, c, "DELIVERED");
    transition(x, 403, rt(a, 0), "PICKED_UP");
    transition(x, 200, shop, "DELIVERED");
    api(200, "orders/" + id + "/review", c, Map.of("rating", 5, "comment", "Collected"));
    var delivery = place(a);
    assertEquals("DELIVERY", delivery.order.get("fulfillment").asText());
    assertEquals(35, delivery.order.get("delivery_fee").asInt());
    ping(a, 0, 49);
    ready(delivery);
    api(200, decide(a, 0, awaitOffer(a, 0), "accept"), rt(a, 0), Map.of());
    transition(delivery, 403, shop, "DELIVERED");
    transition(delivery, 200, rt(a, 0), "PICKED_UP");
    transition(delivery, 200, rt(a, 0), "DELIVERED");
  }

  @Test
  void webhookBeforeResponse() throws Exception {
    var x = place(actors(0, 1, 50));
    var attempt =
        db.str(
            "insert into payment_attempts(order_id,provider,test_card)"
                + " values(?,'LOCAL_TEST','SUCCESS') returning id",
            x.id);
    transition(x, 409, x.customer, "CANCELLED");
    String intent = "pi_" + UUID.randomUUID();
    var obj =
        Map.of(
            "object",
            "payment_intent",
            "id",
            intent,
            "amount",
            14000,
            "amount_received",
            14000,
            "currency",
            "inr",
            "status",
            "succeeded",
            "metadata",
            Map.of("order_id", x.id, "attempt_id", attempt));
    String event =
        json.writeValueAsString(
            Map.of(
                "object",
                "event",
                "type",
                "payment_intent.succeeded",
                "id",
                "evt_" + UUID.randomUUID(),
                "livemode",
                false,
                "data",
                Map.of("object", obj)));
    String path = "payments/stripe/webhook", header = "Stripe-Signature";
    String wrong = event.replace("14000", "14001");
    api(400, path, null, wrong, header, sign(wrong, 0));
    api(401, path, null, event, header, sign(event, -500));
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks = new ArrayList<Future<JsonNode>>();
      for (int i = 0; i < 5; i++)
        tasks.add(pool.submit(() -> api(200, path, null, event, header, sign(event, 0))));
      for (var task : tasks) assertTrue(task.get().get("received").asBoolean());
    }
    assertEquals(
        "SUCCEEDED", api(200, "orders/" + x.id, x.customer, null).get("payment_status").asText());
    assertEquals(
        1,
        db.count(
            "select count(*) from orders where customer_id=?", x.a.at("/customers/0/id").asText()));
    assertEquals(1, db.count("select count(*) from stripe_notifications where order_id=?", x.id));
    assertEquals(
        1, db.count("select count(*) from payments where order_id=? and status='SUCCEEDED'", x.id));
    transition(x, 200, x.customer, "CANCELLED");
  }

  @Test
  void reorder() {
    var a = actors(0, 1, 52);
    var x = place(a);
    var customer = a.at("/customers/0/id").asText();
    var path = "orders/" + x.id + "/reorder";
    api(409, path, x.customer, null);
    api(403, path, x.shop, null);
    api(403, path, a.at("/customers/1/token").asText(), null);
    var original = x.order.at("/items/0/item_id").asText();
    var shop = x.order.get("restaurant_id").asText();
    // Simulate a completed historical order, including two unavailable dishes.
    db.run("update orders set status='DELIVERED' where id=?", x.id);
    db.run("update order_items set quantity=2 where order_id=?", x.id);
    db.run("update menu_items set price=123.50 where id=?", original);
    for (var name : List.of("Removed", "Sold out")) {
      var item =
          db.str(
              """
insert into menu_items(category_id,name,description,image,price,veg,deleted,available)
select category_id,?,'Test','curry',25,true,?,false from menu_items where id=? returning id
""",
              name,
              name.equals("Removed"),
              original);
      db.run("insert into order_items values(?,?,?,?,?)", x.id, item, name, 25, 1);
    }
    var other = actors(0, 1, 53).at("/restaurants/0/id").asText();
    db.run("insert into carts values(?,?)", customer, other);
    db.run(
        "insert into cart_items select ?,i.id,1 from menu_items i join menu_categories c on"
            + " c.id=i.category_id where c.restaurant_id=?",
        customer,
        other);
    var p = api(200, path, x.customer, null);
    assertEquals(3, p.get("items").size());
    assertTrue(p.toString().contains("SOLD_OUT") && p.toString().contains("REMOVED"));
    assertEquals(other, api(200, "cart", x.customer, null).at("/0/restaurant_id").asText());
    api(409, path, x.customer, Map.of("revision", p.get("revision").asText()));
    var replace = Map.of("revision", p.get("revision").asText(), "replace", true);
    api(403, path, a.at("/customers/1/token").asText(), replace);
    db.run("update cart_items set quantity=3 where customer_id=?", customer);
    api(409, path, x.customer, replace);
    var edited = api(200, path, x.customer, null);
    db.run("update menu_items set price=120 where id=?", original);
    api(
        409,
        path,
        x.customer,
        Map.of("revision", edited.get("revision").asText(), "replace", true));
    db.run("update menu_items set available=false where id=?", original);
    var empty = api(200, path, x.customer, null);
    api(409, path, x.customer, Map.of("revision", empty.get("revision").asText(), "replace", true));
    assertEquals(3, api(200, "cart", x.customer, null).at("/0/quantity").asInt());
    db.run("update menu_items set available=true where id=?", original);
    var current = api(200, path, x.customer, null);
    for (var line : current.get("items"))
      if (original.equals(line.get("item_id").asText())) {
        assertTrue(line.get("price_changed").asBoolean());
        assertEquals(100, line.get("previous_price").asInt());
        assertEquals(120, line.get("price").asInt());
      }
    var accepted = Map.of("revision", current.get("revision").asText(), "replace", true);
    api(200, path, x.customer, accepted);
    api(409, path, x.customer, accepted);
    var cart = api(200, "cart", x.customer, null);
    assertEquals(1, cart.size());
    assertEquals(2, cart.at("/0/quantity").asInt());
    assertEquals(120, cart.at("/0/price").asInt());
    assertEquals(shop, cart.at("/0/restaurant_id").asText());
    assertEquals(1, db.count("select count(*) from orders where customer_id=?", customer));
    assertEquals(0, db.count("select count(*) from payment_attempts where order_id=?", x.id));
    assertEquals(1, db.count("select count(*) from payments where order_id=?", x.id));
    assertEquals(
        100,
        db.count(
            "select price::int from order_items where order_id=? and item_id=?", x.id, original));

    db.run("delete from carts where customer_id=?", customer);
    db.run("update restaurants set is_open=false where id=?", shop);
    var closed = api(200, path, x.customer, null);
    assertFalse(closed.get("is_open").asBoolean());
    api(409, path, x.customer, Map.of("revision", closed.get("revision").asText()));
    assertTrue(api(200, "cart", x.customer, null).isEmpty());
    db.run("update restaurants set is_open=true where id=?", shop);
    var fresh = api(200, path, x.customer, null);
    assertTrue(fresh.get("cart_restaurant").isNull());
    api(200, path, x.customer, Map.of("revision", fresh.get("revision").asText()));
    assertEquals(cart, api(200, "cart", x.customer, null));
    assertEquals(1, api(200, "orders", x.customer, null).size());
  }

  @Test
  void vegStorefront() {
    var a = actors(0, 1, 54);
    String shop = a.at("/restaurants/0/id").asText(), token = a.at("/restaurants/0/token").asText();
    db.run("update restaurants set listed=true where id=?", shop);
    db.run(
        "update menu_items set available=false where category_id in(select id from menu_categories"
            + " where restaurant_id=?)",
        shop);
    // The label and category cannot confer a vegetarian tag.
    api(
        200,
        "restaurant/menu",
        token,
        Map.of(
            "name",
            "Pure veg salad",
            "description",
            "Special",
            "image",
            "salad",
            "available",
            true,
            "price",
            19));
    var only = api(200, "restaurants?veg=true", null, null);
    assertFalse(only.toString().contains(shop));
    var added =
        api(
            200,
            "restaurant/menu",
            token,
            Map.of(
                "name",
                "House plate",
                "description",
                "Special",
                "image",
                "dosa",
                "available",
                true,
                "price",
                140,
                "veg",
                true));
    var menu = api(200, "restaurants/" + shop + "?veg=true", null, null);
    assertEquals(1, menu.get("menu").size());
    assertEquals("House plate", menu.get("dishes").asText());
    assertEquals(140, menu.get("price").asInt());
    assertEquals("dosa", menu.get("dish_categories").asText());
    assertTrue(api(200, "restaurants?veg=true", null, null).toString().contains(shop));
    assertEquals(19, api(200, "restaurants/" + shop, null, null).get("price").asInt());
    db.run("update menu_items set deleted=true where id=?", added.get("id").asText());
    assertFalse(api(200, "restaurants?veg=true", null, null).toString().contains(shop));
    db.run("update restaurants set listed=false where id=?", shop);
  }

  boolean includesShop(JsonNode rows, String id) {
    for (var row : rows) if (row.path("restaurant_id").asText().equals(id)) return true;
    return false;
  }

  @Test
  void liveCollections() {
    var a = actors(0, 1, 13.083);
    String shop = a.at("/restaurants/0/id").asText(),
        token = a.at("/restaurants/0/token").asText(),
        customer = a.at("/customers/0/token").asText();
    String item =
        db.str(
            "select i.id from menu_items i join menu_categories c on c.id=i.category_id where"
                + " c.restaurant_id=?",
            shop);
    db.run("update restaurant_addresses set lng=77.484 where restaurant_id=?", shop);
    db.run("update menu_items set price=149.99,veg=false where id=?", item);
    assertFalse(includesShop(api(200, "collections", null, null).get("lunch"), shop));
    db.run("update restaurants set listed=true where id=?", shop);
    var home = api(200, "collections", null, null);
    assertTrue(includesShop(home.get("lunch"), shop));
    assertFalse(includesShop(home.get("quick_pickup"), shop));
    assertFalse(includesShop(api(200, "collections?veg=true", null, null).get("lunch"), shop));
    db.run("update menu_items set price=150 where id=?", item);
    assertFalse(includesShop(api(200, "collections", null, null).get("lunch"), shop));
    api(
        200,
        slotRoute,
        token,
        Map.of("starts_at", Instant.now().plusSeconds(3600).toString(), "capacity", 3));
    db.run(
        "insert into pickup_slots(restaurant_id,starts_at,capacity) values(?,now()-interval '5"
            + " minutes',1)",
        shop);
    assertFalse(includesShop(api(200, "collections", null, null).get("quick_pickup"), shop));
    var slot =
        api(
            200,
            slotRoute,
            token,
            Map.of("starts_at", Instant.now().plusSeconds(1200).toString(), "capacity", 1));
    var pickup = api(200, "collections", null, null).get("quick_pickup");
    assertTrue(includesShop(pickup, shop));
    assertFalse(
        includesShop(api(200, "collections?veg=true", null, null).get("quick_pickup"), shop));
    db.run("update menu_items set price=110,veg=true where id=?", item);
    var veg = api(200, "collections?veg=true", null, null);
    assertTrue(includesShop(veg.get("lunch"), shop));
    assertTrue(includesShop(veg.get("quick_pickup"), shop));
    var order =
        api(
            200,
            "orders",
            customer,
            Map.of(
                "restaurant_id",
                shop,
                "pickup_slot_id",
                slot.get("id").asText(),
                "items",
                List.of(Map.of("item_id", item, "quantity", 1))),
            "Idempotency-Key",
            "last");
    assertFalse(includesShop(api(200, "collections", null, null).get("quick_pickup"), shop));
    transition(
        new Case(a, customer, token, order.get("id").asText(), order), 200, customer, "CANCELLED");
    assertTrue(includesShop(api(200, "collections", null, null).get("quick_pickup"), shop));
    db.run("update restaurant_addresses set lng=77.59 where restaurant_id=?", shop);
    assertFalse(includesShop(api(200, "collections", null, null).get("quick_pickup"), shop));
    db.run("update restaurant_addresses set lng=77.484 where restaurant_id=?", shop);
    for (String change : List.of("is_open=false", "is_open=true")) {
      db.run("update restaurants set " + change + " where id=?", shop);
      if (change.endsWith("true")) db.run("update menu_items set available=false where id=?", item);
      var hidden = api(200, "collections", null, null);
      assertFalse(includesShop(hidden.get("quick_pickup"), shop));
      assertFalse(includesShop(hidden.get("lunch"), shop));
    }
    db.run("update restaurants set listed=false where id=?", shop);
  }

  static final String DELIVERY_SLOTS = "restaurant/delivery-slots";

  Map<String, Object> window(Instant start, int capacity) {
    return Map.of(
        "starts_at",
        start.toString(),
        "ends_at",
        start.plusSeconds(1800).toString(),
        "capacity",
        capacity);
  }

  Case scheduled(JsonNode a, Instant starts) {
    String shop = a.at("/restaurants/0/token").asText(), user = a.at("/customers/0/token").asText();
    var slot = api(200, DELIVERY_SLOTS, shop, window(starts, 1));
    var order =
        api(
            200,
            "orders",
            user,
            Map.of(
                "restaurant_id",
                a.at("/restaurants/0/id").asText(),
                "delivery_slot_id",
                slot.get("id").asText()),
            "Idempotency-Key",
            UUID.randomUUID().toString());
    return new Case(a, user, shop, order.get("id").asText(), order);
  }

  @Test
  void deliveryCapacity() throws Exception {
    var a = actors(0, 1, 55);
    String c = a.at("/customers/0/token").asText(),
        other = a.at("/customers/1/token").asText(),
        shop = a.at("/restaurants/0/token").asText(),
        rid = a.at("/restaurants/0/id").asText(),
        list = "restaurants/" + rid + "/delivery-slots";
    var foreign = actors(0, 1, 56);
    String foreignShop = foreign.at("/restaurants/0/token").asText();
    var start = Instant.now().plusSeconds(7200);
    api(403, DELIVERY_SLOTS, c, window(start, 1));
    api(400, DELIVERY_SLOTS, shop, window(start, 0));
    api(400, DELIVERY_SLOTS, shop, window(Instant.now().minusSeconds(60), 1));
    api(
        400,
        DELIVERY_SLOTS,
        shop,
        Map.of("starts_at", start.toString(), "ends_at", start.toString(), "capacity", 1));
    var slot = api(200, DELIVERY_SLOTS, shop, window(start, 2)).get("id").asText();
    api(409, DELIVERY_SLOTS, shop, window(start.plusSeconds(60), 1));
    api(200, DELIVERY_SLOTS, shop, window(start.plusSeconds(1800), 1));
    setCapacity(404, DELIVERY_SLOTS, slot, foreignShop, 1);
    setCapacity(200, DELIVERY_SLOTS, slot, shop, 1);
    api(403, list, foreignShop, null);
    var body = Map.of("restaurant_id", rid, "delivery_slot_id", slot);
    api(
        400,
        "orders",
        c,
        Map.of("restaurant_id", rid, "delivery_slot_id", slot, "pickup_slot_id", "conflict"),
        "Idempotency-Key",
        "both");
    api(
        404,
        "orders",
        c,
        Map.of("restaurant_id", foreign.at("/restaurants/0/id").asText(), "delivery_slot_id", slot),
        "Idempotency-Key",
        "other");
    var startRace = new CyclicBarrier(2);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = new ArrayList<Future<JsonNode>>();
      for (String who : List.of(c, other))
        futures.add(
            pool.submit(
                () -> {
                  startRace.await(5, TimeUnit.SECONDS);
                  return api(0, "orders", who, body, "Idempotency-Key", "race");
                }));
      var first = futures.getFirst().get();
      var second = futures.getLast().get();
      var success = first.has("id") ? first : second;
      assertEquals(409, (first.has("id") ? second : first).at("/error/code").asInt());
      String owner = first.has("id") ? c : other;
      assertEquals(
          success.get("id"), api(200, "orders", owner, body, "Idempotency-Key", "race").get("id"));
      api(409, "orders", owner, Map.of("restaurant_id", rid), "Idempotency-Key", "race");
    }
    assertEquals(1, db.count("select count(*) from orders where delivery_slot_id=?", slot));
    assertEquals(0, api(200, list, c, null).at("/0/remaining").asInt());
    setCapacity(200, DELIVERY_SLOTS, slot, shop, 2);
    // A 0.01 degree latitude difference is about 1.11 km: four travel minutes plus three for
    // approach.
    var farther =
        api(
            200,
            "orders",
            c,
            Map.of(
                "restaurant_id",
                rid,
                "delivery_slot_id",
                slot,
                "dropoff",
                Map.of("lat", 55.01, "lng", 77.59)),
            "Idempotency-Key",
            "next");
    var requested = Instant.parse(farther.get("delivery_start").asText());
    assertEquals(requested.minusSeconds(420), Instant.parse(farther.get("dispatch_at").asText()));
    setCapacity(409, DELIVERY_SLOTS, slot, shop, 1);
    var expired =
        db.str(
            "insert into delivery_slots(restaurant_id,starts_at,ends_at,capacity)"
                + " values(?,now()-interval '1 minute',now()+interval '1 minute',1) returning id",
            rid);
    api(
        409,
        "orders",
        c,
        Map.of("restaurant_id", rid, "delivery_slot_id", expired),
        "Idempotency-Key",
        "expired");
  }

  @Test
  void deliveryDispatchTiming() throws Exception {
    var a = actors(1, 1, 57);
    // Same kitchen and destination pin. The travel allowance is zero, approach is three minutes.
    Instant start =
        Instant.now().plusSeconds(192).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    var x = scheduled(a, start);
    assertEquals("SCHEDULED_DELIVERY", x.order.get("fulfillment").asText());
    assertEquals(35, x.order.get("delivery_fee").asInt());
    assertEquals(start.minusSeconds(180), Instant.parse(x.order.get("dispatch_at").asText()));
    ping(a, 0, 57);
    transition(x, 409, x.shop, "ACCEPTED");
    api(200, "payments/test/" + x.id, x.customer, Map.of("card", "SUCCESS"));
    transition(x, 200, x.shop, "ACCEPTED");
    assertEquals(0, db.count("select count(*) from dispatch_events where order_id=?", x.id));
    transition(x, 200, x.shop, "READY");
    dispatch.match(x.id);
    assertTrue(inbox(a, 0).isEmpty());
    assertEquals(
        1,
        db.count(
            "select count(*) from dispatch_events e join orders o on e.order_id=o.id where o.id=?"
                + " and e.due=o.dispatch_at and due>clock_timestamp()",
            x.id));
    var before = api(200, "orders/" + x.id, x.customer, null);
    assertTrue(before.path("dispatch_waiting").asBoolean());
    assertTrue(before.path("eta_minutes").isNull());
    var reply =
        api(
            200,
            "support/ask",
            x.customer,
            Map.of("order_id", x.id, "question", "Why is it late?"));
    assertEquals("NONE", reply.get("delay_reason").asText());
    assertTrue(reply.get("answer").asText().contains("Scheduled delivery"));
    Thread.sleep(Math.max(0, Duration.between(Instant.now(), start.minusSeconds(180)).toMillis()));
    var offer = awaitOffer(a, 0);
    assertEquals(x.id, offer.get("order_id").asText());
    var detailedOffer = offerDetails(a, 0, offer.get("offer_id").asText());
    assertEquals(x.order.get("delivery_start"), detailedOffer.get("delivery_start"));
    assertEquals(x.order.get("delivery_end"), detailedOffer.get("delivery_end"));
    assertEquals(
        1,
        db.count(
            "select count(*) from rider_offers f join orders o on f.order_id=o.id where o.id=? and"
                + " f.created_at>=o.dispatch_at and f.created_at<o.dispatch_at+interval '9"
                + " seconds'",
            x.id));
    dispatch.match(x.id);
    assertEquals(1, inbox(a, 0).size());
    api(200, decide(a, 0, offer, "accept"), rt(a, 0), Map.of());
    transition(x, 409, x.customer, "CANCELLED");
    transition(x, 200, rt(a, 0), "PICKED_UP");
    transition(x, 200, rt(a, 0), "DELIVERED");
  }

  @Test
  void cancelBeforeDispatch() throws Exception {
    var a = actors(1, 1, 58);
    var x = scheduled(a, Instant.now().plusSeconds(5400));
    String listing = "restaurants/" + x.order.get("restaurant_id").asText() + "/delivery-slots";
    api(200, "payments/test/" + x.id, x.customer, Map.of("card", "SUCCESS"));
    transition(x, 200, x.shop, "ACCEPTED");
    transition(x, 200, x.shop, "READY");
    assertEquals(0, api(200, listing, x.customer, null).at("/0/remaining").asInt());
    transition(x, 200, x.customer, "CANCELLED");
    transition(x, 409, x.customer, "CANCELLED");
    ping(a, 0, 58);
    dispatch.match(x.id);
    assertEquals(0, db.count("select count(*) from dispatch_events where order_id=?", x.id));
    assertEquals(0, db.count("select count(*) from rider_offers where order_id=?", x.id));
    assertEquals(1, api(200, listing, x.customer, null).at("/0/remaining").asInt());
    for (int i = 0;
        i < 50
            && db.count(
                    "select count(*) from order_refunds where order_id=? and state='SUCCEEDED'",
                    x.id)
                == 0;
        i++) Thread.sleep(150);
    assertEquals(
        "SUCCEEDED", api(200, "orders/" + x.id, x.customer, null).path("refund_status").asText());
  }

  @Test
  void readyAfterDispatchTime() throws Exception {
    var a = actors(1, 1, 59);
    var x = scheduled(a, Instant.now().plusSeconds(100));
    ping(a, 0, 59);
    assertFalse(x.order.path("dispatch_waiting").asBoolean());
    assertTrue(inbox(a, 0).isEmpty());
    ready(x);
    assertEquals(x.id, awaitOffer(a, 0).get("order_id").asText());
    transition(x, 200, x.shop, "CANCELLED");
    assertTrue(inbox(a, 0).isEmpty());
  }

  Map<String, Object> askConfirm(String customer, Map<?, ?> body) {
    String token = api(200, "ask/review", customer, body).get("token").asText();
    return Map.of("confirmed", true, "token", token);
  }

  @Test
  void askCheckoutRepricesAndRequiresOwnerConfirmation() {
    var a = actors(0, 1, 21);
    var c = a.at("/customers/0/token").asText();
    var uid = a.at("/customers/0/id").asText();
    var other = a.at("/customers/1/token").asText();
    var shop = a.at("/restaurants/0/id").asText();
    db.run("update restaurants set listed=true where id=?", shop);
    var item =
        db.str(
            "select i.id from menu_items i join menu_categories m on m.id=i.category_id where"
                + " m.restaurant_id=?",
            shop);
    db.run("insert into carts values(?,?)", uid, shop);
    db.run("insert into cart_items values(?,?,1)", uid, item);
    var request =
        Map.of(
            "action",
            "CHECKOUT",
            "destination",
            Map.of("address", "Test", "dropoff", Map.of("lat", 12, "lng", 77)));
    api(403, "ask/review", a.at("/restaurants/0/token").asText(), request);
    var stale = askConfirm(c, request);
    api(400, "ask/confirm", c, Map.of("token", stale.get("token")));
    api(404, "ask/confirm", other, stale);
    db.run("update menu_items set price=120 where id=?", item);
    api(409, "ask/confirm", c, stale);
    assertTrue(api(200, "orders", c, null).isEmpty());
    var fresh = askConfirm(c, request);
    var paid = api(200, "ask/confirm", c, fresh);
    var id = paid.get("id").asText();
    assertEquals("SUCCEEDED", paid.get("payment_status").asText());
    assertEquals(id, api(200, "ask/confirm", c, fresh).get("id").asText());
    assertEquals(1, api(200, "orders", c, null).size());
    assertEquals(161, api(200, "orders/" + id, c, null).get("total").asInt());
    api(403, "orders/" + id, other, null);
    var ticket =
        Map.of(
            "action",
            "TICKET",
            "id",
            id,
            "report",
            Map.of("description", "Missing dish", "category", "MISSING_ITEM"));
    api(404, "ask/review", other, ticket);
    var send = askConfirm(c, ticket);
    var receipt = api(200, "ask/confirm", c, send);
    assertEquals(receipt.get("id"), api(200, "ask/confirm", c, send).get("id"));
    var cancel = Map.of("action", "CANCEL_ORDER", "id", id);
    api(404, "ask/review", other, cancel);
    var yes = askConfirm(c, cancel);
    assertEquals("PLACED", api(200, "orders/" + id, c, null).get("status").asText());
    assertEquals(id, api(200, "ask/confirm", c, yes).get("id").asText());
    assertEquals("CANCELLED", api(200, "orders/" + id, c, null).get("status").asText());
  }

  @Test
  void askBookingConcurrencyAndCapacityChanges() throws Exception {
    var a = actors(0, 1, 19);
    var c = a.at("/customers/0/token").asText();
    var other = a.at("/customers/1/token").asText();
    var shop = a.at("/restaurants/0/token").asText();
    String id =
        api(
                200,
                "dining/slots",
                shop,
                Map.of("seats", 8, "starts_at", Instant.now().plusSeconds(7200).toString()))
            .get("id")
            .asText();
    var req = Map.of("action", "BOOK", "party", 4, "id", id);
    var stale = askConfirm(c, req);
    api(200, "dining/slots/" + id + "/book", other, Map.of("count", 2));
    api(409, "ask/confirm", c, stale);
    assertTrue(api(200, "dining/reservations", c, null).isEmpty());
    var yes = askConfirm(c, req);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var calls = new ArrayList<Future<String>>();
      for (int i = 0; i < 5; i++)
        calls.add(pool.submit(() -> api(200, "ask/confirm", c, yes).get("id").asText()));
      var ids = new HashSet<String>();
      for (var call : calls) ids.add(call.get());
      assertEquals(1, ids.size());
    }
    var reservations = api(200, "dining/reservations", c, null);
    assertEquals(1, reservations.size());
    var booking = reservations.at("/0/id").asText();
    var cancel = Map.of("action", "CANCEL_TABLE", "id", booking);
    api(404, "ask/review", other, cancel);
    var confirm = askConfirm(c, cancel);
    assertFalse(api(200, "dining/reservations", c, null).at("/0/cancelled").asBoolean());
    assertEquals(booking, api(200, "ask/confirm", c, confirm).get("id").asText());
    assertTrue(api(200, "dining/reservations", c, null).at("/0/cancelled").asBoolean());
  }

  @Test
  void conciergeAccountRequiresOwnerAndCurrentReview() {
    var a = actors(0, 1, 17);
    String c = a.at("/customers/0/token").asText(), other = a.at("/customers/1/token").asText();
    assertFalse(api(200, "ask/context", c, null).get("model").asBoolean());
    api(403, "ask/context", a.at("/restaurants/0/token").asText(), null);
    var before = api(200, "me", c, null);
    var name = askConfirm(c, Map.of("action", "NAME", "name", "Asha"));
    var address =
        Map.of(
            "action",
            "ADDRESS",
            "destination",
            Map.of("address", "Hostel A", "dropoff", Map.of("lat", 13, "lng", 77)));
    var stale = askConfirm(c, address);
    api(404, "ask/confirm", other, name);
    api(400, "ask/confirm", c, Map.of("token", name.get("token"), "confirmed", false));
    assertEquals(before, api(200, "me", c, null));
    api(200, "ask/confirm", c, name);
    assertEquals("Asha", api(200, "me", c, null).get("name").asText());
    api(409, "ask/confirm", c, stale);
    var save = askConfirm(c, address);
    api(404, "ask/confirm", other, save);
    assertEquals(before.get("address"), api(200, "me", c, null).get("address"));
    api(200, "ask/confirm", c, save);
    assertTrue(api(200, "ask/confirm", c, save).get("replay").asBoolean());
    assertEquals("Hostel A", api(200, "me", c, null).get("address").asText());
    assertNotEquals("Hostel A", api(200, "me", other, null).path("address").asText());
  }

  @Test
  void conciergeCouponAndMenuExclusion() {
    var a = actors(0, 1, 23);
    String c = a.at("/customers/0/token").asText(),
        shop = a.at("/restaurants/0/id").asText(),
        user = a.at("/customers/0/id").asText();
    db.run("update restaurants set listed=true where id=?", shop);
    String dish =
        db.str(
            "select i.id from menu_items i join menu_categories m on i.category_id=m.id where"
                + " m.restaurant_id=?",
            shop);
    db.run("update menu_items set description='Fresh Paneer' where id=?", dish);
    var req =
        Map.of("restaurant_id", shop, "text", "meal", "veg", true, "exclude", List.of("paneer"));
    assertTrue(api(200, "meal/suggest", c, req).isEmpty());
    db.run("update menu_items set description='Dosa' where id=?", dish);
    assertEquals(1, api(200, "meal/suggest", c, req).size());
    db.run("insert into carts values(?,?)", user, shop);
    db.run("insert into cart_items values(?,?,1)", user, dish);
    String code = "SAVE" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    api(
        200,
        "restaurant/offers",
        a.at("/restaurants/0/token").asText(),
        Map.of(
            "code",
            code,
            "minimum",
            20,
            "amount",
            10,
            "usage_limit",
            2,
            "per_customer",
            1,
            "expires_at",
            Instant.now().plusSeconds(3600).toString()));
    var review =
        Map.of(
            "action",
            "CHECKOUT",
            "coupon",
            code,
            "destination",
            Map.of("address", "Test", "dropoff", Map.of("lat", 12, "lng", 77)));
    var yes = askConfirm(c, review);
    db.run("update promotions set active=false where code=?", code);
    api(409, "ask/confirm", c, yes);
    assertTrue(api(200, "orders", c, null).isEmpty());
    db.run("update promotions set active=true where code=?", code);
    var id = api(200, "ask/confirm", c, askConfirm(c, review)).get("id").asText();
    assertEquals(129.5, api(200, "orders/" + id, c, null).get("total").asDouble());
  }
}
