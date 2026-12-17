package io.systempulse.stress;

import io.systempulse.security.Windows;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** The worker only receives one bounded dispatch at a time. A dead parent closes the pipe. */
final class GpuTask implements Workloads.Job {
  private static final AtomicReference<Process> CURRENT = new AtomicReference<>();
  private final Process process;

  GpuTask() throws Exception {
    Path java = Path.of(System.getProperty("java.home"), "bin", Windows.HOST ? "java.exe" : "java");
    Path app = Path.of(GpuTask.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    String cp = Files.isDirectory(app) ? System.getProperty("java.class.path") : app.toString();
    process =
        new ProcessBuilder(
                java.toString(),
                "-Xmx80m",
                "-cp",
                cp,
                (Windows.HOST ? Direct3DWorker.class : OpenClWorker.class).getName())
            .directory(app.getParent().toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    if (!CURRENT.compareAndSet(null, process)) {
      process.destroyForcibly();
      throw new IllegalStateException("GPU busy");
    }
    if (Thread.currentThread().isInterrupted()) {
      close();
      throw new InterruptedException();
    }
  }

  public void batch() throws IOException {
    process.getOutputStream().write(1);
    process.getOutputStream().flush();
    int response = process.getInputStream().read();
    if (response == 2) throw new ArithmeticException("GPU mismatch");
    if (response != 1) throw new io.systempulse.exception.UnsafeTestException("gpuUnavailable");
  }

  static void halt() {
    var p = CURRENT.getAndSet(null);
    if (p != null) p.destroyForcibly();
  }

  @Override
  public void close() throws InterruptedException {
    CURRENT.compareAndSet(process, null);
    process.destroyForcibly();
    process.waitFor(1, TimeUnit.SECONDS);
  }
}
