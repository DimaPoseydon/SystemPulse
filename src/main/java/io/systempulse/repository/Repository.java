package io.systempulse.repository;

import com.google.gson.Gson;
import io.systempulse.database.Database;
import io.systempulse.dto.Snapshot;
import io.systempulse.model.*;
import io.systempulse.monitoring.History.Point;
import io.systempulse.stress.TestResult;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class Repository implements AutoCloseable {
  private static final Gson JSON = new Gson();
  private final ExecutorService queue =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(128),
          Thread.ofPlatform().daemon().name("sqlite").factory());
  private final Connection c;
  private final long session;
  private final Map<String, Long> ids = new HashMap<>();
  private final Map<String, String> sources = new HashMap<>();
  private final Consumer<Throwable> errors;
  private long registered, cleaned;

  public record Event(long time, String level, String message) {}

  private interface Query<T> {
    T run() throws Exception;
  }

  public Repository(Path file, Consumer<Throwable> errors) throws Exception {
    this.errors = errors;
    c = Database.open(file);
    session =
        insert(
            "INSERT INTO monitoring_sessions(started) VALUES (?) RETURNING id",
            System.currentTimeMillis());
  }

  private <T> CompletableFuture<T> submit(Query<T> task) {
    var result = new CompletableFuture<T>();
    try {
      queue.execute(
          () -> {
            try {
              result.complete(task.run());
            } catch (Exception e) {
              result.completeExceptionally(e);
              errors.accept(e);
            }
          });
    } catch (RejectedExecutionException e) {
      result.completeExceptionally(e);
      errors.accept(e);
    }
    return result;
  }

  private PreparedStatement prepare(String sql, Object... args) throws SQLException {
    var p = c.prepareStatement(sql);
    try {
      for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
      return p;
    } catch (SQLException e) {
      p.close();
      throw e;
    }
  }

  private long insert(String sql, Object... args) throws SQLException {
    try (var p = prepare(sql, args);
        var r = p.executeQuery()) {
      return r.getLong(1);
    }
  }

  private void update(String sql, Object... args) throws SQLException {
    try (var p = prepare(sql, args)) {
      p.executeUpdate();
    }
  }

  public CompletableFuture<Map<String, String>> settings() {
    return submit(
        () -> {
          Map<String, String> result = new HashMap<>();
          try (var p = prepare("SELECT key,value FROM settings");
              var r = p.executeQuery()) {
            while (r.next()) result.put(r.getString(1), r.getString(2));
          }
          return result;
        });
  }

  public CompletableFuture<Void> save(Map<String, String> data) {
    return submit(
        () -> {
          Database.transaction(
              c,
              () -> {
                update("DELETE FROM settings");
                try (var p = prepare("INSERT INTO settings VALUES(?,?)")) {
                  for (var entry : data.entrySet()) {
                    p.setString(1, entry.getKey());
                    p.setString(2, entry.getValue());
                    p.addBatch();
                  }
                  p.executeBatch();
                }
              });
          return null;
        });
  }

  private void register(Snapshot s) throws SQLException {
    Map<String, List<Fact>> groups = s.facts().stream().collect(Collectors.groupingBy(Fact::group));
    for (var m : s.readings().values()) groups.putIfAbsent(m.group(), List.of());
    for (var e : groups.entrySet())
      update(
          "INSERT INTO hardware_components VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET"
              + " detail=excluded.detail,updated=excluded.updated",
          e.getKey(),
          JSON.toJson(e.getValue()),
          s.time());
    registered = s.time();
  }

  public CompletableFuture<Void> record(Snapshot s, int days) {
    return submit(
        () -> {
          try {
            Database.transaction(
                c,
                () -> {
                  if (registered == 0
                      || s.time() - registered > 120000
                      || s.readings().values().stream().anyMatch(m -> !ids.containsKey(m.id())))
                    register(s);
                  try (var p = prepare("INSERT OR REPLACE INTO sensor_readings VALUES(?,?,?,?)")) {
                    for (Reading m : s.readings().values()) {
                      if (!m.source().equals(sources.get(m.id()))) {
                        long id =
                            insert(
                                "INSERT INTO sensors(code,component,label,unit,source)"
                                    + " VALUES(?,?,?,?,?) ON CONFLICT(code) DO UPDATE SET"
                                    + " source=excluded.source,label=excluded.label,unit=excluded.unit"
                                    + " RETURNING id",
                                m.id(),
                                m.group(),
                                m.label(),
                                m.unit(),
                                m.source());
                        ids.put(m.id(), id);
                        sources.put(m.id(), m.source());
                      }
                      if (m.value() == null) continue;
                      p.setLong(1, ids.get(m.id()));
                      p.setLong(2, s.time());
                      p.setDouble(3, m.value());
                      p.setLong(4, session);
                      p.addBatch();
                    }
                    p.executeBatch();
                  }
                });
          } catch (Exception e) {
            ids.clear();
            sources.clear();
            registered = 0;
            throw e;
          }
          if (cleaned == 0 || s.time() - cleaned >= 3600000) {
            purge(s.time() - days * 86400000L);
            cleaned = s.time();
          }
          return null;
        });
  }

  private void purge(long before) throws SQLException {
    Database.transaction(
        c,
        () -> {
          update("DELETE FROM sensor_readings WHERE recorded<?", before);
          update(
              "DELETE FROM monitoring_sessions WHERE id<>? AND started<? AND NOT EXISTS (SELECT 1"
                  + " FROM sensor_readings WHERE session=monitoring_sessions.id)",
              session,
              before);
          update("DELETE FROM event_logs WHERE created<?", before);
          update("DELETE FROM alerts WHERE created<?", before);
          update("DELETE FROM stress_tests WHERE finished<?", before);
        });
  }

  public CompletableFuture<Void> cleanup(int days) {
    return submit(
        () -> {
          purge(System.currentTimeMillis() - Math.max(1, days) * 86400000L);
          return null;
        });
  }

  public CompletableFuture<List<Reading>> catalog() {
    return submit(
        () -> {
          List<Reading> items = new ArrayList<>();
          try (var p = prepare("SELECT code,label,unit,source FROM sensors ORDER BY id");
              var r = p.executeQuery()) {
            while (r.next())
              items.add(
                  new Reading(
                      r.getString(1), r.getString(2), r.getString(3), null, r.getString(4), null));
          }
          return items;
        });
  }

  public CompletableFuture<List<Point>> trace(String code, long start, long end) {
    return submit(
        () -> {
          long bucket = Math.max(1, (end - start) / 1500);
          List<Point> points = new ArrayList<>();
          try (var p =
                  prepare(
                      "SELECT max(recorded),avg(value) FROM sensor_readings WHERE sensor=(SELECT id"
                          + " FROM sensors WHERE code=?) AND recorded BETWEEN ? AND ? GROUP BY"
                          + " recorded/? ORDER BY 1",
                      code,
                      start,
                      end,
                      bucket);
              var r = p.executeQuery()) {
            while (r.next()) points.add(new Point(r.getLong(1), r.getDouble(2)));
          }
          return points;
        });
  }

  public CompletableFuture<Void> event(Event e, boolean alert) {
    return submit(
        () -> {
          update(
              "INSERT INTO event_logs(created,level,message) VALUES(?,?,?)",
              e.time,
              e.level,
              e.message);
          if (alert)
            update(
                "INSERT INTO alerts(created,level,message) VALUES(?,?,?)",
                e.time,
                e.level,
                e.message);
          return null;
        });
  }

  public CompletableFuture<List<Event>> events(boolean alerts) {
    return submit(
        () -> {
          List<Event> list = new ArrayList<>();
          try (var p =
                  prepare(
                      alerts
                          ? "SELECT created,level,message FROM alerts ORDER BY id DESC LIMIT 300"
                          : "SELECT created,level,message FROM event_logs ORDER BY id DESC LIMIT"
                              + " 300");
              var r = p.executeQuery()) {
            while (r.next()) list.add(new Event(r.getLong(1), r.getString(2), r.getString(3)));
          }
          return list;
        });
  }

  public CompletableFuture<Void> result(TestResult result) {
    return submit(
        () -> {
          Database.transaction(
              c,
              () -> {
                long id =
                    insert(
                        "INSERT INTO stress_tests(kind,started,finished,reason) VALUES(?,?,?,?)"
                            + " RETURNING id",
                        result.plan().kind().name(),
                        result.start(),
                        result.finish(),
                        result.reason());
                update("INSERT INTO stress_test_results VALUES(?,?)", id, JSON.toJson(result));
              });
          return null;
        });
  }

  public record TestEntry(long id, long time, String kind, String reason) {}

  public CompletableFuture<List<TestEntry>> tests() {
    return submit(
        () -> {
          List<TestEntry> entries = new ArrayList<>();
          try (var p =
                  prepare(
                      "SELECT id,started,kind,reason FROM stress_tests ORDER BY id DESC LIMIT 250");
              var r = p.executeQuery()) {
            while (r.next())
              entries.add(
                  new TestEntry(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4)));
          }
          return entries;
        });
  }

  public CompletableFuture<TestResult> result(long id) {
    return submit(
        () -> {
          try (var p = prepare("SELECT report FROM stress_test_results WHERE test=?", id);
              var r = p.executeQuery()) {
            if (!r.next()) throw new SQLException("Expired report");
            return JSON.fromJson(r.getString(1), TestResult.class);
          }
        });
  }

  public CompletableFuture<Void> backup(Path path) {
    return submit(
        () -> {
          if (Files.exists(path)) throw new FileAlreadyExistsException(path.toString());
          update("VACUUM INTO ?", path.toAbsolutePath().toString());
          return null;
        });
  }

  @Override
  public void close() {
    submit(
        () -> {
          try (c) {
            update(
                "UPDATE monitoring_sessions SET finished=? WHERE id=?",
                System.currentTimeMillis(),
                session);
          }
          return null;
        });
    queue.shutdown();
    try {
      if (!queue.awaitTermination(15, TimeUnit.SECONDS)) queue.shutdownNow();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      queue.shutdownNow();
    }
  }
}
