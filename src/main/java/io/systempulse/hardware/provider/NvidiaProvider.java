package io.systempulse.hardware.provider;

import io.systempulse.hardware.*;
import io.systempulse.security.Windows;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;

public final class NvidiaProvider implements HardwareSensorProvider {
  private final Path tool;
  private volatile Process child;

  public NvidiaProvider() {
    tool =
        Windows.HOST ? Windows.system().resolve("nvidia-smi.exe") : Path.of("/usr/bin/nvidia-smi");
  }

  @Override
  public void sample(Frame f) throws Exception {
    if (!Files.isRegularFile(tool)) return;
    f.source = "NVIDIA SMI";
    Process p =
        new ProcessBuilder(
                tool.toString(),
                "--query-gpu=index,name,driver_version,temperature.gpu,utilization.gpu,memory.used,memory.total,clocks.current.graphics,clocks.current.memory,fan.speed,power.draw",
                "--format=csv,noheader,nounits")
            .directory(tool.getParent().toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    child = p;
    try {
      if (!p.waitFor(1500, TimeUnit.MILLISECONDS) || p.exitValue() != 0) return;
      String csv = new String(p.getInputStream().readNBytes(32768), StandardCharsets.UTF_8);
      for (String line : csv.lines().toList()) parse(f, line);
    } finally {
      if (p.isAlive()) p.destroyForcibly();
      child = null;
    }
  }

  public static void parse(Frame f, String line) {
    String[] parts = line.split(",\\s*", -1);
    if (parts.length != 11 || !parts[0].matches("\\d+")) return;
    String suffix = parts[0].equals("0") ? "" : "#" + parts[0],
        prefix = parts[0].equals("0") ? "gpu." : "gpu." + parts[0] + ".";
    f.fact("gpu", "NVIDIA#" + parts[0], parts[1] + " · " + parts[2]);
    String[] ids = {"temp", "load", "vram", "total", "freq", "memoryClock", "fanPct", "power"};
    String[] keys = {
      "gpuTemp", "gpuLoad", "gpuMem", "totalVram", "gpuClock", "vramClock", "fanShare", "gpuPower"
    };
    String[] units = {"°C", "%", "MiB", "MiB", "MHz", "MHz", "%", "W"};
    for (int i = 0; i < ids.length; i++) {
      try {
        double n = Double.parseDouble(parts[i + 3]);
        if (i == 0) f.temp(prefix + "temp", keys[i] + suffix, n);
        else f.add(prefix + ids[i], keys[i] + suffix, units[i], n);
      } catch (NumberFormatException unsupported) {
        /* N/A, retain other providers */
      }
    }
  }

  @Override
  public void close() {
    Process p = child;
    if (p != null && p.isAlive()) p.destroyForcibly();
  }
}
