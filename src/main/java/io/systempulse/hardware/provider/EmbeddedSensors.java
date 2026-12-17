package io.systempulse.hardware.provider;

import io.systempulse.hardware.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;

/** Talks only to our bundled read-only helper. A request returns a complete, delimited frame. */
public final class EmbeddedSensors implements HardwareSensorProvider {
  private final ScheduledExecutorService timeouts =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("sensor-io-timeout").factory());
  private Process child;
  private BufferedReader input;
  private volatile boolean closed;
  private long retryAt;

  private synchronized Process open() throws Exception {
    if (closed || System.nanoTime() < retryAt) return null;
    if (child != null && child.isAlive()) return child;
    var location =
        Path.of(EmbeddedSensors.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    var dir = location.getParent().resolve("sensors");
    var program = dir.resolve("SystemPulse.Sensors.exe");
    retryAt = System.nanoTime() + 30_000_000_000L;
    if (!Files.isRegularFile(program)
        || !Files.isRegularFile(dir.resolve("LibreHardwareMonitorLib.dll"))) return null;
    child =
        new ProcessBuilder(program.toString())
            .directory(dir.toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    input = child.inputReader(StandardCharsets.UTF_8);
    retryAt = 0;
    return child;
  }

  @Override
  public void sample(Frame frame) throws Exception {
    frame.source = "SystemPulse";
    Process process;
    try {
      process = open();
    } catch (Exception ex) {
      retryAt = System.nanoTime() + 30_000_000_000L;
      frame.missing("cpu.temp", "cpuTemp", "°C", "cpuHelper");
      org.slf4j.LoggerFactory.getLogger(EmbeddedSensors.class)
          .warn("Cannot start sensor helper", ex);
      return;
    }
    if (process == null) {
      frame.missing("cpu.temp", "cpuTemp", "°C", "cpuHelper");
      return;
    }
    var deadline = timeouts.schedule(process::destroyForcibly, 8, TimeUnit.SECONDS);
    try {
      process.getOutputStream().write("read\n".getBytes(StandardCharsets.US_ASCII));
      process.getOutputStream().flush();
      read(frame, input);
      if (!frame.values.containsKey("cpu.temp"))
        frame.missing("cpu.temp", "cpuTemp", "°C", io.systempulse.security.Windows.cpuAccessHint());
    } catch (IOException | RuntimeException e) {
      frame.missing("cpu.temp", "cpuTemp", "°C", "cpuHelper");
      process.destroyForcibly();
      retryAt = System.nanoTime() + 30_000_000_000L;
      if (!closed)
        org.slf4j.LoggerFactory.getLogger(EmbeddedSensors.class)
            .warn("Sensor helper unavailable", e);
    } finally {
      deadline.cancel(false);
    }
  }

  static void read(Frame target, BufferedReader reader) throws IOException {
    Frame batch = new Frame();
    batch.source = "SystemPulse";
    for (int i = 0; i < 4096; i++) {
      String line = reader.readLine();
      if (line == null || line.length() > 2048) throw new IOException("Incomplete sensor frame");
      if (line.equals("END")) {
        target.values.putAll(batch.values);
        return;
      }
      String[] fields = line.split("\\t", -1);
      if (fields.length != 4 || !fields[0].startsWith("/")) continue;
      try {
        WindowsProvider.decode(
            batch, fields[0], fields[1], fields[2], Double.parseDouble(fields[3]));
      } catch (NumberFormatException ignored) {
        /* unavailable field */
      }
    }
    throw new IOException("Too many sensor records");
  }

  @Override
  public synchronized void close() {
    closed = true;
    timeouts.shutdownNow();
    if (child != null) {
      try {
        child.getOutputStream().close();
        if (child.waitFor(450, TimeUnit.MILLISECONDS)) return;
      } catch (IOException ignored) {
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
      child.destroyForcibly();
    }
  }
}
