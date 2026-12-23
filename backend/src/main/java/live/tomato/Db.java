package live.tomato;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class Db {
  private final JdbcTemplate jdbc;

  Db(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  List<Map<String, Object>> rows(String sql, Object... args) {
    return jdbc.queryForList(sql, args);
  }

  Map<String, Object> one(String sql, Object... args) {
    var rows = rows(sql, args);
    if (rows.isEmpty()) throw new Problem(404, "Record not found");
    return rows.getFirst();
  }

  int run(String sql, Object... args) {
    return jdbc.update(sql, args);
  }

  String str(String sql, Object... args) {
    return jdbc.queryForObject(sql, String.class, args);
  }

  int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  void serialize(String key) {
    rows("select pg_advisory_xact_lock(hashtextextended(?,0))", key);
  }
}
