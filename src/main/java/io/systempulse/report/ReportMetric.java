package io.systempulse.report;

import static io.systempulse.util.Text.*;

import java.util.Locale;

/** Localized labels at display time. Original keys remain stable in the database and JSON data. */
public record ReportMetric(String name, String unit) {
  public static ReportMetric of(String key) {
    return switch (key) {
      case "cpu.load" -> new ReportMetric(t("cpuLoad"), "%");
      case "gpu.load" -> new ReportMetric(t("gpuLoad"), "%");
      case "ram.load" -> new ReportMetric(t("ramLoad"), "%");
      case "disk.load" -> new ReportMetric(t("diskLoad"), "%");
      case "disk.busy" -> new ReportMetric(t("reportDiskBusy"), "%");
      case "cpu.temp" -> new ReportMetric(t("reportCpuTemp"), "°C");
      case "gpu.temp" -> new ReportMetric(t("reportGpuTemp"), "°C");
      case "disk.temp" -> new ReportMetric(t("diskTemp"), "°C");
      case "cpu.freq" -> new ReportMetric(t("cpuClock"), "MHz");
      case "gpu.freq" -> new ReportMetric(t("gpuClock"), "MHz");
      case "cpu.power" -> new ReportMetric(t("cpuPower"), "W");
      case "gpu.power" -> new ReportMetric(t("gpuPower"), "W");
      case "disk.read" -> new ReportMetric(t("diskReading"), "MiB/s");
      case "disk.write" -> new ReportMetric(t("diskWriting"), "MiB/s");
      case "test.batchesPerSecond" -> new ReportMetric(t("batchRate"), t("batchesPerSec"));
      default -> {
        if (key.startsWith("disk.mount.")) {
          String drive = key.substring("disk.mount.".length()).toUpperCase(Locale.ROOT);
          String suffix =
              drive.matches("[A-Z]") ? drive + ":" : drive.equals("TEMP") ? t("TEMP") : "";
          yield new ReportMetric((t("diskTemp") + " " + suffix).strip(), "°C");
        }
        if (key.endsWith(".temp")) yield new ReportMetric(t("temperature"), "°C");
        yield new ReportMetric(key.replace('.', ' '), "");
      }
    };
  }

  public String title() {
    return unit.isBlank() ? name : name + " (" + unit + ")";
  }
}
