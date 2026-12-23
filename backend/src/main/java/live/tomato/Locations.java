package live.tomato;

import static live.tomato.Problem.*;
import static live.tomato.Security.*;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/riders/{id}")
class Locations {
  final StringRedisTemplate redis;
  final Db db;

  Locations(StringRedisTemplate redis, Db db) {
    this.redis = redis;
    this.db = db;
  }

  record Ping(
      @JsonAlias("latitude") @NotNull @DecimalMin("-85") @DecimalMax("85") Double lat,
      @JsonAlias("longitude") @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
      @Size(max = 40) String timestamp) {}

  record Position(double lat, double lng, long timestamp) {}

  record Candidate(String id, double meters) {}

  static final String GEO = "tomato:riders", SEEN = "tomato:seen";
  static final DefaultRedisScript<Long> PING =
      new DefaultRedisScript<>(
          """
          local last=redis.call('zscore',KEYS[2],ARGV[1])
          if last and tonumber(last)>tonumber(ARGV[4]) then return -1 end
          redis.call('geoadd',KEYS[1],ARGV[3],ARGV[2],ARGV[1])
          redis.call('zadd',KEYS[2],ARGV[4],ARGV[1])
          redis.call('psetex',KEYS[3],ARGV[5],ARGV[2]..','..ARGV[3]..','..ARGV[4])
          if not last then return 1 end
          return 0
          """,
          Long.class);
  static final DefaultRedisScript<Long> REMOVE =
      new DefaultRedisScript<>(
          """
          if ARGV[2]=='auto' and redis.call('exists',KEYS[3])==1 then return 0 end
          redis.call('del',KEYS[3])
          redis.call('zrem',KEYS[1],ARGV[1])
          return redis.call('zrem',KEYS[2],ARGV[1])
          """,
          Long.class);

  List<String> keys(String id) {
    return List.of(GEO, SEEN, "gps:" + id);
  }

  Position current(String id) {
    if (id == null) return null;
    String raw = redis.opsForValue().get("gps:" + id);
    if (raw == null) return null;
    var a = raw.split(",");
    long t = Long.parseLong(a[2]);
    return System.currentTimeMillis() - t >= 60000
        ? null
        : new Position(Double.parseDouble(a[0]), Double.parseDouble(a[1]), t);
  }

  List<Candidate> nearby(double lat, double lng, double km) {
    var results =
        redis
            .opsForGeo()
            .radius(
                GEO,
                new Circle(
                    new org.springframework.data.geo.Point(lng, lat),
                    new Distance(km, Metrics.KILOMETERS)),
                RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                    .includeDistance()
                    .sortAscending());
    return results.getContent().stream()
        .map(
            x ->
                new Candidate(
                    x.getContent().getName(),
                    x.getDistance().in(Metrics.KILOMETERS).getValue() * 1000))
        .toList();
  }

  static long millis(String s, long now) {
    if (s == null) return now;
    try {
      if (s.matches("[0-9]{10,13}")) return Long.parseLong(s) * (s.length() == 10 ? 1000 : 1);
      return Instant.parse(s).toEpochMilli();
    } catch (IllegalArgumentException | DateTimeException | ArithmeticException e) {
      throw new Problem(400, "Use ISO-8601 or Unix timestamp");
    }
  }

  @PostMapping("/location")
  @Transactional
  Position ping(@PathVariable String id, @Valid @RequestBody Ping ping) {
    rider(id);
    long now = System.currentTimeMillis(), t = millis(ping.timestamp, now);
    require(t > now - 60000 && t <= now + 10000, 400, "Stale or future location");
    t = Math.min(now, t);
    long result =
        redis.execute(
            PING, keys(id), id, "" + ping.lat, "" + ping.lng, "" + t, "" + (60000 - (now - t)));
    require(result >= 0, 409, "Older than last location");
    // Keep only a periodic durable snapshot, never a growing table of pings.
    if (Boolean.TRUE.equals(
            redis.opsForValue().setIfAbsent("sample:" + id, "1", Duration.ofSeconds(30)))
        || result == 1) {
      db.run("update riders set online=true,last_seen=to_timestamp(?/1000.0) where id=?", t, id);
      db.run(
          "insert into rider_locations"
              + " values(?,st_setsrid(st_makepoint(?,?),4326)::geography,to_timestamp(?/1000.0)) on"
              + " conflict(rider_id) do update set"
              + " point=excluded.point,sampled_at=excluded.sampled_at where"
              + " rider_locations.sampled_at<=excluded.sampled_at",
          id,
          ping.lng,
          ping.lat,
          t);
    }
    return new Position(ping.lat, ping.lng, t);
  }

  @PostMapping("/offline")
  @Transactional
  Map<String, Boolean> offline(@PathVariable String id) {
    rider(id);
    db.run("update riders set online=false where id=?", id);
    redis.execute(REMOVE, keys(id), id, "manual");
    db.run(
        "update dispatch_events set due=clock_timestamp() where order_id in(select order_id from"
            + " rider_offers where state='OPEN' and rider_id=?)",
        id);
    return Map.of("online", false);
  }

  @Scheduled(fixedDelay = 1000)
  @Transactional
  public void sweep() {
    for (String id :
        redis.opsForZSet().rangeByScore(SEEN, 0, System.currentTimeMillis() - 60000, 0, 500)) {
      db.rows("select id from riders where id=? for update", id);
      if (redis.execute(REMOVE, keys(id), id, "auto") == 1)
        db.run("update riders set online=false where id=?", id);
    }
    // Recover persisted online flags after an empty Redis restart.
    db.run(
        "update riders set online=false where online and last_seen<now()-interval '100 seconds'");
  }
}
