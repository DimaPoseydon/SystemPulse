package io.systempulse.hardware.provider;

import static io.systempulse.util.Text.*;

import io.systempulse.hardware.*;
import io.systempulse.model.Fact;
import java.util.*;
import java.util.function.DoubleConsumer;
import oshi.SystemInfo;
import oshi.hardware.*;
import oshi.software.os.*;

public final class OshiProvider implements HardwareSensorProvider {
  private static final double MIB = 1048576d, GIB = MIB * 1024;
  private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(OshiProvider.class);
  private final SystemInfo system = new SystemInfo();
  private final HardwareAbstractionLayer hw = system.getHardware();
  private final OperatingSystem os = system.getOperatingSystem();
  private final CentralProcessor cpu = hw.getProcessor();
  private long[] lastTicks;
  private long[][] lastLogical;
  private long inventoryAt;
  private List<Fact> inventory = List.of();
  private List<HWDiskStore> disks = List.of();
  private List<NetworkIF> networks = List.of();

  private record Counter(long value, long at) {}

  private final Map<String, Counter> counters = new HashMap<>();

  @Override
  public void sample(Frame f) {
    f.source = "OSHI";
    if (inventoryAt == 0 || f.nanos - inventoryAt > 120_000_000_000L) {
      Frame data = new Frame();
      part(data, "cpu", () -> inventory(data));
      part(data, "disk", () -> disks = hw.getDiskStores());
      part(data, "net", () -> networks = hw.getNetworkIFs());
      counters.clear();
      inventory = data.facts;
      inventoryAt = f.nanos;
    }
    f.facts.addAll(inventory);
    part(f, "cpu", () -> processor(f));
    part(f, "ram", () -> memory(f));
    part(f, "disk", () -> storage(f));
    part(f, "net", () -> network(f));
    part(f, "battery", () -> battery(f));
    if (!io.systempulse.security.Windows.HOST) part(f, "board", () -> board(f));
    f.fact("system", "uptime", duration(os.getSystemUptime()));
    f.fact("system", "processes", os.getProcessCount());
    f.fact("system", "threads", os.getThreadCount());
    f.fact(
        "system",
        "heap",
        size(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()));
  }

  private void part(Frame f, String group, Runnable job) {
    try {
      job.run();
    } catch (RuntimeException | LinkageError ex) {
      LOG.debug("OSHI {}", group, ex);
      f.fact(group, "providerError", "@restricted");
    }
  }

  private void inventory(Frame f) {
    var id = cpu.getProcessorIdentifier();
    f.fact("system", "os", os + " · " + os.getBitness() + " bit");
    f.fact(
        "system",
        "osShort",
        os.getFamily() + " " + os.getVersionInfo().getVersion() + " · " + os.getBitness() + " bit");
    f.fact("cpu", "cpuModel", id.getName());
    f.fact("cpu", "vendor", id.getVendor());
    f.fact("cpu", "arch", System.getProperty("os.arch"));
    f.fact("cpu", "cores", cpu.getPhysicalProcessorCount());
    f.fact("cpu", "threads", cpu.getLogicalProcessorCount());
    f.fact("cpu", "sockets", cpu.getPhysicalPackageCount());
    f.fact("cpu", "maxFreq", cpu.getMaxFreq() > 0 ? num(cpu.getMaxFreq() / 1e6) + " MHz" : "@na");
    if (!linuxCaches(f))
      for (var cache : cpu.getProcessorCaches())
        f.fact(
            "cpu",
            "cache#L" + cache.getLevel() + " · " + cache.getType(),
            size(cache.getCacheSize()));
    part(
        f,
        "ram",
        () -> {
          var modules = hw.getMemory().getPhysicalMemory();
          if (modules.isEmpty()) f.fact("ram", "modules", "@restricted");
          for (var module : modules)
            f.fact(
                "ram",
                "module#" + module.getBankLabel(),
                module.getManufacturer()
                    + " · "
                    + module.getMemoryType()
                    + " · "
                    + size(module.getCapacity())
                    + (module.getClockSpeed() > 0
                        ? " · " + num(module.getClockSpeed() / 1e6) + " MHz"
                        : ""));
        });
    part(
        f,
        "board",
        () -> {
          var computer = hw.getComputerSystem();
          var board = computer.getBaseboard();
          var bios = computer.getFirmware();
          f.fact("system", "machine", computer.getManufacturer() + " " + computer.getModel());
          f.fact("board", "vendor", board.getManufacturer());
          f.fact("board", "model", board.getModel());
          f.fact("board", "BIOS / UEFI", bios.getVersion());
          f.fact("board", "release", bios.getReleaseDate());
          for (var usb : hw.getUsbDevices(false))
            f.fact("board", "USB", usb.getVendor() + " " + usb.getName());
        });
    part(
        f,
        "gpu",
        () -> {
          var cards = hw.getGraphicsCards();
          if (cards.isEmpty()) f.fact("gpu", "gpuModel", "@noGpu");
          for (var g : cards) {
            f.fact("gpu", "gpuModel", g.getName());
            f.fact("gpu", "vendor", g.getVendor());
            f.fact("gpu", "driver", g.getVersionInfo());
            f.fact("gpu", "VRAM", g.getVRam() > 0 ? size(g.getVRam()) : "@na");
          }
        });
    for (var d : hw.getSoundCards()) f.fact("board", "audio", d.getName());
  }

  // Linux sysfs uses a single K suffix. OSHI 6.8.3 parses that suffix as bytes.
  private boolean linuxCaches(Frame f) {
    if (!com.sun.jna.Platform.isLinux()) return false;
    var cpu0 = java.nio.file.Path.of("/sys/devices/system/cpu/cpu0/cache");
    var facts = new ArrayList<Fact>();
    try (var entries = java.nio.file.Files.newDirectoryStream(cpu0, "index*")) {
      for (var index : entries) {
        String level = java.nio.file.Files.readString(index.resolve("level")).strip();
        String kind = java.nio.file.Files.readString(index.resolve("type")).strip();
        String raw = java.nio.file.Files.readString(index.resolve("size")).strip();
        if (!raw.matches("[0-9]+K")) return false;
        long bytes = Long.parseLong(raw.substring(0, raw.length() - 1)) * 1024;
        facts.add(new Fact("cpu", "cache#L" + level + " · " + kind, size(bytes)));
      }
    } catch (java.io.IOException | NumberFormatException e) {
      return false;
    }
    facts.sort(Comparator.comparing(Fact::label));
    f.facts.addAll(facts);
    return !facts.isEmpty();
  }

  private void processor(Frame f) {
    var ticks = cpu.getSystemCpuLoadTicks();
    var logical = cpu.getProcessorCpuLoadTicks();
    if (lastTicks != null) {
      f.add("cpu.load", "cpuLoad", "%", load(lastTicks, ticks));
      Map<String, DoubleSummaryStatistics> cores = new LinkedHashMap<>();
      var info = cpu.getLogicalProcessors();
      for (int i = 0; i < Math.min(logical.length, lastLogical.length); i++) {
        double v = load(lastLogical[i], logical[i]);
        if (!Double.isFinite(v)) continue;
        f.add("cpu.thread." + i, "thread#" + i, "%", v);
        var p = info.get(i);
        String k =
            (cpu.getPhysicalPackageCount() > 1 ? p.getPhysicalPackageNumber() + "-" : "")
                + p.getPhysicalProcessorNumber();
        cores.computeIfAbsent(k, n -> new DoubleSummaryStatistics()).accept(v);
      }
      cores.forEach((k, v) -> f.add("cpu.core." + k, "core#" + k, "%", v.getAverage()));
    }
    lastTicks = ticks;
    lastLogical = logical;
    f.positive(
        "cpu.freq",
        "cpuClock",
        "MHz",
        Arrays.stream(cpu.getCurrentFreq()).filter(v -> v > 0).average().orElse(-1) / 1e6);
  }

  public static double load(long[] a, long[] b) {
    long total = 0, idle = 0;
    for (int i = 0; i < a.length; i++) {
      long d = b[i] - a[i];
      if (d < 0) return Double.NaN;
      total += d;
      if (i == CentralProcessor.TickType.IDLE.getIndex()
          || i == CentralProcessor.TickType.IOWAIT.getIndex()) idle += d;
    }
    return total == 0 ? Double.NaN : 100d * (total - idle) / total;
  }

  private void memory(Frame f) {
    var m = hw.getMemory();
    long total = m.getTotal(), free = m.getAvailable();
    f.fact("ram", "ramTotal", size(total));
    f.fact("ram", "ramUsed", size(total - free));
    f.fact("ram", "available", size(free));
    f.add("ram.free", "available", "MiB", free / MIB);
    f.add("ram.used", "ramUsed", "GiB", (total - free) / GIB);
    f.add("ram.load", "ramLoad", "%", 100d * (total - free) / total);
    var vm = m.getVirtualMemory();
    f.fact("ram", "virtual", size(vm.getVirtualInUse()) + " / " + size(vm.getVirtualMax()));
    f.fact("ram", "swap", size(vm.getSwapUsed()) + " / " + size(vm.getSwapTotal()));
    f.add("ram.swap", "swap", "MiB", vm.getSwapUsed() / MIB);
  }

  private void rate(Frame f, String key, long value, DoubleConsumer consumer) {
    Counter before = counters.put(key, new Counter(value, f.nanos));
    if (before != null && value >= before.value && f.nanos > before.at)
      consumer.accept((value - before.value) * 1e9 / (f.nanos - before.at));
  }

  private void storage(Frame f) {
    DoubleSummaryStatistics reads = new DoubleSummaryStatistics(),
        writes = new DoubleSummaryStatistics(),
        busy = new DoubleSummaryStatistics();
    for (var d : disks) {
      String name = d.getName(), id = "disk." + name;
      f.fact("disk", "drive#" + name, d.getModel() + " · " + size(d.getSize()));
      if (!d.updateAttributes()) continue;
      rate(
          f,
          id + ".r",
          d.getReadBytes(),
          v -> {
            reads.accept(v);
            f.add(id + ".read", "read#" + name, "MiB/s", v / MIB);
          });
      rate(
          f,
          id + ".w",
          d.getWriteBytes(),
          v -> {
            writes.accept(v);
            f.add(id + ".write", "write#" + name, "MiB/s", v / MIB);
          });
      rate(
          f,
          id + ".a",
          d.getTransferTime(),
          v -> {
            double activity = Math.min(100, v / 10);
            busy.accept(activity);
            f.add(id + ".busy", "busy#" + name, "%", activity);
          });
    }
    if (reads.getCount() > 0) f.add("disk.read", "read", "MiB/s", reads.getSum() / MIB);
    if (writes.getCount() > 0) f.add("disk.write", "write", "MiB/s", writes.getSum() / MIB);
    if (busy.getCount() > 0) f.add("disk.busy", "busy", "%", busy.getMax());
    String systemRoot = System.getenv().getOrDefault("SystemDrive", "/").toLowerCase(Locale.ROOT);
    for (var v : os.getFileSystem().getFileStores(true)) {
      String mount = v.getMount();
      long total = v.getTotalSpace(), free = v.getUsableSpace();
      if (total <= 0
          || free < 0
          || mount.startsWith("/proc/")
          || mount.startsWith("/sys/")
          || mount.startsWith("/dev/")
          || Set.of("tmpfs", "devtmpfs", "proc", "sysfs", "ramfs").contains(v.getType())) continue;
      f.fact("disk", "volume#" + mount + " · " + v.getType(), size(free) + " / " + size(total));
      double load = 100d * (total - free) / total;
      f.add("disk.fill." + mount, "fill#" + mount, "%", load);
      if (mount.replace("\\", "").equalsIgnoreCase(systemRoot)) {
        f.add("disk.load", "diskLoad", "%", load);
        f.fact("disk", "space", size(total - free) + " / " + size(total));
      }
    }
  }

  private void network(Frame f) {
    DoubleSummaryStatistics in = new DoubleSummaryStatistics(), out = new DoubleSummaryStatistics();
    for (var n : networks) {
      String k = n.getName(), id = "net." + k;
      if (!n.updateAttributes()) continue;
      f.fact("net", "adapter#" + k, n.getDisplayName());
      try {
        f.fact("net", "status", n.queryNetworkInterface().isUp() ? "@up" : "@down");
      } catch (java.net.SocketException e) {
        f.fact("net", "status", "@na");
      }
      f.fact("net", "IPv4", String.join(", ", n.getIPv4addr()));
      f.fact("net", "IPv6", String.join(", ", n.getIPv6addr()));
      f.fact("net", "MAC", n.getMacaddr());
      f.fact("net", "link", n.getSpeed() > 0 ? num(n.getSpeed() / 1e6) + " Mbps" : "@na");
      f.fact("net", "traffic", size(n.getBytesRecv()) + " / " + size(n.getBytesSent()));
      rate(
          f,
          id + ".in",
          n.getBytesRecv(),
          v -> {
            in.accept(v);
            f.add(id + ".in", "download#" + k, "MiB/s", v / MIB);
          });
      rate(
          f,
          id + ".out",
          n.getBytesSent(),
          v -> {
            out.accept(v);
            f.add(id + ".out", "upload#" + k, "MiB/s", v / MIB);
          });
    }
    if (in.getCount() > 0) f.add("net.in", "download", "MiB/s", in.getSum() / MIB);
    if (out.getCount() > 0) f.add("net.out", "upload", "MiB/s", out.getSum() / MIB);
  }

  private void board(Frame f) {
    var s = hw.getSensors();
    f.temp("cpu.temp", "cpuTemp", s.getCpuTemperature());
    f.positive("board.volt", "voltage", "V", s.getCpuVoltage());
    int i = 0;
    for (int rpm : s.getFanSpeeds()) {
      f.positive("board.fan" + (i == 0 ? "" : "." + i), "fan#" + (++i), "RPM", rpm);
    }
  }

  private void battery(Frame f) {
    var batteries = hw.getPowerSources();
    if (batteries.isEmpty()) f.fact("battery", "battery", "@noBattery");
    for (var b : batteries) {
      String id = "battery." + b.getName();
      f.fact("battery", "model", b.getManufacturer() + " " + b.getDeviceName());
      f.add(id + ".level", "charge#" + b.getName(), "%", b.getRemainingCapacityPercent() * 100);
      f.fact(
          "battery",
          "status",
          b.isCharging()
              ? "@charging"
              : b.isDischarging() ? "@discharging" : b.isPowerOnLine() ? "@ac" : "@na");
      f.fact(
          "battery",
          "remaining",
          b.getTimeRemainingEstimated() > 0
              ? duration((long) b.getTimeRemainingEstimated())
              : "@na");
      int full = b.getMaxCapacity(), design = b.getDesignCapacity();
      f.fact("battery", "design", design > 0 ? design + " " + b.getCapacityUnits() : "@na");
      f.fact("battery", "actual", full > 0 ? full + " " + b.getCapacityUnits() : "@na");
      if (full > 0 && design > 0)
        f.add(id + ".wear", "wear", "%", Math.max(0, 100 - 100d * full / design));
      f.fact("battery", "cycles", b.getCycleCount() >= 0 ? b.getCycleCount() : "@na");
      f.temp(id + ".temp", "batteryTemp", b.getTemperature());
    }
  }
}
