package io.systempulse.hardware;

import io.systempulse.dto.*;
import io.systempulse.model.*;
import java.util.*;

public final class Frame {
  public final long time = System.currentTimeMillis();
  public final long nanos = System.nanoTime();
  public final Map<String, Reading> values = new LinkedHashMap<>();
  public final List<Fact> facts = new ArrayList<>();
  public List<ProcessRow> processes = List.of();
  public boolean processView;
  public String source = "OSHI";

  public void fact(String group, String label, Object value) {
    String s = Objects.toString(value, "").trim();
    facts.add(
        new Fact(
            group,
            label,
            s.isBlank() || s.equalsIgnoreCase("unknown") || s.equalsIgnoreCase("N/A") ? "@na" : s));
  }

  public void add(String id, String name, String unit, double x) {
    if (Double.isFinite(x) && x >= 0 && (!unit.equals("%") || x <= 100))
      values.put(id, new Reading(id, name, unit, x, source, null));
    else missing(id, name, unit, "unsupported");
  }

  public void positive(String id, String name, String unit, double v) {
    if (v > 0) add(id, name, unit, v);
    else missing(id, name, unit, "unsupported");
  }

  public void temp(String id, String name, double v) {
    if (v > 0 && v < 150) add(id, name, "°C", v);
    else missing(id, name, "°C", "noTemp");
  }

  public void missing(String id, String name, String unit, String why) {
    values.putIfAbsent(id, new Reading(id, name, unit, null, source, why));
  }

  public Snapshot snapshot() {
    source = "OSHI";
    missing("cpu.load", "cpuLoad", "%", "baseline");
    missing("ram.load", "ramLoad", "%", "unsupported");
    missing("disk.load", "diskLoad", "%", "noDisk");
    missing("net.in", "download", "MiB/s", "baseline");
    missing("net.out", "upload", "MiB/s", "baseline");
    source = "SystemPulse";
    missing("cpu.temp", "cpuTemp", "°C", "noTemp");
    missing("cpu.power", "cpuPower", "W", "noTemp");
    missing("board.fan", "fan", "RPM", "noFan");
    missing("board.volt", "voltage", "V", "noFan");
    missing("disk.temp", "diskTemp", "°C", "noSmart");
    source = "Windows Storage";
    missing("disk.hours", "hours", "h", "noSmart");
    missing("disk.cycles", "powerCycles", "", "noSmart");
    source = "SystemPulse";
    for (String[] m :
        new String[][] {
          {"load", "gpuLoad", "%"},
          {"temp", "gpuTemp", "°C"},
          {"vram", "gpuMem", "MiB"},
          {"freq", "gpuClock", "MHz"},
          {"memoryClock", "vramClock", "MHz"},
          {"fan", "gpuFan", "RPM"},
          {"power", "gpuPower", "W"}
        }) missing("gpu." + m[0], m[1], m[2], "noGpu");
    return new Snapshot(time, values, facts, processes);
  }
}
