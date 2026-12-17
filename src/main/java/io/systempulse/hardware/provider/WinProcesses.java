package io.systempulse.hardware.provider;

import com.sun.jna.*;
import com.sun.jna.platform.win32.*;
import com.sun.jna.platform.win32.WinBase.FILETIME;
import com.sun.jna.platform.win32.WinDef.*;
import com.sun.jna.platform.win32.WinNT.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import io.systempulse.dto.ProcessRow;
import io.systempulse.hardware.provider.ProcessProvider.Counters;
import java.util.*;

/**
 * Read-only counters and normal top-level window actions. Never terminates or suspends a process.
 */
public final class WinProcesses {
  private WinProcesses() {}

  private interface MemoryApi extends StdCallLibrary {
    MemoryApi INSTANCE = Native.load("kernel32", MemoryApi.class);

    boolean K32GetProcessMemoryInfo(HANDLE handle, Pointer buffer, int size);
  }

  static void sample(Map<Integer, Counters> rows) {
    var kernel = Kernel32.INSTANCE;
    var applications = windows();
    long before = currentCpu();
    var snapshot = kernel.CreateToolhelp32Snapshot(Tlhelp32.TH32CS_SNAPPROCESS, new DWORD(0));
    if (snapshot == null || WinBase.INVALID_HANDLE_VALUE.equals(snapshot))
      throw new IllegalStateException("Toolhelp");
    // PROCESS_MEMORY_COUNTERS starts with two DWORDs followed by eight SIZE_T counters.
    int n = 8 + 8 * Native.SIZE_T_SIZE;
    try (var memory = new Memory(n)) {
      memory.setInt(0, n);
      var entry = new Tlhelp32.PROCESSENTRY32();
      var created = new FILETIME();
      var exited = new FILETIME();
      var system = new FILETIME();
      var user = new FILETIME();
      var io = new IO_COUNTERS();
      for (boolean ok = kernel.Process32First(snapshot, entry);
          ok;
          ok = kernel.Process32Next(snapshot, entry)) {
        int pid = entry.th32ProcessID.intValue();
        if (pid <= 0) continue;
        long start = 0, cpu = -1, ram = -1, read = -1, written = -1;
        var handle = kernel.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, pid);
        if (handle != null) {
          try {
            if (kernel.GetProcessTimes(handle, created, exited, system, user)) {
              start = created.toTime();
              cpu = (system.toDWordLong().longValue() + user.toDWordLong().longValue()) * 100L;
            }
            if (kernel.GetProcessIoCounters(handle, io)) {
              read = io.ReadTransferCount;
              written = io.WriteTransferCount;
            }
            if (MemoryApi.INSTANCE.K32GetProcessMemoryInfo(handle, memory, n)) {
              ram =
                  Native.SIZE_T_SIZE == 8
                      ? memory.getLong(16)
                      : Integer.toUnsignedLong(memory.getInt(12));
            }
          } finally {
            kernel.CloseHandle(handle);
          }
        }
        boolean app = applications.containsKey(pid);
        rows.put(
            pid,
            new Counters(
                pid,
                Native.toString(entry.szExeFile),
                start,
                entry.th32ParentProcessID.intValue(),
                entry.cntThreads.intValue(),
                cpu,
                ram,
                read,
                written,
                start <= 0 ? "LIMITED" : app ? "APP" : "BACKGROUND",
                app));
      }
    } finally {
      kernel.CloseHandle(snapshot);
    }
    rejectMirroredTimes(rows, (int) ProcessHandle.current().pid(), before, currentCpu());
  }

  private static long currentCpu() {
    FILETIME system = new FILETIME(), user = new FILETIME();
    var kernel = Kernel32.INSTANCE;
    return kernel.GetProcessTimes(
            kernel.GetCurrentProcess(), new FILETIME(), new FILETIME(), system, user)
        ? (system.toDWordLong().longValue() + user.toDWordLong().longValue()) * 100L
        : -1;
  }

  // Some compatibility layers return the caller's CPU time for *every* target.
  // Reject ambiguous cross-process values only if all of them track our own counter.
  static void rejectMirroredTimes(Map<Integer, Counters> rows, int self, long before, long after) {
    if (before <= 0 || after < before) return;
    var foreign = rows.values().stream().filter(p -> p.pid() != self && p.cpuNanos() >= 0).toList();
    if (foreign.size() < 3
        || foreign.stream().anyMatch(p -> p.cpuNanos() < before || p.cpuNanos() > after)) return;
    for (var p : foreign)
      rows.put(
          p.pid(),
          new Counters(
              p.pid(),
              p.name(),
              p.start(),
              p.parent(),
              p.threads(),
              -1,
              p.memory(),
              p.read(),
              p.written(),
              p.state(),
              p.app()));
  }

  private static int owner(HWND window) {
    var pid = new IntByReference();
    User32.INSTANCE.GetWindowThreadProcessId(window, pid);
    return pid.getValue();
  }

  private static Map<Integer, HWND> windows() {
    var ui = User32.INSTANCE;
    var result = new HashMap<Integer, HWND>();
    ui.EnumWindows(
        (w, data) -> {
          if (ui.IsWindowVisible(w)
              && ui.GetWindow(w, new DWORD(WinUser.GW_OWNER)) == null
              && (ui.GetWindowLong(w, WinUser.GWL_EXSTYLE) & 0x80) == 0
              && ui.GetWindowTextLength(w) > 0) {
            int pid = owner(w);
            if (pid > 0) result.putIfAbsent(pid, w);
          }
          return true;
        },
        null);
    return result;
  }

  public static boolean allowed(ProcessRow p) {
    return p != null
        && p.app()
        && p.start() > 0
        && p.pid() > 4
        && p.pid() != ProcessHandle.current().pid()
        && !Set.of(
                "explorer.exe",
                "systempulse.exe",
                "winlogon.exe",
                "dwm.exe",
                "taskmgr.exe",
                "shellexperiencehost.exe")
            .contains(p.name().toLowerCase(Locale.ROOT));
  }

  /** Verify creation time and current user on demand, including after the confirmation dialog. */
  public static Optional<ProcessHandle.Info> identity(ProcessRow p) {
    if (p == null || p.start() <= 0) return Optional.empty();
    return ProcessHandle.of(p.pid())
        .filter(ProcessHandle::isAlive)
        .map(ProcessHandle::info)
        .filter(info -> info.startInstant().map(i -> i.toEpochMilli() == p.start()).orElse(false));
  }

  public static boolean windowAction(ProcessRow p, boolean close) {
    if (!allowed(p)) return false;
    var window = windows().get(p.pid());
    if (window == null) return false;
    var mine = ProcessHandle.current().info().user();
    if (mine.isEmpty()
        || !identity(p)
            .flatMap(ProcessHandle.Info::user)
            .filter(mine.get()::equalsIgnoreCase)
            .isPresent()) return false;
    var ui = User32.INSTANCE;
    if (!ui.IsWindowEnabled(window) || owner(window) != p.pid()) return false;
    if (close) {
      var r =
          ui.SendMessageTimeout(
              window, WinUser.WM_CLOSE, new WPARAM(0), new LPARAM(0), 2, 2000, null);
      return r != null && r.longValue() != 0;
    }
    if ((ui.GetWindowLong(window, WinUser.GWL_STYLE) & WinUser.WS_MINIMIZE) != 0)
      ui.ShowWindow(window, WinUser.SW_RESTORE);
    return ui.SetForegroundWindow(window);
  }
}
