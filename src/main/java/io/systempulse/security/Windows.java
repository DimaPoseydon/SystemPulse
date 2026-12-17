package io.systempulse.security;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.*;
import java.nio.file.*;

public final class Windows {
  private Windows() {}

  public static final boolean HOST = Platform.isWindows();
  private static final String RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";

  public static Path system() {
    return Path.of(Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_System));
  }

  public static boolean admin() {
    try {
      return HOST
          ? Advapi32Util.isCurrentProcessElevated()
          : "root".equals(System.getProperty("user.name"));
    } catch (RuntimeException | LinkageError e) {
      return false;
    }
  }

  /** Report only what can be established when the bundled helper returned no CPU temperature. */
  public static String cpuAccessHint() {
    if (!HOST) return "noTemp";
    try {
      if (!Advapi32Util.registryKeyExists(
          WinReg.HKEY_LOCAL_MACHINE, "SYSTEM\\CurrentControlSet\\Services\\PawnIO"))
        return "cpuDriver";
      return admin() ? "cpuUnavailable" : "cpuRights";
    } catch (RuntimeException | LinkageError e) {
      return "cpuAccess";
    }
  }

  public static boolean dark() {
    if (!HOST) return false;
    try {
      return Advapi32Util.registryGetIntValue(
              WinReg.HKEY_CURRENT_USER,
              "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
              "AppsUseLightTheme")
          == 0;
    } catch (RuntimeException e) {
      return false;
    }
  }

  public static boolean packaged() {
    String path = System.getProperty("jpackage.app-path", "");
    return HOST
        && path.toLowerCase(java.util.Locale.ROOT).endsWith("\\systempulse.exe")
        && Files.isRegularFile(Path.of(path));
  }

  public static boolean auto() {
    try {
      return packaged()
          && Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, "SystemPulse");
    } catch (RuntimeException e) {
      return false;
    }
  }

  public static void startup(boolean enabled) {
    if (!packaged()) throw new UnsupportedOperationException();
    if (enabled) {
      Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, RUN);
      Advapi32Util.registrySetStringValue(
          WinReg.HKEY_CURRENT_USER,
          RUN,
          "SystemPulse",
          "\"" + System.getProperty("jpackage.app-path") + "\"");
    } else if (auto())
      Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, "SystemPulse");
  }

  @FunctionalInterface
  public interface Elevation {
    long execute();
  }

  public static boolean authorized(Elevation request) {
    try {
      return request.execute() > 32;
    } catch (RuntimeException | LinkageError denied) {
      return false;
    }
  }

  /** Optional Windows diagnostics run in the Microsoft utility, never in the JVM. */
  public static boolean diagnostics() {
    return HOST
        && authorized(
            () -> {
              var dir = system();
              return Shell32.INSTANCE
                  .ShellExecute(
                      null,
                      "runas",
                      dir.resolve("perfmon.exe").toString(),
                      "/report",
                      dir.toString(),
                      1)
                  .longValue();
            });
  }
}
