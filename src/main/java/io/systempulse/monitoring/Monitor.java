package io.systempulse.monitoring;

import io.systempulse.config.Settings;
import io.systempulse.dto.Snapshot;
import io.systempulse.hardware.*;
import io.systempulse.hardware.provider.*;
import io.systempulse.notification.Notifier;
import io.systempulse.repository.Repository;
import io.systempulse.safety.Guard;
import io.systempulse.security.Windows;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.slf4j.*;

public final class Monitor implements AutoCloseable {
  private static final Logger LOG = LoggerFactory.getLogger(Monitor.class);
  private final ScheduledExecutorService executor =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("safety-sampling").factory());
  private final VitalSigns vitals = new VitalSigns();
  private final List<Slot> slots;
  private final Settings config;
  private final Repository db;
  private final Notifier notifier;
  private final Consumer<Snapshot> listener;
  private final BooleanSupplier running;
  public final History history = new History();
  private volatile Snapshot last = Snapshot.empty();
  private volatile boolean closed, stressVisible;
  private volatile long next;
  private final Object publication = new Object();
  private long lastStart, save;

  public static List<HardwareSensorProvider> providers() {
    List<HardwareSensorProvider> list = new ArrayList<>();
    // OSHI also queries Windows while constructing the hardware layer.
    list.add(
        new HardwareSensorProvider() {
          private OshiProvider delegate;

          public void sample(Frame frame) {
            if (delegate == null) delegate = new OshiProvider();
            delegate.sample(frame);
          }
        });
    list.add(new ProcessProvider());
    if (Windows.HOST) {
      list.add(new WindowsProvider());
      list.add(new EmbeddedSensors());
    } else list.add(new NvidiaProvider());
    ServiceLoader.load(HardwareSensorProvider.class).forEach(list::add);
    return list;
  }

  public Monitor(
      List<HardwareSensorProvider> providers,
      Settings config,
      Repository db,
      Notifier notifier,
      Consumer<Snapshot> listener,
      BooleanSupplier running) {
    this.config = config;
    this.db = db;
    this.notifier = notifier;
    this.listener = listener;
    this.running = running;
    slots = providers.stream().map(Slot::new).toList();
  }

  private volatile boolean processesVisible;

  public void processView(boolean visible) {
    processesVisible = visible;
    if (visible) refresh();
  }

  private boolean rapid() {
    return stressVisible || processesVisible || running.getAsBoolean();
  }

  // A slow call can occupy only its own worker, with no pending request queue.
  private final class Slot {
    final HardwareSensorProvider provider;
    final ScheduledExecutorService worker;
    volatile Frame data;
    Frame published;
    volatile long due;
    long started;

    Slot(HardwareSensorProvider provider) {
      this.provider = provider;
      String name = provider.getClass().getSimpleName();
      worker =
          Executors.newSingleThreadScheduledExecutor(
              Thread.ofPlatform()
                  .daemon()
                  .name("sensor-" + (name.isEmpty() ? "OSHI" : name))
                  .factory());
    }

    void update() {
      long now = System.nanoTime();
      if (closed || (now < due && (!rapid() || now - started < 900_000_000L))) return;
      started = now;
      due = now + (rapid() ? 900_000_000L : config.interval() * 1_000_000_000L);
      Frame frame = new Frame();
      try {
        frame.processView = processesVisible;
        provider.sample(frame);
        if (!closed) data = frame;
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      } catch (Exception | LinkageError ex) {
        if (!closed) failure(provider.getClass().getSimpleName(), ex);
      }
    }
  }

  // Use the start time of the hardware read. A late reply cannot renew an expired sensor.
  static void merge(Frame target, Frame source, long nowNanos) {
    if (source == null) return;
    target.facts.addAll(source.facts);
    if (nowNanos - source.nanos > TimeUnit.MILLISECONDS.toNanos(Guard.MAX_AGE_MS)) return;
    if (!source.processes.isEmpty()) target.processes = source.processes;
    source.values.forEach(
        (key, reading) -> {
          if (reading.value() != null) target.values.put(key, reading);
          else target.values.putIfAbsent(key, reading);
        });
  }

  public void start() {
    for (var slot : slots)
      slot.worker.scheduleWithFixedDelay(slot::update, 0, 100, TimeUnit.MILLISECONDS);
    executor.scheduleWithFixedDelay(this::poll, 100, 100, TimeUnit.MILLISECONDS);
  }

  public Snapshot latest() {
    return last;
  }

  /** Called on the service I/O thread after the confirmation dialog, never on JavaFX. */
  public Snapshot forStart() {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Guard.MAX_AGE_MS);
    synchronized (publication) {
      Snapshot before = last;
      refresh();
      while (!closed && last == before) {
        long left = deadline - System.nanoTime();
        if (left <= 0) break;
        try {
          TimeUnit.NANOSECONDS.timedWait(publication, left);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return Snapshot.empty();
        }
      }
      return closed || last == before ? Snapshot.empty() : last;
    }
  }

  public void stressView(boolean visible) {
    stressVisible = visible;
    if (visible) refresh();
  }

  public void refresh() {
    for (var slot : slots) slot.due = 0;
    next = 0;
  }

  private void poll() {
    long now = System.nanoTime();
    if (closed) return;
    if (now < next && (!rapid() || now - lastStart < 1_000_000_000L)) {
      // With long idle intervals a slow reply may arrive just after the scheduled
      // tick and otherwise expire before the next one.
      boolean late =
          !rapid()
              && now - lastStart >= 500_000_000L
              && slots.stream()
                  .anyMatch(
                      slot ->
                          slot.data != null
                              && slot.published != slot.data
                              && (slot.published == null || config.interval() >= 4));
      if (!late) return;
    }
    lastStart = now;
    next = now + (rapid() ? 1 : config.interval()) * 1_000_000_000L;
    try {
      Frame frame = new Frame();
      for (var slot : slots) {
        slot.published = slot.data;
        merge(frame, slot.published, System.nanoTime());
      }
      vitals.sample(frame);
      if (closed) return;
      Snapshot s = frame.snapshot();
      synchronized (publication) {
        last = s;
        publication.notifyAll();
      }
      listener.accept(s);
      history.accept(s);
      notifier.evaluate(s);
      if (save == 0 || now >= save) {
        db.record(s, config.days());
        save = now + config.number("record", 10, 1, 300) * 1_000_000_000L;
      }
    } catch (Exception | LinkageError ex) {
      if (!closed) failure("Monitor", ex);
    }
  }

  private void failure(String label, Throwable ex) {
    LOG.warn("Provider {}", label, ex);
    notifier.emit("error." + label, "ERROR", label + " · " + ex.getClass().getSimpleName(), false);
  }

  public boolean stopped() {
    return executor.isTerminated() && slots.stream().allMatch(s -> s.worker.isTerminated());
  }

  @Override
  public void close() {
    closed = true;
    synchronized (publication) {
      publication.notifyAll();
    }
    executor.shutdownNow();
    for (var slot : slots) {
      slot.worker.shutdownNow();
      try {
        slot.provider.close();
      } catch (Exception ex) {
        LOG.warn("Provider close", ex);
      }
    }
    try {
      long until = System.nanoTime() + 4_000_000_000L;
      executor.awaitTermination(4, TimeUnit.SECONDS);
      for (var slot : slots)
        slot.worker.awaitTermination(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
