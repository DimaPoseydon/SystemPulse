package io.systempulse.database;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.Objects;

public final class Database {
  private Database() {}

  public static Connection open(Path file) throws Exception {
    Files.createDirectories(file.toAbsolutePath().getParent());
    Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
    try (var s = c.createStatement()) {
      s.execute("PRAGMA busy_timeout=4000");
      s.execute("PRAGMA foreign_keys=ON");
      s.execute("PRAGMA journal_mode=WAL");
      s.execute("PRAGMA synchronous=NORMAL");
      s.execute("CREATE TABLE IF NOT EXISTS schema_version(version INTEGER PRIMARY KEY)");
      int v;
      try (ResultSet r = s.executeQuery("SELECT coalesce(max(version),0) FROM schema_version")) {
        v = r.getInt(1);
      }
      if (v > 2) throw new SQLException("Database requires a newer SystemPulse");
      while (v < 2) {
        int next = ++v;
        try (var in =
            Objects.requireNonNull(Database.class.getResourceAsStream("/db/" + next + ".sql"))) {
          String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
          transaction(
              c,
              () -> {
                for (String item : sql.split(";")) if (!item.isBlank()) s.execute(item);
                try (var p = c.prepareStatement("INSERT INTO schema_version VALUES(?)")) {
                  p.setInt(1, next);
                  p.executeUpdate();
                }
              });
        }
      }
      return c;
    } catch (Exception e) {
      c.close();
      throw e;
    }
  }

  public interface Work {
    void run() throws SQLException;
  }

  public static void transaction(Connection c, Work work) throws SQLException {
    c.setAutoCommit(false);
    try {
      work.run();
      c.commit();
    } catch (SQLException | RuntimeException ex) {
      c.rollback();
      throw ex;
    } finally {
      c.setAutoCommit(true);
    }
  }
}
