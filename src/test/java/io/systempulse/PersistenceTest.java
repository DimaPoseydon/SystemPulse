package io.systempulse;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.config.Settings;
import io.systempulse.database.Database;
import io.systempulse.dto.Snapshot;
import io.systempulse.hardware.*;
import io.systempulse.model.*;
import io.systempulse.monitoring.Monitor;
import io.systempulse.notification.Notifier;
import io.systempulse.report.Export;
import io.systempulse.repository.Repository;
import io.systempulse.stress.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class PersistenceTest {
  @TempDir Path temp;
  final List<Throwable> errors = new CopyOnWriteArrayList<>();

  private Snapshot shot(long when) {
    Frame f = new Frame();
    f.add("cpu.load", "cpuLoad", "%", 26.2);
    f.fact("cpu", "cpuModel", "=2+2<script>");
    var s = f.snapshot();
    return new Snapshot(when, s.readings(), s.facts(), List.of());
  }

  private TestResult test() {
    long n = System.currentTimeMillis();
    return new TestResult(
        new TestPlan(TestPlan.Kind.CPU, 10, 10, 1, 16, 75, 70, 50, 1, 512, 2048, null),
        n - 10000,
        n,
        "manual",
        List.of("Ошибка измерений"),
        shot(n).facts(),
        List.of(
            new TestResult.Sample(n - 10000, Map.of("cpu.temp", 40d)),
            new TestResult.Sample(n, Map.of("cpu.temp", 60d))),
        Map.of("cpu.temp", new TestResult.Summary(40, 50, 60)));
  }

  @Test
  void migrationsTransactionsReadbackBackupAndRetention() throws Exception {
    Path db = temp.resolve("pulse.db");
    long n = System.currentTimeMillis();
    Path backup = temp.resolve("copy.db");
    try (Repository r = new Repository(db, errors::add)) {
      r.record(shot(n - 864000000), 30).get();
      r.record(shot(n), 30).get();
      r.save(Map.of("theme", "dark", "key", "' OR 1=1")).get();
      assertEquals(2, r.trace("cpu.load", 0, n).get().size());
      r.cleanup(7).get();
      assertEquals(1, r.trace("cpu.load", 0, n).get().size());
      assertEquals(26.2, r.trace("cpu.load", n - 500, n + 1).get().getFirst().value());
      var result = test();
      r.result(result).get();
      assertEquals(result, r.result(r.tests().get().getFirst().id()).get());
      r.backup(backup).get();
    }
    for (Path path : List.of(db, backup)) {
      try (Repository repo = new Repository(path, errors::add)) {
        assertEquals("dark", repo.settings().get().get("theme"));
        assertFalse(repo.catalog().get().isEmpty());
      }
      try (var c = Database.open(path);
          var s = c.createStatement()) {
        assertEquals(2, s.executeQuery("SELECT max(version) FROM schema_version").getInt(1));
        assertEquals("ok", s.executeQuery("PRAGMA integrity_check").getString(1));
        assertEquals("wal", s.executeQuery("PRAGMA journal_mode").getString(1));
        assertThrows(
            java.sql.SQLException.class,
            () ->
                Database.transaction(
                    c,
                    () -> {
                      s.execute("DELETE FROM settings");
                      throw new java.sql.SQLException("rollback");
                    }));
        assertEquals(2, s.executeQuery("SELECT count(*) FROM settings").getInt(1));
      }
    }
    assertTrue(errors.isEmpty(), errors.toString());
  }

  @Test
  void alertsDeduplicatedAndPollerTerminates() throws Exception {
    try (Repository repo = new Repository(temp.resolve("pulse.db"), errors::add)) {
      var cfg = new Settings(Map.of("interval", "1", "highCpu", "20"));
      var n = new AtomicInteger();
      var notifier = new Notifier(cfg, repo, e -> n.incrementAndGet());
      notifier.evaluate(shot(20));
      notifier.evaluate(shot(21));
      assertEquals(1, n.get(), "An unsupported sensor is not a sensor loss");
      var detected = new Frame();
      detected.temp("cpu.temp", "cpuTemp", 43);
      notifier.evaluate(detected.snapshot());
      notifier.evaluate(shot(22));
      notifier.evaluate(shot(23));
      assertEquals(2, n.get());
      assertEquals(2, repo.events(true).get().size());
      var latch = new CountDownLatch(2);
      Monitor m =
          new Monitor(
              List.of(f -> f.add("ram.load", "ramLoad", "%", 40)),
              cfg,
              repo,
              notifier,
              s -> latch.countDown(),
              () -> false);
      try (m) {
        m.start();
        assertTrue(latch.await(4, TimeUnit.SECONDS));
      }
      assertTrue(m.stopped());
      assertTrue(errors.isEmpty(), errors.toString());
    }
  }

  @Test
  void exportsOpenAndEscapeUntrustedFields() throws Exception {
    int i = 0;
    for (var report :
        List.of(Export.system(shot(System.currentTimeMillis())), Export.test(test()))) {
      for (var fmt : Export.Format.values()) {
        var file = temp.resolve((++i) + "." + fmt);
        report.write(file, fmt);
        assertTrue(Files.size(file) > 80);
        switch (fmt) {
          case PDF -> {
            try (var doc = Loader.loadPDF(file.toFile())) {
              String text = new PDFTextStripper().getText(doc);
              assertTrue(text.contains("SystemPulse"));
              assertTrue(text.contains("процессора"));
              if (i > 4) assertTrue(text.contains("Ошибка измерений"));
            }
          }
          case HTML -> {
            String html = Files.readString(file);
            assertFalse(html.contains("<script>"));
            if (i > 4) {
              assertTrue(html.contains("<svg"));
              assertTrue(html.contains(io.systempulse.util.Text.t("verdictIncomplete")));
            }
          }
          case CSV -> assertTrue(Files.readString(file).contains("'=2+2"));
          case JSON ->
              assertTrue(
                  com.google.gson.JsonParser.parseString(Files.readString(file)).isJsonObject());
        }
      }
    }
  }
}
