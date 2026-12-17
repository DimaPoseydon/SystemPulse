package io.systempulse.hardware.provider;

import static io.systempulse.util.Text.size;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase.FILETIME;
import com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX;
import io.systempulse.hardware.Frame;
import io.systempulse.security.Windows;
import java.lang.management.ManagementFactory;

/** Fast local counters for the safety tick. No WMI, external process or inventory scan. */
public final class VitalSigns {
  private long lastTicks, lastIdle;
  private final com.sun.management.OperatingSystemMXBean os =
      ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);

  public void sample(Frame f) {
    // Never use a cached free memory value to authorize a load.
    f.values.remove("ram.free");
    boolean measured = false;
    if (Windows.HOST) {
      try {
        var mem = new MEMORYSTATUSEX();
        if (Kernel32.INSTANCE.GlobalMemoryStatusEx(mem)) {
          f.source = "Windows · GlobalMemoryStatusEx";
          memory(f, mem.ullTotalPhys.longValue(), mem.ullAvailPhys.longValue());
        }
        measured = load(f);
      } catch (RuntimeException | LinkageError unavailable) {
        // Fall through to the JVM's local operating-system counters.
      }
    }
    if (os == null) return;
    f.source = "JVM · OS";
    if (!f.values.containsKey("ram.free"))
      memory(f, os.getTotalMemorySize(), os.getFreeMemorySize());
    if (!measured && (Windows.HOST || !f.values.containsKey("cpu.load"))) {
      double cpu = os.getCpuLoad();
      if (cpu >= 0 && cpu <= 1) f.add("cpu.load", "cpuLoad", "%", cpu * 100);
    }
  }

  private void memory(Frame f, long total, long free) {
    if (total <= 0 || free < 0 || free > total) return;
    f.add("ram.free", "available", "MiB", free / 1048576d);
    f.add("ram.used", "ramUsed", "GiB", (total - free) / 1073741824d);
    f.add("ram.load", "ramLoad", "%", 100d * (total - free) / total);
    f.facts.removeIf(
        x ->
            x.group().equals("ram")
                && (x.label().equals("ramTotal")
                    || x.label().equals("ramUsed")
                    || x.label().equals("available")));
    f.fact("ram", "ramTotal", size(total));
    f.fact("ram", "ramUsed", size(total - free));
    f.fact("ram", "available", size(free));
  }

  private boolean load(Frame f) {
    var idle = new FILETIME();
    var kernel = new FILETIME();
    var user = new FILETIME();
    if (!Kernel32.INSTANCE.GetSystemTimes(idle, kernel, user)) return false;
    long total = kernel.toDWordLong().longValue() + user.toDWordLong().longValue();
    long rest = idle.toDWordLong().longValue();
    boolean valid = lastTicks > 0 && total > lastTicks && rest >= lastIdle;
    if (valid) {
      f.source = "Windows · GetSystemTimes";
      f.add(
          "cpu.load",
          "cpuLoad",
          "%",
          Math.clamp(100. - 100. * (rest - lastIdle) / (total - lastTicks), 0, 100));
    }
    lastTicks = total;
    lastIdle = rest;
    return valid;
  }
}
