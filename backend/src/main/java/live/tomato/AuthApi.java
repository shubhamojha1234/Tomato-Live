package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

record Point(
    @NotNull @DecimalMin("-85") @DecimalMax("85") Double lat,
    @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}

@RestController
@RequestMapping("/api")
class AuthApi implements ApplicationRunner {
  final Locations gps;
  final Accounts users;
  final Db db;
  final BCryptPasswordEncoder bcrypt;
  final JwtEncoder tokens;

  @Value("${EVAL_ENABLED:false}")
  boolean eval;

  @Value("${DEMO_ENABLED:false}")
  boolean demo;

  @Value("${DEMO_PASSWORD:}")
  String password;

  AuthApi(Locations gps, Accounts users, Db db, BCryptPasswordEncoder bcrypt, JwtEncoder tokens) {
    this.gps = gps;
    this.users = users;
    this.db = db;
    this.bcrypt = bcrypt;
    this.tokens = tokens;
  }

  static final Point CITY = new Point(12.9716, 77.5946);

  record Registration(
      @NotBlank @Size(max = 80) String name,
      @NotBlank @Email @Size(max = 180) String email,
      @NotBlank @Size(min = 8, max = 72) String password,
      @Pattern(regexp = "CUSTOMER|RIDER|RESTAURANT") String role,
      @Valid Point location) {}

  record Login(@Email @NotBlank String email, @NotBlank @Size(max = 72) String password) {}

  record Actors(
      @Min(0) @Max(500) int riders,
      @Min(0) @Max(200) int restaurants,
      @Min(0) @Max(500) int customers,
      @Valid @NotNull Point near,
      @Min(1) @Max(10) int rider_capacity) {}

  Map<String, Object> session(Account a) {
    Instant now = Instant.now();
    var claims =
        JwtClaimsSet.builder()
            .issuer("tomato")
            .subject(a.id)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(43200))
            .claim("role", a.role)
            .claim("ver", a.version)
            .claim("scope", a.role.toLowerCase(Locale.ROOT))
            .build();
    String token =
        tokens
            .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
    return Map.of("token", token, "id", a.id, "name", a.name, "role", a.role);
  }

  Account create(
      String name, String email, String hash, String role, Point p, int capacity, boolean listed) {
    Account a = users.saveAndFlush(new Account(name, email.toLowerCase(Locale.ROOT), hash, role));
    switch (role) {
      case "CUSTOMER" ->
          db.run("insert into customers(id,lat,lng) values(?,?,?)", a.id, p.lat(), p.lng());
      case "RIDER" -> db.run("insert into riders(id,capacity) values(?,?)", a.id, capacity);
      case "RESTAURANT" -> {
        db.run(
            "insert into restaurants(id,cuisine,image,listed) values(?,'Indian','biryani',?)",
            a.id,
            listed);
        db.run(
            "insert into restaurant_addresses values(?,?,?,?)",
            a.id,
            "Bengaluru",
            p.lat(),
            p.lng());
        var cat =
            db.str(
                "insert into menu_categories(restaurant_id,name) values(?,'Specials') returning id",
                a.id);
        if (!listed)
          db.run(
              "insert into menu_items(category_id,name,description,price,image,veg) values(?,'House"
                  + " meal','Evaluation meal',100,'biryani',true)",
              cat);
      }
    }
    return a;
  }

  @PostMapping("/auth/register")
  @Transactional
  Map<String, Object> register(@Valid @RequestBody Registration r) {
    require(
        r.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
        400,
        "Password exceeds 72 bytes");
    return session(
        create(
            r.name,
            r.email,
            bcrypt.encode(r.password),
            Objects.requireNonNullElse(r.role, "CUSTOMER"),
            Objects.requireNonNullElse(r.location, CITY),
            2,
            true));
  }

  @PostMapping("/auth/login")
  Map<String, Object> login(@Valid @RequestBody Login l) {
    var a =
        users
            .findByEmail(l.email.toLowerCase(Locale.ROOT))
            .orElseThrow(() -> new Problem(401, "Invalid credentials"));
    require(
        a.passwordHash.startsWith("$2") && bcrypt.matches(l.password, a.passwordHash),
        401,
        "Invalid credentials");
    return session(a);
  }

  @PostMapping("/auth/logout")
  Map<String, Boolean> logout() {
    db.run("update users set version=version+1 where id=?", me());
    return Map.of("logged_out", true);
  }

  @GetMapping("/me")
  Map<String, Object> profile() {
    var m =
        db.one(
            "select u.id,u.name,u.email,u.role,c.address,c.lat,c.lng from users u left join"
                + " customers c on c.id=u.id where u.id=?",
            me());
    if (role().equals("RIDER")) {
      m.putAll(db.one("select capacity,active,reserved,online from riders where id=?", me()));
      var point = gps.current(me());
      m.put("location", point);
      m.put("online", point != null && Boolean.TRUE.equals(m.get("online")));
    }
    return m;
  }

  record Profile(
      @NotBlank @Size(max = 80) String name,
      @Size(max = 240) String address,
      @Valid Point location) {}

  @PutMapping("/me")
  @Transactional
  Map<String, Object> update(@Valid @RequestBody Profile p) {
    db.run("update users set name=? where id=?", p.name, me());
    if (p.location != null)
      db.run(
          "update customers set address=?,lat=?,lng=? where id=?",
          p.address,
          p.location.lat(),
          p.location.lng(),
          me());
    return profile();
  }

  @PostMapping("/eval/actors")
  @Transactional
  Map<String, Object> actors(@Valid @RequestBody Actors input) {
    require(eval, 404, "Evaluation disabled");
    var out = new LinkedHashMap<String, Object>();
    for (String role : List.of("RIDER", "RESTAURANT", "CUSTOMER")) {
      int n =
          role.equals("RIDER")
              ? input.riders
              : role.equals("CUSTOMER") ? input.customers : input.restaurants;
      var list = new ArrayList<Map<String, Object>>();
      for (int i = 0; i < n; i++) {
        var a =
            create(
                role + " " + i,
                UUID.randomUUID() + "@eval.invalid",
                "!",
                role,
                input.near,
                input.rider_capacity,
                false);
        var record = new HashMap<>(session(a));
        record.remove("name");
        record.remove("role");
        if (role.equals("RIDER")) record.put("capacity", input.rider_capacity);
        list.add(record);
      }
      out.put(role.toLowerCase(Locale.ROOT) + "s", list);
    }
    return out;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (demo) {
      require(password.length() >= 10, 500, "Configure DEMO_PASSWORD");
      db.run(
          "update users set password_hash=? where email='restaurant@demo.invalid' and"
              + " password_hash='!'",
          bcrypt.encode(password));
      for (String role : List.of("ADMIN", "CUSTOMER", "RIDER")) {
        String email = role.toLowerCase(Locale.ROOT) + "@demo.invalid";
        if (users.findByEmail(email).isEmpty())
          create(
              switch (role) {
                case "ADMIN" -> "Ops";
                case "CUSTOMER" -> "Ananya";
                default -> "Kabir";
              },
              email,
              bcrypt.encode(password),
              role,
              CITY,
              2,
              false);
      }
    }
  }

  @GetMapping("/config")
  Map<String, Object> config(@Value("${STRIPE_TEST_SECRET_KEY:}") String secret) {
    return Map.of("demo", demo, "payment_mode", secret.isBlank() ? "LOCAL_TEST" : "STRIPE_TEST");
  }

  @PostMapping("/auth/demo")
  Map<String, Object> demo(
      @RequestParam String role, @RequestParam(required = false) String kitchen) {
    if (demo && "RESTAURANT".equals(role) && kitchen != null && kitchen.matches("kitchen-[0-9]{2}"))
      return session(
          users.findById(kitchen).orElseThrow(() -> new Problem(404, "Kitchen unavailable")));
    require(demo, 404, "Demo disabled");
    require(
        List.of("ADMIN", "CUSTOMER", "RESTAURANT", "RIDER").contains(role), 400, "Unknown role");
    return session(
        users
            .findByEmail(role.toLowerCase(Locale.ROOT) + "@demo.invalid")
            .orElseThrow(() -> new Problem(404, "Account not found")));
  }
}
