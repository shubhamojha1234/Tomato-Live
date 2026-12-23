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
      "WEBHOOK_SECRET=test-signing-key",
      "JWT_SECRET=test-only-long-key-with-at-least-32-bytes",
      "AI_API_KEY=",
      "dispatch.queue=tests.ready",
      "server.shutdown=immediate"
    })
class ApiTest {
  @DynamicPropertySource
  static void services(DynamicPropertyRegistry r) {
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
    assertTrue(awaitOffer(a, 0).get("surge").asBoolean());
    for (var item : List.of(x, y, other)) transition(item, 200, item.shop, "CANCELLED");
  }
}
