package io.systempulse.controller;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.hardware.Frame;
import io.systempulse.model.Fact;
import io.systempulse.view.Palette;
import java.util.*;
import org.junit.jupiter.api.Test;

class PresentationTest {
  @Test
  void temperatureChangesWithTheMeasurement() {
    Frame f = new Frame();
    f.source = "SystemPulse";
    assertEquals("— °C", CpuTemperature.display(f.snapshot()));
    f.temp("cpu.temp", "cpuTemp", 68.25);
    assertEquals("68.3 °C", CpuTemperature.display(f.snapshot()));
    assertEquals("68.3 °C", DeviceSummary.facts(f.snapshot(), "cpu").getLast().display());
    f.values.clear();
    f.temp("cpu.temp", "cpuTemp", 0);
    assertEquals("— °C", CpuTemperature.display(f.snapshot()));
  }

  @Test
  void summaryIsGroupedSearchableAndDoesNotLeakIdentifiers() {
    Frame f = new Frame();
    f.fact("system", "threads", 555);
    f.fact("cpu", "cpuModel", "ExampleCPU");
    f.fact("cpu", "vendor", "NotShown");
    f.fact("cpu", "cores", 8);
    f.fact("cpu", "threads", 16);
    f.fact("board", "model", "To be filled by O.E.M.");
    f.fact("board", "USB", "USB Device");
    f.fact("battery", "battery", "@noBattery");
    f.fact("gpu", "gpuModel", "@noGpu");
    f.fact("net", "adapter#1", "Offline");
    f.fact("net", "status", "@down");
    f.fact("net", "adapter#2", "Ethernet");
    f.fact("net", "status", "@up");
    f.fact("net", "MAC", "NotShown");
    f.fact("net", "link", "1000 Mbps");
    var cards = DeviceSummary.cards(f.snapshot(), "");
    assertEquals(Set.of("cpu", "net"), cards.keySet());
    assertEquals(
        List.of("ExampleCPU", "8 / 16", "— °C"),
        cards.get("cpu").stream().map(Fact::display).toList());
    assertEquals("Ethernet  ·  1000 Mbps", cards.get("net").getFirst().value());
    assertEquals(Map.of("cpu", cards.get("cpu")), DeviceSummary.cards(f.snapshot(), "EXAMPLE"));
    assertFalse(cards.toString().contains("NotShown"));
  }

  @Test
  void memoryAndDrivesKeepCapacityAndFailureInfo() {
    Frame f = new Frame();
    f.fact("ram", "module#1", "Vendor · DDR5 · 16 GiB");
    f.fact("ram", "module#2", "Vendor · DDR5 · 16 GiB");
    f.fact("disk", "drive#0", "DiskA NVMe");
    f.fact("disk", "drive#disk0", "DiskA · 500 GiB");
    f.fact("disk", "health#0", "@healthy");
    f.fact("disk", "health#1", "@smartWarning");
    assertTrue(DeviceSummary.facts(f.snapshot(), "ram").getFirst().value().startsWith("2 × "));
    assertEquals(
        List.of("DiskA · 500 GiB", "@smartWarning"),
        DeviceSummary.facts(f.snapshot(), "disk").stream().map(Fact::value).toList());
  }

  @Test
  void allPalettesDefineChartAndControlColors() {
    assertEquals(7, Palette.values().length);
    for (Palette p : Palette.values()) {
      assertSame(p, Palette.resolve(p.id()));
      for (String key :
          List.of(
              "ink", "card", "bg", "sub", "accent", "teal", "purple", "orange", "button", "danger",
              "bad", "border")) {
        assertTrue(p.color(key).matches("#[A-F0-9]{6}"));
      }
    }
  }
}
