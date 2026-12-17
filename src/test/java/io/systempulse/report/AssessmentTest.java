package io.systempulse.report;

import static io.systempulse.report.Assessment.Level.*;
import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.stress.*;
import io.systempulse.stress.TestPlan.Kind;
import io.systempulse.stress.TestResult.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AssessmentTest {
  private TestResult run(Kind kind, String reason, Map<String, Double> values, String... errors) {
    var p =
        new TestPlan(
            kind, 60, 90, 1, 128, 85, 80, 55, 60, 512, 2048, kind == Kind.DISK ? "D" : null);
    Map<String, Summary> temperatures = new HashMap<>();
    values.forEach((key, value) -> temperatures.put(key, new Summary(30, 40, value)));
    return new TestResult(
        p,
        1,
        60_001,
        reason,
        List.of(errors),
        List.of(),
        List.of(new Sample(1, values), new Sample(59_000, values)),
        temperatures);
  }

  @Test
  void completedHealthyRunOnlyUsesApplicableLimits() {
    var cpu = run(Kind.CPU, "passed", Map.of("cpu.temp", 79d, "gpu.temp", 88d));
    assertEquals(OK, Assessment.of(cpu).level());
    assertTrue(Assessment.of(cpu).evidence().contains("79 / 85 °C"));
    assertEquals(
        OK,
        Assessment.of(run(Kind.DISK, "passed", Map.of("cpu.temp", 70d, "disk.mount.D", 49d)))
            .level());
  }

  @Test
  void usesWorstPeakEvenWithSparseLogging() {
    var r = run(Kind.GPU, "passed", Map.of("cpu.temp", 41d, "gpu.temp", 55d));
    r.temperatures().put("gpu.temp", new Summary(30, 50, 75));
    assertEquals(CAUTION, Assessment.of(r).level());
    r.temperatures().put("gpu.temp", new Summary(30, 50, 80));
    assertEquals(FAILED, Assessment.of(r).level());
  }

  @Test
  void missingOrPartialTemperatureNeverGivesAllClear() {
    var r = run(Kind.GPU, "passed", Map.of("cpu.temp", 41d));
    assertEquals(CAUTION, Assessment.of(r).level());
    r.temperatures().put("gpu.temp", new Summary(30, 40, 60));
    assertEquals(CAUTION, Assessment.of(r).level());
    assertEquals(CAUTION, Assessment.of(run(Kind.RAM, "passed", Map.of())).level());
  }

  @Test
  void abortAndLostSensorsDoNotImplyFault() {
    for (String reason :
        List.of(
            "manual",
            "timeout",
            "workerTimeout",
            "lost",
            "noMemory",
            "closing",
            "gpuUnavailable",
            "failed"))
      assertEquals(
          INCOMPLETE, Assessment.of(run(Kind.CPU, reason, Map.of("cpu.temp", 50d))).level());
  }

  @Test
  void incorrectResultsAndHardwareWarningsAreFailures() {
    assertEquals(FAILED, Assessment.of(run(Kind.CPU, "heat", Map.of("cpu.temp", 86d))).level());
    assertEquals(
        FAILED,
        Assessment.of(
                run(Kind.RAM, "failed", Map.of(), "ArithmeticException RAM mismatch at block 1"))
            .level());
    assertEquals(FAILED, Assessment.of(run(Kind.DISK, "smartWarning", Map.of())).level());
  }
}
