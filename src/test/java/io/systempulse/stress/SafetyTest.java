package io.systempulse.stress;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.exception.UnsafeTestException;
import io.systempulse.hardware.Frame;
import io.systempulse.safety.Guard;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

class SafetyTest {
  private static TestPlan plan() {
    return new TestPlan(TestPlan.Kind.CPU, 30, 10, 1, 16, 80, 75, 55, 1, 512, 2048, null);
  }

  private static Snapshot sensor(double value, long when) {
    Frame frame = new Frame();
    frame.source = "test-only";
    frame.temp("cpu.temp", "cpuTemp", value);
    frame.add("ram.free", "available", "MiB", 4096);
    var s = frame.snapshot();
    return new Snapshot(when, s.readings(), s.facts(), s.processes());
  }

  @Test
  void missingHotAndStaleStart() {
    long n = System.currentTimeMillis();
    for (double temp : new double[] {0, Double.NaN, 75, 80, 150})
      assertThrows(UnsafeTestException.class, () -> Guard.check(plan(), sensor(temp, n), true, n));
    assertThrows(
        UnsafeTestException.class, () -> Guard.check(plan(), sensor(35, n - 4100), true, n));
    assertDoesNotThrow(() -> Guard.check(plan(), sensor(74, n), true, n));
  }

  @Test
  void resourcesAndDuration() {
    var f = new Frame();
    f.add("ram.free", "available", "MiB", 300);
    var e =
        assertThrows(
            UnsafeTestException.class, () -> Guard.check(plan(), f.snapshot(), true, f.time));
    assertEquals("noMemory", e.getMessage());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TestPlan(TestPlan.Kind.CPU, 7200, 75, 1, 20, 90, 75, 50, 5, 700, 2048, null)
                .validate());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TestPlan(TestPlan.Kind.DISK, 10, 75, 1, 20, 90, 75, 50, 5, 700, 2048, "../")
                .validate());
  }

  @Test
  void warningRequired() {
    try (var engine =
        new StressEngine(
            r -> fail("Unexpected start"), (p, i, n, a, heartbeat) -> fail("Unexpected worker"))) {
      assertThrows(
          IllegalStateException.class,
          () -> engine.start(plan(), sensor(40, System.currentTimeMillis()), false));
    }
  }

  @Test
  void overheatLossStopAndShutdown() throws Exception {
    for (String reason : List.of("heat", "lost", "manual", "closing")) {
      var finished = new CompletableFuture<TestResult>();
      var started = new CountDownLatch(1);
      var stopped = new CountDownLatch(1);
      try (var engine =
          new StressEngine(
              finished::complete,
              (p, i, n, a, heartbeat) -> {
                started.countDown();
                try {
                  Thread.sleep(10000);
                } finally {
                  stopped.countDown();
                }
              })) {
        long now = System.currentTimeMillis();
        engine.start(plan(), sensor(34, now), true);
        assertTrue(started.await(1, TimeUnit.SECONDS));
        if (reason.equals("manual")) engine.stop("manual");
        else if (reason.equals("closing")) engine.close();
        else {
          Thread.sleep(5);
          engine.sample(sensor(reason.equals("heat") ? 80 : 0, System.currentTimeMillis()));
        }
        assertEquals(reason, finished.get(1, TimeUnit.SECONDS).reason());
        assertTrue(stopped.await(1, TimeUnit.SECONDS));
        assertFalse(engine.running());
      }
    }
  }

  @Test
  void watchdogStopsWithoutPoller() throws Exception {
    var result = new CompletableFuture<TestResult>();
    try (var engine =
        new StressEngine(result::complete, (p, i, n, a, heartbeat) -> Thread.sleep(20000))) {
      engine.start(plan(), sensor(35, System.currentTimeMillis()), true);
      assertEquals("timeout", result.get(6, TimeUnit.SECONDS).reason());
    }
  }

  @Test
  void watchdogDetectsHungWorkerEvenWithFreshSamples() throws Exception {
    var result = new CompletableFuture<TestResult>();
    try (var engine =
        new StressEngine(result::complete, (p, i, n, a, heartbeat) -> Thread.sleep(15000))) {
      engine.start(plan(), sensor(35, System.currentTimeMillis()), true);
      for (int i = 0; i < 12 && !result.isDone(); i++) {
        Thread.sleep(400);
        engine.sample(sensor(35, System.currentTimeMillis()));
      }
      assertEquals("workerTimeout", result.get(1, TimeUnit.SECONDS).reason());
    }
  }

  @Test
  void workerFailureIsReported() throws Exception {
    var result = new CompletableFuture<TestResult>();
    try (var engine =
        new StressEngine(
            result::complete,
            (p, i, n, a, heartbeat) -> {
              throw new ArithmeticException("integrity");
            })) {
      engine.start(plan(), sensor(35, System.currentTimeMillis()), true);
      var report = result.get(1, TimeUnit.SECONDS);
      assertEquals("failed", report.reason());
      assertFalse(report.errors().isEmpty());
    }
  }

  @Test
  void explicitConsentIsScopedAndLostSensorStillStops() throws Exception {
    var result = new CompletableFuture<TestResult>();
    try (var engine = new StressEngine(result::complete)) {
      var absent = sensor(0, System.currentTimeMillis());
      assertThrows(UnsafeTestException.class, () -> engine.start(plan(), absent, true));
      assertThrows(
          UnsafeTestException.class, () -> engine.start(plan(), absent, true, Set.of("gpu.temp")));
      engine.start(plan(), absent, true, Guard.missing(plan(), absent));
      Thread.sleep(20);
      engine.sample(sensor(0, System.currentTimeMillis()));
      assertTrue(engine.running());
      Thread.sleep(20);
      engine.sample(sensor(45, System.currentTimeMillis()));
      assertTrue(engine.running());
      Thread.sleep(20);
      engine.sample(sensor(0, System.currentTimeMillis()));
      assertEquals("lost", result.get(1, TimeUnit.SECONDS).reason());
      assertEquals(4, engine.trace().samples().size());
      assertNull(engine.trace().samples().getFirst().values().get("cpu.temp"));
    }
  }

  @Test
  void consentDoesNotBypassHeatOrMemoryChecks() {
    var allowed = Set.of("cpu.temp");
    long n = System.currentTimeMillis();
    assertThrows(
        UnsafeTestException.class, () -> Guard.check(plan(), sensor(85, n), true, n, allowed));
    assertThrows(
        UnsafeTestException.class,
        () -> Guard.check(plan(), sensor(0, n - 5000), true, n, allowed));
    var f = new Frame();
    f.add("ram.free", "available", "MiB", 42);
    assertThrows(
        UnsafeTestException.class, () -> Guard.check(plan(), f.snapshot(), true, f.time, allowed));
  }

  @Test
  void cpuAndMemoryBatchesMakeProgress() throws Exception {
    for (var type :
        List.of(
            TestPlan.Kind.CPU,
            TestPlan.Kind.FPU,
            TestPlan.Kind.RAM,
            TestPlan.Kind.COMBINED,
            TestPlan.Kind.STABILITY)) {
      var p = new TestPlan(type, 5, 100, 1, 16, 85, 80, 55, 1, 512, 2048, null);
      var pulses = new java.util.concurrent.atomic.AtomicInteger();
      Workloads.run(
          p,
          0,
          System.nanoTime() - 3000000000L,
          () -> pulses.get() < 3,
          count -> pulses.incrementAndGet());
      assertEquals(3, pulses.get());
    }
  }

  @Test
  void gpuAndDiskCanUseBuiltInModeWithoutThermometers() {
    var absent = sensor(0, System.currentTimeMillis());
    for (var kind : List.of(TestPlan.Kind.GPU, TestPlan.Kind.DISK)) {
      var p = new TestPlan(kind, 60, 100, 1, 16, 85, 80, 55, 1, 512, 2048, "TEMP");
      assertEquals(2, Guard.missing(p, absent).size());
      assertDoesNotThrow(
          () -> Guard.check(p, absent, true, absent.time(), Guard.missing(p, absent)));
    }
  }
}
