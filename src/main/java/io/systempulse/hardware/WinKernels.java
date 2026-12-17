package io.systempulse.hardware;

import com.sun.jna.*;
import io.systempulse.security.Windows;
import java.io.IOException;

/** The native module is part of the application JAR. Never search PATH for it. */
public final class WinKernels {
  private WinKernels() {}

  public interface DeviceSink extends Callback {
    void accept(
        int group,
        WString name,
        WString maker,
        WString type,
        WString driver,
        WString location,
        WString instance,
        int problem);
  }

  public interface Api extends Library {
    int checkFpu(int worker);

    Pointer openGpu();

    int checkGpu(Pointer gpu);

    void closeGpu(Pointer gpu);

    int enumerateDevices(DeviceSink sink);
  }

  private static Api load() {
    if (!Windows.HOST || Native.POINTER_SIZE != 8) return null;
    try {
      var library =
          Native.extractFromResourcePath(
              "/win32-x86-64/PulseKernels.dll", WinKernels.class.getClassLoader());
      return Native.load(library.getAbsolutePath(), Api.class);
    } catch (IOException | RuntimeException | LinkageError e) {
      org.slf4j.LoggerFactory.getLogger(WinKernels.class).warn("Native kernels unavailable", e);
      return null;
    }
  }

  public static final Api API = load();
}
