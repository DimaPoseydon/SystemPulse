package io.systempulse.monitoring;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.config.Settings;
import io.systempulse.hardware.*;
import io.systempulse.notification.Notifier;
import io.systempulse.repository.Repository;
import io.systempulse.safety.Guard;
import io.systempulse.stress.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class MonitorTest {
  @TempDir Path home;

  @Test
  void timeoutIsolatedFromStalledInventoryWithLongInterval() throws Exception {
    var cfg = new Settings(Map.of("interval", "60"));
    var completed = new CompletableFuture<TestResult>();
    var blocked = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var errors = new CopyOnWriteArrayList<Throwable>();
    try (var db = new Repository(home.resolve("pulse.db"), errors::add);
        var engine = new StressEngine(completed::complete);
        var m =
            new Monitor(
                List.of(
                    f -> {
                      blocked.countDown();
                      release.await();
                    },
                    f -> {
                      f.source = "test";
                      f.add("gpu.load", "gpuLoad", "%", 22);
                    }),
                cfg,
                db,
                new Notifier(cfg, db, e -> {}),
                engine::sample,
                engine::running)) {
      m.start();
      assertTrue(blocked.await(2, TimeUnit.SECONDS));
      m.stressView(true);
      Thread.sleep(1100);
      long previous = m.latest().time();
      var s = m.forStart();
      assertTrue(s.time() > previous);
      assertTrue(s.value("ram.free") > 0);
      assertEquals(22, s.value("gpu.load"));
      var p = new TestPlan(TestPlan.Kind.CPU, 6, 40, 1, 16, 85, 80, 55, 1, 512, 2048, null);
      engine.start(p, s, true, Guard.missing(p, s));
      m.stressView(false);
      var result = completed.get(9, TimeUnit.SECONDS);
      assertEquals("passed", result.reason());
      assertTrue(engine.trace().samples().size() >= 5);
      assertEquals(1, release.getCount());
      assertTrue(errors.isEmpty(), errors.toString());
    } finally {
      release.countDown();
    }
  }

  @Test
  void expiredThermalReadingIsNeverRestamped() {
    Frame sensor = new Frame();
    sensor.temp("cpu.temp", "cpuTemp", 52);
    Frame ok = new Frame(), late = new Frame();
    Monitor.merge(ok, sensor, sensor.nanos + 1_000_000_000L);
    Monitor.merge(late, sensor, sensor.nanos + 4_100_000_000L);
    assertEquals(52, ok.snapshot().value("cpu.temp"));
    assertNull(late.snapshot().value("cpu.temp"));
  }
}
