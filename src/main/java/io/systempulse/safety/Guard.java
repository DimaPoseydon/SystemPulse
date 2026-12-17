package io.systempulse.safety;

import com.sun.jna.platform.win32.Kernel32;
import io.systempulse.dto.Snapshot;
import io.systempulse.exception.UnsafeTestException;
import io.systempulse.security.Windows;
import io.systempulse.stress.TestPlan;
import java.nio.file.*;

public final class Guard {
  private Guard() {}

  public static final long MAX_AGE_MS = 4000;

  public static boolean fresh(Snapshot s, long now) {
    return s.time() > 0 && now >= s.time() && now - s.time() <= MAX_AGE_MS;
  }

  public static java.util.List<String> requiredSensors(TestPlan plan) {
    var ids = new java.util.ArrayList<String>();
    ids.add("cpu.temp");
    if (plan.gpu()) ids.add("gpu.temp");
    if (plan.disk()) ids.add("disk.mount." + plan.drive());
    return ids;
  }

  public static boolean measured(Snapshot s, String key) {
    var reading = s.readings().get(key);
    return reading != null
        && reading.value() != null
        && !(Windows.HOST && key.equals("cpu.temp") && reading.source().equals("OSHI"));
  }

  public static java.util.Set<String> missing(TestPlan plan, Snapshot s) {
    var missing = new java.util.LinkedHashSet<String>();
    for (String id : requiredSensors(plan)) if (!measured(s, id)) missing.add(id);
    return missing;
  }

  public static void check(TestPlan plan, Snapshot s, boolean initial, long now) {
    check(plan, s, initial, now, java.util.Set.of());
  }

  // Acknowledgement is scoped to specific absent sensors on this one run.
  public static void check(
      TestPlan plan, Snapshot s, boolean initial, long now, java.util.Set<String> acknowledged) {
    plan.validate();
    if (!fresh(s, now)) fail("timeout");
    if (s.value("ram.free") == null
        || s.value("ram.free")
            < plan.minFreeMiB() + (initial && plan.memory() ? plan.memoryMiB() : 0))
      fail("noMemory");
    if (initial && plan.memory()) {
      var r = Runtime.getRuntime();
      long free = r.maxMemory() - (r.totalMemory() - r.freeMemory());
      if (free < (plan.memoryMiB() + 128L) * 1048576) fail("noMemory");
    }
    for (var key : missing(plan, s)) {
      if (!acknowledged.contains(key))
        fail(
            !initial
                ? "lost"
                : key.startsWith("cpu.")
                    ? "noCpu"
                    : key.startsWith("gpu.") ? "noGpuTemp" : "noDiskTemp");
    }
    if (plan.disk() && s.facts().stream().anyMatch(f -> f.value().equals("@smartWarning")))
      fail("smartWarning");
    for (var m : s.readings().values()) {
      if (!m.unit().equals("°C") || !measured(s, m.id())) continue;
      if (m.group().equals("cpu")
          || m.group().equals("gpu") && plan.gpu()
          || m.group().equals("disk") && plan.disk())
        temperature(
            m.value(),
            m.group().equals("cpu")
                ? plan.cpuLimit()
                : m.group().equals("gpu") ? plan.gpuLimit() : plan.diskLimit(),
            initial,
            "lost");
    }
  }

  private static void temperature(Double value, int max, boolean initial, String reason) {
    if (value == null || !Double.isFinite(value) || value <= 0) fail(initial ? reason : "lost");
    if (value >= max - (initial ? 5 : 0)) fail(initial ? "tooHot" : "heat");
  }

  public static Path diskRoot(TestPlan plan) {
    if (!Windows.HOST || !plan.disk() || plan.drive() == null) fail("noDiskTemp");
    if (plan.drive().equals("TEMP")) {
      try {
        Path tmp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
        if (!Files.isDirectory(tmp)
            || !Files.isWritable(tmp)
            || tmp.getRoot() == null
            || Kernel32.INSTANCE.GetDriveType(tmp.getRoot().toString()) != 3) fail("noDiskTemp");
        if (Files.getFileStore(tmp).getUsableSpace() < (plan.minDiskMiB() + 64L) * 1048576)
          fail("lowSpace");
        return tmp;
      } catch (java.io.IOException e) {
        throw new UnsafeTestException("noDiskTemp");
      }
    }
    if (!plan.drive().matches("[A-Z]")) fail("noDiskTemp");
    Path root = Path.of(plan.drive() + ":\\");
    try {
      if (root.equals(Windows.system().getRoot())
          || sameVolume(root, Windows.system().getRoot())
          || Kernel32.INSTANCE.GetDriveType(root.toString()) != 3
          || !root.toRealPath().equals(root)
          || !Files.isWritable(root)
          || Files.isSymbolicLink(root)) fail("noDiskTemp");
      if (Files.getFileStore(root).getUsableSpace() < (plan.minDiskMiB() + 64L) * 1048576)
        fail("lowSpace");
      return root;
    } catch (java.io.IOException e) {
      throw new UnsafeTestException("noDiskTemp");
    }
  }

  private static boolean sameVolume(Path candidate, Path system) {
    char[] a = new char[128], b = new char[128], target = new char[1024];
    var kernel = Kernel32.INSTANCE;
    if (!kernel.GetVolumeNameForVolumeMountPoint(candidate.toString(), a, a.length)
        || !kernel.GetVolumeNameForVolumeMountPoint(system.toString(), b, b.length)
        || kernel.QueryDosDevice(candidate.toString().substring(0, 2), target, target.length) == 0
        || !com.sun.jna.Native.toString(target).startsWith("\\Device\\HarddiskVolume")) return true;
    return com.sun.jna.Native.toString(a).equalsIgnoreCase(com.sun.jna.Native.toString(b));
  }

  private static void fail(String reason) {
    throw new UnsafeTestException(reason);
  }
}
