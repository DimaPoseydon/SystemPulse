package io.systempulse.report;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.stress.*;
import io.systempulse.stress.TestResult.*;
import io.systempulse.util.Text;
import java.nio.file.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ReportMetricTest {
  // A sparse, previously recorded run. Summary values also include the intervening readings.
  public static TestResult example() {
    var p = new TestPlan(TestPlan.Kind.CPU, 60, 85, 1, 16, 85, 80, 55, 1, 512, 2048, null);
    long end = System.currentTimeMillis(), start = end - 60000;
    return new TestResult(
        p,
        start,
        end,
        "passed",
        List.of(),
        List.of(),
        List.of(
            new Sample(
                start,
                Map.of(
                    "cpu.temp",
                    54.9,
                    "gpu.temp",
                    52d,
                    "test.batchesPerSecond",
                    400d,
                    "disk.busy",
                    22d)),
            new Sample(
                end,
                Map.of(
                    "cpu.temp",
                    69.9,
                    "gpu.temp",
                    54d,
                    "test.batchesPerSecond",
                    405d,
                    "disk.busy",
                    30d))),
        Map.of("cpu.temp", new Summary(54.9, 67.8, 69.9), "gpu.temp", new Summary(52, 52.4, 54)));
  }

  @Test
  void unitsAndDiskNames() {
    assertEquals("°C", ReportMetric.of("cpu.temp").unit());
    assertEquals("°C", ReportMetric.of("gpu.temp").unit());
    assertEquals("%", ReportMetric.of("disk.busy").unit());
    assertTrue(ReportMetric.of("disk.mount.d").name().endsWith("D:"));
    assertEquals(Text.t("batchesPerSec"), ReportMetric.of("test.batchesPerSecond").unit());
    assertNotEquals("°C", ReportMetric.of("test.batchesPerSecond").unit());
  }

  @Test
  void friendlyReportsKeepMachineKeysOnlyInJson(@TempDir Path temp) throws Exception {
    var run = example();
    try {
      for (String lang : List.of("ru", "en")) {
        Text.language(lang);
        String cpu = lang.equals("ru") ? "Температура процессора" : "CPU temperature";
        String gpu = lang.equals("ru") ? "Температура видеокарты" : "GPU temperature";
        var export = Export.test(run);
        for (Export.Format type : Export.Format.values()) {
          var path = temp.resolve(lang + "." + type);
          export.write(path, type);
          String content;
          if (type == Export.Format.PDF) {
            try (var doc = Loader.loadPDF(path.toFile())) {
              content = new PDFTextStripper().getText(doc);
            }
          } else content = Files.readString(path);
          assertTrue(content.contains(cpu), lang + " " + type + " CPU");
          assertTrue(content.contains(gpu), lang + " " + type + " GPU");
          for (String key : List.of("cpu.temp", "gpu.temp", "test.batchesPerSecond", "disk.busy"))
            assertEquals(
                type == Export.Format.JSON, content.contains(key), lang + " " + type + " " + key);
          assertTrue(content.contains("52.4"));
          assertTrue(content.contains("69.9"));
        }
      }
    } finally {
      Text.language("ru");
    }
  }
}
