package io.systempulse.app;

import java.nio.file.*;
import java.nio.file.attribute.*;

public final class Launcher {
  private Launcher() {}

  public static void main(String[] args) throws Exception {
    String local = System.getenv("LOCALAPPDATA");
    Path root =
        local == null
            ? Path.of(System.getProperty("user.home"), ".local", "share")
            : Path.of(local);
    Path dir = root.resolve("SystemPulse");
    Files.createDirectories(dir);
    if (Files.getFileStore(dir).supportsFileAttributeView(PosixFileAttributeView.class))
      Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
    System.setProperty("pulse.home", dir.toAbsolutePath().toString());
    javafx.application.Application.launch(PulseApp.class, args);
  }
}
