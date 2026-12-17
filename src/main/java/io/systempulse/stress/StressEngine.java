package io.systempulse.stress;

import static io.systempulse.stress.TestResult.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.exception.UnsafeTestException;
import io.systempulse.safety.Guard;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class StressEngine implements AutoCloseable {
  private final ScheduledExecutorService watchdog =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("safety-watchdog").factory());
  private final Consumer<TestResult> finished;

  @FunctionalInterface
  interface Worker {
    void load(
        TestPlan p,
        int index,
        long start,
        java.util.function.BooleanSupplier active,
        java.util.function.IntConsumer heartbeat)
        throws Exception;
  }

  private final Worker work;
  private volatile Run run;
  private volatile boolean closed;

  public record Trace(
      TestPlan plan, long start, String reason, int elapsed, List<Sample> samples) {}

  private Trace lastTrace;
  private TestResult completed;

  public synchronized TestResult completed() {
    return completed;
  }

  public synchronized Trace trace() {
    return run == null
        ? lastTrace
        : new Trace(run.plan, run.start, null, elapsed(), List.copyOf(run.live));
  }

  private static final class Run {
    final TestPlan plan;
    final Snapshot initial;
    final long start = System.currentTimeMillis(), nanos = System.nanoTime();
    long lastSeen = nanos, lastLogged;
    Sample recent;
    final ExecutorService pool;
    final java.util.concurrent.atomic.AtomicLongArray progress;
    final java.util.concurrent.atomic.LongAdder batches =
        new java.util.concurrent.atomic.LongAdder();
    long previousCount, previousTime = nanos;
    final List<Sample> samples = new ArrayList<>();
    final Deque<Sample> live = new ArrayDeque<>();
    final Set<String> missing;
    final List<String> errors = new ArrayList<>();
    final Map<String, DoubleSummaryStatistics> temps = new LinkedHashMap<>();
    final Map<String, String> sources = new HashMap<>();

    Run(TestPlan p, Snapshot s) {
      initial = s;
      plan = p;
      progress = new java.util.concurrent.atomic.AtomicLongArray(p.threads());
      pool =
          Executors.newFixedThreadPool(
              p.gpu() || p.disk() ? 1 : p.threads(),
              Thread.ofPlatform()
                  .daemon()
                  .priority(Thread.NORM_PRIORITY - 1)
                  .name("load-", 0)
                  .factory());
      missing = Guard.missing(p, s);
      track(s);
    }

    void track(Snapshot s) {
      for (String id : Guard.requiredSensors(plan)) {
        if (!Guard.measured(s, id)) continue;
        missing.remove(id);
        var source = s.readings().get(id).source();
        var previous = sources.putIfAbsent(id, source);
        if (previous != null && !previous.equals(source)) throw new UnsafeTestException("lost");
      }
    }

    void collect(Snapshot s, boolean force) {
      Map<String, Double> values = new LinkedHashMap<>();
      for (String key :
          List.of(
              "cpu.load",
              "cpu.temp",
              "cpu.freq",
              "cpu.power",
              "ram.load",
              "gpu.load",
              "gpu.temp",
              "gpu.power",
              "gpu.freq",
              "disk.temp",
              "disk.busy",
              "disk.read",
              "disk.write",
              "disk.mount." + plan.drive())) {
        Double value = s.value(key);
        if (value == null) continue;
        values.put(key, value);
        if (key.endsWith(".temp") || key.startsWith("disk.mount."))
          temps.computeIfAbsent(key, k -> new DoubleSummaryStatistics()).accept(value);
      }
      long now = System.nanoTime(), count = batches.sum();
      if (recent != null && now > previousTime && count > 0)
        values.put("test.batchesPerSecond", (count - previousCount) * 1e9 / (now - previousTime));
      previousTime = now;
      previousCount = count;
      recent = new Sample(s.time(), Map.copyOf(values));
      live.addLast(recent);
      while (live.size() > 150 || s.time() - live.getFirst().time() > 120000) live.removeFirst();
      if (force || s.time() - lastLogged >= plan.logSeconds() * 1000L) {
        samples.add(recent);
        lastLogged = s.time();
      }
    }
  }

  public StressEngine(Consumer<TestResult> finished) {
    this(finished, Workloads::run);
  }

  StressEngine(Consumer<TestResult> finished, Worker work) {
    this.finished = finished;
    this.work = work;
    watchdog.scheduleWithFixedDelay(this::check, 100, 100, TimeUnit.MILLISECONDS);
  }

  public boolean running() {
    return run != null;
  }

  public int elapsed() {
    var r = run;
    return r == null ? 0 : (int) ((System.nanoTime() - r.nanos) / 1000000000L);
  }

  public TestPlan active() {
    var r = run;
    return r == null ? null : r.plan;
  }

  public void start(TestPlan plan, Snapshot s, boolean confirmed) {
    start(plan, s, confirmed, Set.of());
  }

  public synchronized void start(
      TestPlan plan, Snapshot s, boolean confirmed, Set<String> acknowledged) {
    if (!confirmed || closed || running()) throw new IllegalStateException("blocked");
    Guard.check(plan, s, true, System.currentTimeMillis(), acknowledged);
    if (plan.disk()) {
      Guard.diskRoot(plan);
      Guard.check(plan, s, true, System.currentTimeMillis(), acknowledged);
    }
    Run r = new Run(plan, s);
    run = r;
    r.collect(s, true);
    try {
      for (int i = 0; i < (plan.gpu() || plan.disk() ? 1 : plan.threads()); i++) {
        final int worker = i;
        r.pool.execute(
            () -> {
              try {
                work.load(
                    plan,
                    worker,
                    r.nanos,
                    () -> run == r,
                    count -> {
                      r.batches.add(count);
                      r.progress.set(worker, System.nanoTime());
                    });
              } catch (Throwable ex) {
                fail(r, ex);
              }
            });
      }
    } catch (Throwable ex) {
      fail(r, ex);
    }
  }

  private synchronized void fail(Run r, Throwable ex) {
    if (run != r) return;
    r.errors.add(ex.getClass().getSimpleName() + " " + Objects.toString(ex.getMessage(), ""));
    stop(ex instanceof UnsafeTestException ? ex.getMessage() : "failed");
  }

  public synchronized void sample(Snapshot s) {
    Run r = run;
    if (r == null || s.time() <= r.recent.time()) return;
    try {
      Guard.check(r.plan, s, false, System.currentTimeMillis(), r.missing);
      r.track(s);
      r.lastSeen = System.nanoTime();
      r.collect(s, false);
    } catch (Throwable ex) {
      r.collect(s, true);
      fail(r, ex);
    }
  }

  private synchronized void check() {
    var r = run;
    if (r == null) return;
    long now = System.nanoTime();
    if (now - r.lastSeen > TimeUnit.MILLISECONDS.toNanos(Guard.MAX_AGE_MS)) stop("timeout");
    else {
      for (int i = 0; i < r.progress.length(); i++) {
        long t = r.progress.get(i);
        if (now - (t == 0 ? r.nanos : t) > 4_000_000_000L) {
          stop("workerTimeout");
          return;
        }
      }
      if (now - r.nanos >= r.plan.seconds() * 1000000000L) {
        for (int i = 0; i < r.progress.length(); i++) {
          if (r.progress.get(i) == 0) {
            stop("workerTimeout");
            return;
          }
        }
        stop("passed");
      }
    }
  }

  public synchronized void stop(String reason) {
    var r = run;
    if (r == null) return;
    lastTrace = new Trace(r.plan, r.start, reason, elapsed(), List.copyOf(r.live));
    run = null;
    r.pool.shutdownNow();
    if (r.plan.gpu()) GpuTask.halt();
    if (r.recent != null && r.lastLogged != r.recent.time()) r.samples.add(r.recent);
    Map<String, Summary> temperatures = new LinkedHashMap<>();
    r.temps.forEach(
        (key, stat) ->
            temperatures.put(key, new Summary(stat.getMin(), stat.getAverage(), stat.getMax())));
    var result =
        new TestResult(
            r.plan,
            r.start,
            System.currentTimeMillis(),
            reason,
            List.copyOf(r.errors),
            r.initial.facts(),
            List.copyOf(r.samples),
            temperatures);
    completed = result;
    finished.accept(result);
  }

  @Override
  public synchronized void close() {
    closed = true;
    stop("closing");
    watchdog.shutdownNow();
  }
}
