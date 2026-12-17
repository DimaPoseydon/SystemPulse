package io.systempulse.service;

import static io.systempulse.util.Text.*;

import io.systempulse.config.Settings;
import io.systempulse.monitoring.Monitor;
import io.systempulse.notification.Notifier;
import io.systempulse.repository.Repository;
import io.systempulse.repository.Repository.Event;
import io.systempulse.stress.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class PulseService implements AutoCloseable {
  private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PulseService.class);
  public final Path home;
  public final Settings settings;
  public final Repository db;
  public final Monitor monitor;
  public final Notifier notifier;
  public final StressEngine stress;
  public final ExecutorService io =
      Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("export").factory());
  public final AtomicReference<Event> notice = new AtomicReference<>();
  private final AtomicBoolean closed = new AtomicBoolean();

  public PulseService(Path home) throws Exception {
    this.home = home;
    db = new Repository(home.resolve("pulse.db"), this::error);
    settings = new Settings(db.settings().get());
    language(settings.get("language", "ru"));
    notifier = new Notifier(settings, db, notice::set);
    stress = new StressEngine(this::result);
    monitor =
        new Monitor(Monitor.providers(), settings, db, notifier, stress::sample, stress::running);
    db.event(new Event(System.currentTimeMillis(), "INFO", "SystemPulse · " + t("online")), false);
  }

  private void result(TestResult r) {
    db.result(r);
    String level =
        r.reason().equals("passed") ? "INFO" : r.reason().equals("manual") ? "WARN" : "ERROR";
    LOG.info("Stress {}: {} {}", r.plan().kind(), r.reason(), r.errors());
    notifier.emit("stress", level, t(r.plan().kind().name()) + " · " + t(r.reason()), true);
  }

  public void error(Throwable e) {
    LOG.error("SystemPulse", e);
    if (settings != null && !settings.flag("notify", true)) return;
    if (settings != null && !settings.flag("notify.error", true)) return;
    notice.set(
        new Event(
            System.currentTimeMillis(),
            "ERROR",
            t("error") + " · " + e.getClass().getSimpleName()));
  }

  public void save() {
    db.save(settings.copy());
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) return;
    stress.close();
    monitor.close();
    io.shutdown();
    try {
      if (!io.awaitTermination(8, TimeUnit.SECONDS)) io.shutdownNow();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      io.shutdownNow();
    }
    save();
    db.close();
  }
}
