package io.systempulse.stress;

import static java.nio.file.StandardOpenOption.*;

import io.systempulse.hardware.WinKernels;
import io.systempulse.safety.Guard;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32C;

final class Workloads {
  private Workloads() {}

  @FunctionalInterface
  interface Job extends AutoCloseable {
    void batch() throws Exception;

    @Override
    default void close() throws Exception {
      /* no resources for CPU computations */
    }
  }

  static void run(
      TestPlan plan,
      int worker,
      long start,
      BooleanSupplier active,
      java.util.function.IntConsumer heartbeat)
      throws Exception {
    try (Job job = create(plan, worker)) {
      while (active.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
        long now = System.nanoTime();
        double ramp = Math.min(1, 0.35 + 0.65 * (now - start) / 2e9);
        double duty = plan.intensity() * .01 * ramp;
        long busy = (long) (TimeUnit.MILLISECONDS.toNanos(40) * duty);
        int count = 0;
        do {
          job.batch();
          count++;
        } while (active.getAsBoolean()
            && System.nanoTime() - now < busy
            && !Thread.currentThread().isInterrupted());
        heartbeat.accept(count);
        long spent = System.nanoTime() - now;
        long cycle = Math.max(40_000_000L, (long) (spent / duty));
        if (active.getAsBoolean())
          LockSupport.parkNanos(Math.clamp(cycle - spent, 0, 500_000_000L));
      }
    }
  }

  private static Job create(TestPlan p, int worker) throws Exception {
    return switch (p.kind()) {
      case CPU -> new IntegerTask();
      case FPU -> floatingPoint(worker);
      case RAM -> memory(p, worker);
      case DISK -> new DiskTask(p);
      case GPU -> new GpuTask();
      case COMBINED, STABILITY ->
          new Job() {
            final Job[] phases = {new IntegerTask(), floatingPoint(worker), memory(p, worker)};
            int phase = worker % 3;

            public void batch() throws Exception {
              if (p.kind() == TestPlan.Kind.COMBINED) {
                for (Job job : phases) job.batch();
              } else {
                phases[phase].batch();
                phase = (phase + 1) % 3;
              }
            }
          };
    };
  }

  private static Job memory(TestPlan p, int i) {
    long total = p.memoryMiB() * 1048576L;
    int n = (int) (total / p.threads() + (i < total % p.threads() ? 1 : 0));
    return new MemoryTask(n);
  }

  private static final class IntegerTask implements Job {
    private volatile long state = 0x5EED321DCBA98765L;

    public void batch() {
      // Independent chains fill more execution ports than a single recurrence.
      long original = state;
      long a = original, b = ~original, c = original ^ 0xDEADBEEF12345678L, d = -original;
      for (int i = 1; i <= 32768; i++) {
        a = Long.rotateLeft(a + i, 17) ^ 0xDEADBEEF12345678L;
        b = Long.rotateLeft(b ^ i, 31) + 0x61C8864680B583EBL;
        c = Long.rotateLeft(c - i, 23) ^ 0x9E3779B97F4A7C15L;
        d = Long.rotateLeft(d + i, 13) - 0x2545F4914F6CDD1DL;
      }
      state = a ^ b ^ c ^ d;
      for (int i = 32768; i > 0; i--) {
        a = Long.rotateRight(a ^ 0xDEADBEEF12345678L, 17) - i;
        b = Long.rotateRight(b - 0x61C8864680B583EBL, 31) ^ i;
        c = Long.rotateRight(c ^ 0x9E3779B97F4A7C15L, 23) + i;
        d = Long.rotateRight(d + 0x2545F4914F6CDD1DL, 13) - i;
      }
      if (a != original
          || b != ~original
          || c != (original ^ 0xDEADBEEF12345678L)
          || d != -original) throw new ArithmeticException("Integer mismatch");
    }
  }

  private static Job floatingPoint(int worker) {
    var api = WinKernels.API;
    if (api == null) return new FloatTask();
    return () -> {
      if (api.checkFpu(worker) != 1) throw new ArithmeticException("FPU mismatch");
    };
  }

  private static final class FloatTask implements Job {
    private volatile double x = .375;

    public void batch() {
      double value = x;
      for (int i = 0; i < 4096; i++) {
        double a = Math.sin(value), b = Math.cos(value);
        if (!(Math.abs(Math.fma(a, a, b * b) - 1) < 1e-12))
          throw new ArithmeticException("FPU mismatch");
        value = Math.sqrt(2.0 + value) + a * b;
      }
      x = value;
    }
  }

  private static final class MemoryTask implements Job {
    private final long[] words;
    private int cursor;
    private long pass;
    private static final long STEP = 0x9E3779B97F4A7C15L;

    MemoryTask(int n) {
      words = new long[(n + 7) / 8];
    }

    public void batch() {
      int end = Math.min(words.length, cursor + 65536);
      long previous = (pass - 1) * 0xD6E8FEB86659FD93L, current = pass * 0xD6E8FEB86659FD93L;
      long mismatch = 0;
      for (int i = cursor; i < end; i++) {
        if (pass > 0) mismatch |= words[i] ^ (i * STEP + previous);
        words[i] = i * STEP + current;
      }
      if (mismatch != 0) throw new ArithmeticException("RAM mismatch at block " + cursor);
      cursor = end;
      if (cursor == words.length) {
        cursor = 0;
        pass++;
      }
    }
  }

  private static final class DiskTask implements Job {
    final FileChannel file;
    static final int MIB = 1048576;
    final ByteBuffer block = ByteBuffer.allocateDirect(MIB + 4096).alignedSlice(4096);
    final TestPlan plan;
    final long[] checksums = new long[64];
    int index;
    boolean writing = true;
    final CRC32C crc = new CRC32C();

    DiskTask(TestPlan p) throws Exception {
      plan = p;
      block.limit(MIB);
      Path path = Guard.diskRoot(p).resolve(".SystemPulse-" + java.util.UUID.randomUUID() + ".tmp");
      file =
          FileChannel.open(
              path,
              CREATE_NEW,
              READ,
              WRITE,
              DELETE_ON_CLOSE,
              LinkOption.NOFOLLOW_LINKS,
              com.sun.nio.file.ExtendedOpenOption.DIRECT);
    }

    public void batch() throws Exception {
      if (index == 0) Guard.diskRoot(plan);
      block.clear().limit(MIB);
      if (writing) {
        long tag = (long) index * MIB;
        while (block.hasRemaining()) block.putLong(++tag * 0x9E3779B97F4A7C15L);
        crc.reset();
        crc.update(block.flip());
        checksums[index] = crc.getValue();
        block.rewind();
        while (block.hasRemaining()) file.write(block);
      } else {
        while (block.hasRemaining()) if (file.read(block) < 0) throw new java.io.EOFException();
        crc.reset();
        crc.update(block.flip());
        if (crc.getValue() != checksums[index])
          throw new java.io.IOException("Disk checksum mismatch");
      }
      if (++index == checksums.length) {
        if (writing) file.force(false);
        file.position(0);
        writing = false;
        index = 0;
      }
    }

    public void close() throws Exception {
      file.close();
    }
  }
}
