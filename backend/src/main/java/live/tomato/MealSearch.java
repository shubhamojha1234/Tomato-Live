package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/meal")
class MealSearch {
  final Db db;
  final Catalog cart;
  final Benefits pricing;

  MealSearch(Db db, Catalog cart, Benefits pricing) {
    this.db = db;
    this.cart = cart;
    this.pricing = pricing;
  }

  record Request(
      @NotBlank @Size(max = 300) String text,
      boolean veg,
      boolean healthy,
      @Size(max = 240) String area,
      @Size(max = 64) String restaurant_id,
      @Valid Point near,
      boolean non_veg,
      @Min(1) @Max(50) Integer quantity,
      @Positive BigDecimal budget,
      @Size(max = 10) List<@NotBlank @Size(max = 45) String> exclude,
      boolean acharya) {}

  record Pick(
      String restaurant_id,
      String restaurant,
      String id,
      String name,
      BigDecimal price,
      int quantity,
      BigDecimal total,
      double score,
      String address,
      String image,
      Boolean veg,
      Double distance_km) {}

  // Rank menu matches locally using inverse document frequency, with extra weight for dish names.
  static Set<String> words(String input) {
    var set = new HashSet<String>();
    for (var word : input.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
      if (word.length() < 2
          || "i a an the want for please get order me find with and or dinner meal food lunch veg vegetarian something under less than rupees rs inr one two three four of my to show some"
              .contains(" " + word + " ")) continue;
      set.add(word.replaceFirst("s$", ""));
    }
    return set;
  }

  @PostMapping("/suggest")
  List<Pick> suggest(@Valid @RequestBody Request req) {
    allow("CUSTOMER");
    var text = req.text.toLowerCase(Locale.ROOT);
    var terms = words(text);
    boolean veg =
        req.veg
            || Pattern.compile("\\bveg(etarian)?\\b")
                .matcher(text.replace("non-veg", "").replace("non veg", ""))
                .find();
    var matcher =
        Pattern.compile("(?:under|below|less than|₹|rs)\\s*₹?\\s*(\\d{1,8})").matcher(text);
    int budget = matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    int count = 1;
    var number = Pattern.compile("\\b(one|two|three|four|[1-9])\\b").matcher(text);
    if (number.find()) {
      int n = List.of("one", "two", "three", "four").indexOf(number.group());
      count = n < 0 ? Integer.parseInt(number.group()) : n + 1;
    }
    if (req.quantity != null) count = req.quantity;
    var rows =
        db.rows(
            "select i.*,r.id restaurant_id,r.cuisine,u.name restaurant,a.address,a.lat,a.lng from"
                + " menu_listings i join menu_categories c on c.id=i.category_id join restaurants r"
                + " on r.id=c.restaurant_id join users u on u.id=r.id join restaurant_addresses a"
                + " on a.restaurant_id=r.id where r.listed and taking_orders(r) and i.available and"
                + " not i.deleted and (not ? or i.veg) and (not ? or (i.calories<=500 and"
                + " i.protein_g>=15)) and (i.remaining is null or i.remaining>=?)",
            veg,
            req.healthy,
            count);
    var docs = new ArrayList<Set<String>>();
    var freq = new HashMap<String, Integer>();
    for (var r : rows) {
      var tokens = words(r.get("name") + " " + r.get("description") + " " + r.get("cuisine"));
      docs.add(tokens);
      for (var t : tokens) freq.merge(t, 1, Integer::sum);
    }
    var picks = new ArrayList<Pick>();
    for (int i = 0; i < rows.size(); i++) {
      var r = rows.get(i);
      if (req.restaurant_id != null && !req.restaurant_id.equals(r.get("restaurant_id"))) continue;
      if (req.non_veg && !Boolean.FALSE.equals(r.get("veg"))) continue;
      String address = (String) r.get("address");
      if (req.area != null
          && !address.toLowerCase(Locale.ROOT).contains(req.area.strip().toLowerCase(Locale.ROOT)))
        continue;
      Double distance =
          req.near == null
              ? null
              : OrderTools.km(
                  req.near.lat(), req.near.lng(), (double) r.get("lat"), (double) r.get("lng"));
      if (distance != null && distance > 5) continue;
      if (req.acharya) {
        distance =
            OrderTools.km(
                StorefrontCollections.LATITUDE,
                StorefrontCollections.LONGITUDE,
                (double) r.get("lat"),
                (double) r.get("lng"));
        if (distance * 1000 > StorefrontCollections.RADIUS_METRES) continue;
      }
      // Negative terms apply before ranking and limiting. Menu descriptions are not allergy
      // guarantees.
      if (req.exclude != null) {
        String listing =
            (r.get("name") + " " + Objects.toString(r.get("description"), ""))
                .toLowerCase(Locale.ROOT);
        if (req.exclude.stream()
            .anyMatch(term -> listing.contains(term.strip().toLowerCase(Locale.ROOT)))) continue;
      }
      var name = words((String) r.get("name"));
      double score = 0;
      for (var term : terms)
        if (docs.get(i).contains(term))
          score +=
              (name.contains(term) ? 3 : 1) * (1 + Math.log((rows.size() + 1.0) / freq.get(term)));
      if (!terms.isEmpty() && score == 0) continue;
      var unit = (BigDecimal) r.get("price");
      var cost =
          pricing.price(
              (String) r.get("restaurant_id"),
              unit.multiply(BigDecimal.valueOf(count)),
              false,
              null);
      if (cost.total().compareTo(req.budget == null ? BigDecimal.valueOf(budget) : req.budget) < 0)
        picks.add(
            new Pick(
                (String) r.get("restaurant_id"),
                (String) r.get("restaurant"),
                (String) r.get("id"),
                (String) r.get("name"),
                unit,
                count,
                cost.total(),
                score,
                address,
                (String) r.get("image"),
                (Boolean) r.get("veg"),
                distance));
    }
    return picks.stream()
        .sorted(
            Comparator.comparingDouble(Pick::score)
                .reversed()
                .thenComparingDouble(p -> p.distance_km() == null ? 0 : p.distance_km())
                .thenComparing(Pick::total)
                .thenComparing(Pick::id))
        .limit(6)
        .toList();
  }

  record Prepare(
      @NotBlank String restaurant_id,
      @NotEmpty @Size(max = 20) @Valid List<Orders.Line> items,
      @NotNull BigDecimal total,
      boolean replace) {}

  @PostMapping("/prepare")
  @Transactional
  List<?> prepareMeal(@RequestBody @Valid Prepare input) {
    allow("CUSTOMER");
    db.serialize("cart:" + me());
    require(input.replace || cart.cart().isEmpty(), 409, "Confirm replacing your existing cart");
    require(
        db.count(
                "select count(*) from restaurants r where r.id=? and taking_orders(r)",
                input.restaurant_id)
            == 1,
        409,
        "Restaurant closed");
    var q =
        pricing.estimate(
            new Benefits.Quote(
                input.restaurant_id,
                input.items,
                false,
                new Benefits.Use(null, false, false, null)));
    require(q.total().compareTo(input.total) == 0, 409, "Prices changed. Review again");
    var seen = new HashSet<String>();
    for (var i : input.items) {
      require(seen.add(i.item_id()), 400, "Duplicate dish");
      db.one(
          "select id from menu_listings where id=? and (remaining is null or remaining>=?)",
          i.item_id(),
          i.quantity());
      cart.editCart(new Catalog.CartItem(i.item_id(), i.quantity(), seen.size() == 1));
    }
    return cart.cart();
  }
}
