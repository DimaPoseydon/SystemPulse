package io.systempulse.hardware.provider;

import io.systempulse.dto.ProcessRow;
import io.systempulse.hardware.*;
import io.systempulse.security.Windows;
import java.util.*;
import oshi.SystemInfo;
import oshi.software.os.OperatingSystem;

/** One sampler for both the overview and the process manager, independent of hardware inventory. */
public final class ProcessProvider implements HardwareSensorProvider {
  public record Counters(
      int pid,
      String name,
      long start,
      int parent,
      int threads,
      long cpuNanos,
      long memory,
      long read,
      long written,
      String state,
      boolean app) {}

  private OperatingSystem os;
  private long at;
  private Map<Integer, Counters> previous = Map.of();
  private List<ProcessRow> rows = List.of();

  @Override
  public void sample(Frame frame) {
    if (frame.processView || at == 0 || frame.nanos - at >= 4_000_000_000L) {
      var current = new LinkedHashMap<Integer, Counters>();
      if (Windows.HOST) {
        WinProcesses.sample(current);
      } else {
        if (os == null) os = new SystemInfo().getOperatingSystem();
        for (var p : os.getProcesses()) {
          int pid = p.getProcessID();
          if (pid <= 0) continue;
          current.put(
              pid,
              new Counters(
                  pid,
                  p.getName(),
                  p.getStartTime(),
                  p.getParentProcessID(),
                  p.getThreadCount(),
                  (p.getKernelTime() + p.getUserTime()) * 1_000_000L,
                  p.getResidentSetSize(),
                  p.getBytesRead(),
                  p.getBytesWritten(),
                  p.getState().name(),
                  false));
        }
      }
      var computed = new ArrayList<ProcessRow>();
      int logical = Math.max(1, Runtime.getRuntime().availableProcessors());
      for (var entry : current.values())
        computed.add(row(entry, previous.get(entry.pid), frame.nanos - at, logical));
      computed.sort(
          Comparator.comparingLong(ProcessRow::bytes).reversed().thenComparingInt(ProcessRow::pid));
      rows = List.copyOf(computed);
      at = frame.nanos;
      previous = current;
    }
    frame.processes = rows;
    if (!rows.isEmpty()) {
      frame.source = Windows.HOST ? "Windows · Toolhelp" : "OSHI";
      frame.add("processes.count", "processes", "", rows.size());
      frame.add(
          "processes.threads", "threads", "", rows.stream().mapToLong(ProcessRow::threads).sum());
    }
  }

  private static Double rate(long value, long prior, long elapsed) {
    return elapsed > 0 && prior >= 0 && value >= prior ? (value - prior) * 1e9 / elapsed : null;
  }

  static ProcessRow row(Counters p, Counters old, long elapsed, int logical) {
    boolean same =
        old != null
            && p.pid == old.pid
            && p.start > 0
            && p.start == old.start
            && p.name.equals(old.name);
    Double cpu = null;
    if (same && elapsed > 0 && old.cpuNanos >= 0 && p.cpuNanos >= old.cpuNanos)
      cpu = Math.min(100.0, 100.0 * (p.cpuNanos - old.cpuNanos) / elapsed / logical);
    return new ProcessRow(
        p.pid,
        p.name,
        cpu,
        p.memory,
        p.read,
        p.written,
        p.state,
        p.parent,
        p.threads,
        p.start,
        same ? rate(p.read, old.read, elapsed) : null,
        same ? rate(p.written, old.written, elapsed) : null,
        p.app);
  }
}
