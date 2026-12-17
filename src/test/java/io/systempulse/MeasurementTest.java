package io.systempulse;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.config.Settings;
import io.systempulse.dto.Snapshot;
import io.systempulse.hardware.*;
import io.systempulse.hardware.provider.*;
import io.systempulse.model.*;
import io.systempulse.monitoring.*;
import io.systempulse.security.Windows;
import java.util.*;
import org.junit.jupiter.api.*;

class MeasurementTest {
  @Test
  void firstSampleAndUnsupportedAreNeverZero() {
    var frame = new Frame();
    frame.temp("cpu.temp", "cpuTemp", 0);
    frame.add("ram.load", "ramLoad", "%", Double.NaN);
    var s = frame.snapshot();
    assertNull(s.value("cpu.temp"));
    assertNull(s.value("ram.load"));
    assertNull(s.value("gpu.temp"));
    assertNull(s.value("disk.load"));
    assertTrue(
        s.readings().values().stream().allMatch(m -> m.reason() != null && !m.hint().isBlank()));
  }

  @Test
  void tickDeltaAndReset() {
    long[] zero = new long[8], values = {20, 0, 10, 60, 10, 0, 0, 0};
    assertEquals(30, OshiProvider.load(zero, values), .0001);
    assertTrue(Double.isNaN(OshiProvider.load(values, zero)));
    assertTrue(Double.isNaN(OshiProvider.load(zero, zero)));
  }

  @Test
  void vendorParsersHandleUnavailableFields() {
    Frame frame = new Frame();
    NvidiaProvider.parse(frame, "0, Model, driver, 65, 14, 412, 8192, 650, 4000, 27, [N/A]");
    assertEquals(65, frame.snapshot().value("gpu.temp"));
    assertNull(frame.snapshot().value("gpu.power"));
    assertEquals(27, frame.snapshot().value("gpu.fanPct"));
    assertNull(frame.snapshot().value("gpu.fan"));
    frame.source = "LibreHardwareMonitor WMI";
    WindowsProvider.decode(
        frame, "/amdcpu/0/temperature/0", "Core (Tctl/Tdie)", "Temperature", 70.5);
    WindowsProvider.decode(frame, "/amdcpu/0/temperature/1", "CPU Core #1", "Temperature", 62);
    WindowsProvider.decode(frame, "/gpu-intel/0/load/0", "GPU Core", "Load", 30);
    assertEquals(70.5, frame.snapshot().value("cpu.temp"));
    assertEquals(30, frame.snapshot().value("gpu.load"));
  }

  @Test
  void boundedSeriesAndSessionStats() {
    var h = new History();
    for (int i = 0; i < 1200; i++)
      h.accept(
          new Snapshot(
              i,
              Map.of("x", new Reading("x", "x", "W", (double) i, "test", null)),
              List.of(),
              List.of()));
    assertEquals(900, h.points("x").size());
    assertEquals(300, h.points("x").getFirst().time());
    assertEquals(599.5, h.stats("x").getAverage());
    h.clear();
    assertTrue(h.points("x").isEmpty());
  }

  @Test
  void deniedElevationIsNonFatal() {
    assertFalse(Windows.authorized(() -> 5));
    assertFalse(
        Windows.authorized(
            () -> {
              throw new SecurityException();
            }));
    assertTrue(Windows.authorized(() -> 33));
  }

  @Test
  void malformedSettingsCannotDisableLimits() {
    var settings = new Settings(Map.of("interval", "NaN", "days", "-3", "limit.cpu", "200"));
    assertEquals(2, settings.interval());
    assertEquals(1, settings.days());
    assertEquals(90, settings.limit("cpu"));
  }

  @Test
  void realOshiPoll() throws Exception {
    var provider = new OshiProvider();
    var first = new Frame();
    provider.sample(first);
    Thread.sleep(150);
    var second = new Frame();
    provider.sample(second);
    var s = second.snapshot();
    assertTrue(s.value("ram.free") >= 0);
    assertTrue(s.value("ram.load") <= 100);
    assertFalse(s.facts().isEmpty());
    assertTrue(s.facts().stream().anyMatch(f -> f.label().equals("os")));
  }
}
