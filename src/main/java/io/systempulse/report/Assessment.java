package io.systempulse.report;

import static io.systempulse.util.Text.*;

import io.systempulse.safety.Guard;
import io.systempulse.stress.TestResult;
import java.util.*;

/** A verdict about one run. Never infer a component failure from missing telemetry. */
public record Assessment(Level level, String headline, String explanation, String evidence) {
  public enum Level {
    OK,
    CAUTION,
    FAILED,
    INCOMPLETE
  }

  public static Assessment of(TestResult result) {
    var plan = result.plan();
    var reason = result.reason();
    var missing = new ArrayList<String>();
    var peaks = new ArrayList<String>();
    boolean hot = false, warm = false;
    for (String id : Guard.requiredSensors(plan)) {
      String device = id.startsWith("cpu.") ? "CPU" : id.startsWith("gpu.") ? "GPU" : t("drive");
      int limit =
          id.startsWith("cpu.")
              ? plan.cpuLimit()
              : id.startsWith("gpu.") ? plan.gpuLimit() : plan.diskLimit();
      var summary = result.temperatures().get(id);
      // The summary covers all safety samples, even if the export interval is longer.
      if (summary == null
          || !valid(summary.max())
          || !valid(summary.min())
          || result.samples().isEmpty()
          || result.samples().stream().anyMatch(s -> !valid(s.values().get(id))))
        missing.add(device);
      if (summary != null && valid(summary.max())) {
        peaks.add(device + "  " + num(summary.max()) + " / " + limit + " °C");
        hot |= summary.max() >= limit;
        warm |= summary.max() >= limit - 5;
      }
    }
    List<String> facts = new ArrayList<>();
    if (!peaks.isEmpty()) facts.add(t("peakLimit") + "   " + String.join("   ·   ", peaks));
    if (!missing.isEmpty()) facts.add(t("limitedTemp") + "  " + String.join(", ", missing));
    String evidence = String.join("    ·    ", facts);
    boolean mismatch =
        result.errors().stream().anyMatch(x -> x.toLowerCase(Locale.ROOT).contains("mismatch"));
    if (reason.equals("heat") || reason.equals("tooHot") || hot)
      return new Assessment(Level.FAILED, t("verdictHot"), t("checkCooling"), evidence);
    if (reason.equals("smartWarning"))
      return new Assessment(Level.FAILED, t("verdictDisk"), t("checkDisk"), evidence);
    if (mismatch) return new Assessment(Level.FAILED, t("verdictError"), t("checkMath"), evidence);
    if (!reason.equals("passed")) {
      String advice =
          switch (reason) {
            case "manual", "closing" -> "retryFull";
            case "timeout", "lost", "noCpu", "noGpuTemp", "noDiskTemp" -> "retrySensors";
            case "workerTimeout" -> "retryWorker";
            case "noMemory", "lowSpace" -> "retryResources";
            case "gpuUnavailable" -> "retryGpu";
            default -> "checkLogs";
          };
      return new Assessment(
          Level.INCOMPLETE, t("verdictIncomplete"), t(reason) + " · " + t(advice), evidence);
    }
    if (!result.errors().isEmpty())
      return new Assessment(Level.FAILED, t("verdictError"), t("checkLogs"), evidence);
    if (result.samples().size() < 2
        || result.samples().getLast().time() <= result.samples().getFirst().time())
      return new Assessment(
          Level.INCOMPLETE, t("verdictIncomplete"), t("notEnoughReadings"), evidence);
    if (warm) return new Assessment(Level.CAUTION, t("verdictWarm"), t("nearLimit"), evidence);
    if (!missing.isEmpty())
      return new Assessment(Level.CAUTION, t("verdictLimited"), t("limitedAdvice"), evidence);
    return new Assessment(Level.OK, t("verdictOK"), t("okAdvice"), evidence);
  }

  private static boolean valid(Double value) {
    return value != null && Double.isFinite(value) && value > 0 && value < 150;
  }
}
