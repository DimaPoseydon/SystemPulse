package io.systempulse.hardware.provider;

import static java.util.Locale.ROOT;

import com.sun.jna.platform.win32.COM.WbemcliUtil.*;
import com.sun.jna.platform.win32.Ole32;
import io.systempulse.hardware.*;
import io.systempulse.model.*;
import java.util.*;

/** Queries providers already registered with WMI. No driver is installed or loaded. */
public final class WindowsProvider implements HardwareSensorProvider {
  private enum Disk {
    DEVICEID,
    FRIENDLYNAME,
    MANUFACTURER,
    MEDIATYPE,
    BUSTYPE,
    HEALTHSTATUS,
    SERIALNUMBER
  }

  private enum VolumeDisk {
    NUMBER,
    SERIALNUMBER,
    BUSTYPE,
    ISBOOT,
    ISSYSTEM,
    ISREADONLY
  }

  private final Map<String, String> physical = new HashMap<>();

  private enum Smart {
    DEVICEID,
    TEMPERATURE,
    POWERONHOURS,
    WEAR,
    READERRORSUNCORRECTED,
    WRITEERRORSUNCORRECTED
  }

  private enum Drive {
    INDEX,
    MODEL,
    MANUFACTURER,
    STATUS
  }

  private enum Partition {
    DISKNUMBER,
    DRIVELETTER,
    ISBOOT,
    ISSYSTEM
  }

  private enum Video {
    NAME,
    DRIVERVERSION
  }

  private enum Engine {
    NAME,
    UTILIZATIONPERCENTAGE
  }

  private static final String STORAGE = "ROOT\\Microsoft\\Windows\\Storage", CIM = "ROOT\\CIMV2";
  private final Map<String, Long> retry = new HashMap<>();
  private List<Fact> inventory = List.of();
  private long refreshed;

  private <T extends Enum<T>> WmiResult<T> query(String ns, String name, Class<T> cls) {
    if (retry.getOrDefault(name, 0L) > System.currentTimeMillis()) return null;
    try {
      return new WmiQuery<>(ns, name, cls).execute(1000);
    } catch (Exception ex) {
      retry.put(name, System.currentTimeMillis() + 60000);
      return null;
    }
  }

  private static <T extends Enum<T>> String str(WmiResult<T> r, T k, int i) {
    return Objects.toString(r.getValue(k, i), "");
  }

  private static <T extends Enum<T>> double val(WmiResult<T> r, T k, int i) {
    try {
      return Double.parseDouble(str(r, k, i));
    } catch (NumberFormatException ex) {
      return Double.NaN;
    }
  }

  @Override
  public void sample(Frame f) {
    var ole = Ole32.INSTANCE;
    int hr = ole.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED).intValue();
    if (hr < 0) return;
    try {
      if (refreshed == 0 || f.time - refreshed > 60000) {
        Frame info = new Frame();
        inventory(info);
        inventory = info.facts;
        refreshed = f.time;
      }
      f.facts.addAll(inventory);
      f.source = "Windows Storage WMI";
      smart(f);
      engines(f);
    } finally {
      ole.CoUninitialize();
    }
  }

  private void inventory(Frame f) {
    physical.clear();
    var disks = query(STORAGE, "MSFT_PhysicalDisk", Disk.class);
    if (disks != null)
      for (int i = 0; i < disks.getResultCount(); i++) {
        String id = str(disks, Disk.DEVICEID, i);
        String serial = str(disks, Disk.SERIALNUMBER, i).trim();
        if (!serial.isBlank() && !serial.matches("0+") && !physical.containsValue(serial))
          physical.put(id, serial);
        String kind =
            switch (str(disks, Disk.MEDIATYPE, i)) {
              case "3" -> "HDD";
              case "4" -> "SSD";
              case "5" -> "SCM";
              default -> "";
            };
        f.fact(
            "disk",
            "drive#" + id,
            str(disks, Disk.FRIENDLYNAME, i)
                + " "
                + kind
                + ("17".equals(str(disks, Disk.BUSTYPE, i)) ? " NVMe" : ""));
        f.fact("disk", "vendor#" + id, str(disks, Disk.MANUFACTURER, i));
        f.fact(
            "disk",
            "health#" + id,
            switch (str(disks, Disk.HEALTHSTATUS, i)) {
              case "0" -> "@healthy";
              case "1", "2" -> "@smartWarning";
              default -> "@na";
            });
      }
    var drives = query(CIM, "Win32_DiskDrive", Drive.class);
    if (drives != null)
      for (int i = 0; i < drives.getResultCount(); i++) {
        f.fact("disk", "vendor#" + str(drives, Drive.INDEX, i), str(drives, Drive.MANUFACTURER, i));
        f.fact("disk", "status#" + str(drives, Drive.MODEL, i), str(drives, Drive.STATUS, i));
      }
    var adapters = query(CIM, "Win32_VideoController", Video.class);
    if (adapters != null)
      for (int i = 0; i < adapters.getResultCount(); i++)
        f.fact(
            "gpu", "driver#" + str(adapters, Video.NAME, i), str(adapters, Video.DRIVERVERSION, i));
  }

  private void smart(Frame f) {
    var r = query(STORAGE, "MSFT_StorageReliabilityCounter", Smart.class);
    if (r == null || r.getResultCount() == 0) {
      f.fact("disk", "SMART", "@noSmart");
      return;
    }
    var mounts = query(STORAGE, "MSFT_Partition", Partition.class);
    var drives = query(STORAGE, "MSFT_Disk", VolumeDisk.class);
    double hottest = 0;
    for (int i = 0; i < r.getResultCount(); i++) {
      String id = str(r, Smart.DEVICEID, i);
      if (!id.matches("[0-9]+")) continue;
      String key = "disk." + id + ".";
      double temp = val(r, Smart.TEMPERATURE, i);
      f.temp(key + "temp", "diskTemp#" + id, temp);
      if (temp > 0 && temp < 150) hottest = Math.max(temp, hottest);
      f.add((i == 0 ? "disk." : key) + "hours", "hours#" + id, "h", val(r, Smart.POWERONHOURS, i));
      f.add(key + "wear", "wear#" + id, "%", val(r, Smart.WEAR, i));
      f.add(key + "readErrors", "badRead#" + id, "", val(r, Smart.READERRORSUNCORRECTED, i));
      f.add(key + "writeErrors", "badWrite#" + id, "", val(r, Smart.WRITEERRORSUNCORRECTED, i));
      if (drives == null || mounts == null || !physical.containsKey(id)) continue;
      boolean dedicated = false;
      for (int j = 0; j < drives.getResultCount(); j++) {
        if (id.equals(str(drives, VolumeDisk.NUMBER, j))
            && physical.get(id).equals(str(drives, VolumeDisk.SERIALNUMBER, j).trim())
            && Set.of("3", "11", "17").contains(str(drives, VolumeDisk.BUSTYPE, j))
            && "false".equalsIgnoreCase(str(drives, VolumeDisk.ISBOOT, j))
            && "false".equalsIgnoreCase(str(drives, VolumeDisk.ISSYSTEM, j))
            && "false".equalsIgnoreCase(str(drives, VolumeDisk.ISREADONLY, j))) dedicated = true;
      }
      if (!dedicated) continue;
      for (int m = 0; m < mounts.getResultCount(); m++) {
        if (!id.equals(str(mounts, Partition.DISKNUMBER, m))
            || !"false".equalsIgnoreCase(str(mounts, Partition.ISBOOT, m))
            || !"false".equalsIgnoreCase(str(mounts, Partition.ISSYSTEM, m))) continue;
        String letter = str(mounts, Partition.DRIVELETTER, m).toUpperCase(ROOT);
        if (letter.matches("\\d+")) letter = String.valueOf((char) Integer.parseInt(letter));
        if (letter.matches("[A-Z]"))
          f.temp("disk.mount." + letter, "diskTemp#" + letter + ":", temp);
      }
    }
    f.temp("disk.temp", "diskTemp", hottest);
  }

  private void engines(Frame f) {
    var r = query(CIM, "Win32_PerfFormattedData_GPUPerformanceCounters_GPUEngine", Engine.class);
    if (r == null) return;
    Map<String, Double> engines = new HashMap<>();
    for (int i = 0; i < r.getResultCount(); i++) {
      String name = str(r, Engine.NAME, i);
      double load = val(r, Engine.UTILIZATIONPERCENTAGE, i);
      if (Double.isFinite(load) && load >= 0)
        engines.merge(name.replaceFirst("^pid_\\d+_", ""), load, Double::sum);
    }
    f.source = "Windows GPU Engine";
    engines.values().stream()
        .mapToDouble(Double::doubleValue)
        .max()
        .ifPresent(n -> f.add("gpu.load", "engine", "%", Math.min(100, n)));
  }

  public static void decode(Frame f, String path, String name, String kind, double value) {
    if (!Double.isFinite(value) || value < 0 || path.isBlank()) return;
    String p = path.toLowerCase(ROOT), n = name.toLowerCase(ROOT);
    String group =
        p.contains("gpu-")
            ? "gpu"
            : p.contains("cpu/")
                ? "cpu"
                : p.matches(".*(hdd|nvme|ssd|storage)/.*") ? "disk" : "board";
    String unit =
        switch (kind) {
          case "Temperature" -> "°C";
          case "Load", "Control", "Level" -> "%";
          case "Fan" -> "RPM";
          case "Power" -> "W";
          case "Clock" -> "MHz";
          case "Voltage" -> "V";
          case "SmallData" -> "MiB";
          case "Data" -> "GiB";
          case "Factor" -> "";
          default -> null;
        };
    if (unit == null
        || value == 0 && (kind.equals("Power") || kind.equals("Clock") || kind.equals("Voltage")))
      return;
    String id = group + ".lhm." + path;
    if (kind.equals("Temperature") && n.contains("distance")) return;
    if (kind.equals("Temperature")) f.temp(id, name, value);
    else f.add(id, name, unit, value);
    if (group.equals("cpu")) {
      if (kind.equals("Temperature")
          && (n.contains("package")
              || n.contains("tctl")
              || n.matches("(?:cpu )?ccd\\s*#?\\d+(?: \\(tdie\\))?")
              || n.equals("cpu cores")
              || n.equals("core average")
              || n.startsWith("cpu p-core #")
              || n.startsWith("cpu e-core #")
              || n.contains("core max")
              || n.contains("tdie")
              || n.startsWith("cpu core #")
              || n.startsWith("core #"))
          && value > 0
          && value < 150) {
        var old = f.values.get("cpu.temp");
        if (old == null
            || old.value() == null
            || !old.source().equals(f.source)
            || old.value() < value) f.temp("cpu.temp", "cpuTemp", value);
      }
      if (kind.equals("Power") && n.contains("package")) f.add("cpu.power", "cpuPower", "W", value);
      if (kind.equals("Voltage") && n.contains("core")) f.add("board.volt", "voltage", "V", value);
    }
    if (kind.equals("Fan") && !group.equals("gpu")) f.add("board.fan", "fan", "RPM", value);
    if (group.equals("disk") && n.contains("power cycle"))
      f.add("disk.cycles", "powerCycles", "", value);
    if (group.equals("disk") && n.contains("power on hour"))
      f.add("disk.hours", "hours", "h", value);
    if (group.equals("disk") && kind.equals("Temperature")) {
      var m = f.values.get("disk.temp");
      if (m == null || m.value() == null || m.value() < value)
        f.temp("disk.temp", "diskTemp", value);
    }
    if (group.equals("gpu") && p.matches(".*/gpu-[^/]+/0/.*")) {
      if (kind.equals("Temperature") && (n.contains("core") || n.equals("gpu temperature"))) {
        var prev = f.values.get("gpu.temp");
        if (prev == null || prev.value() == null || prev.value() < value)
          f.temp("gpu.temp", "gpuTemp", value);
      }
      if (kind.equals("Load") && (n.contains("core") || n.contains("d3d 3d")))
        f.add("gpu.load", "gpuLoad", "%", value);
      if (kind.equals("Power") && (n.contains("package") || n.contains("board")))
        f.add("gpu.power", "gpuPower", "W", value);
      if (kind.equals("Clock") && n.contains("core")) f.add("gpu.freq", "gpuClock", "MHz", value);
      if (kind.equals("Clock") && n.contains("memory"))
        f.add("gpu.memoryClock", "vramClock", "MHz", value);
      if (kind.equals("Fan")) f.add("gpu.fan", "gpuFan", "RPM", value);
      if (n.contains("memory used") && kind.equals("SmallData"))
        f.add("gpu.vram", "gpuMem", "MiB", value);
    }
  }
}
