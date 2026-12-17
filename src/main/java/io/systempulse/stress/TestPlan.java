package io.systempulse.stress;

public record TestPlan(
    Kind kind,
    int seconds,
    int intensity,
    int threads,
    int memoryMiB,
    int cpuLimit,
    int gpuLimit,
    int diskLimit,
    int logSeconds,
    int minFreeMiB,
    int minDiskMiB,
    String drive) {
  public enum Kind {
    CPU,
    FPU,
    RAM,
    GPU,
    DISK,
    COMBINED,
    STABILITY
  }

  public boolean gpu() {
    return kind == Kind.GPU;
  }

  public boolean disk() {
    return kind == Kind.DISK;
  }

  public boolean memory() {
    return kind == Kind.RAM || kind == Kind.COMBINED || kind == Kind.STABILITY;
  }

  public void validate() {
    int maxThreads = Math.min(64, Runtime.getRuntime().availableProcessors());
    if (kind == null
        || seconds < 5
        || seconds > 3600
        || intensity < 5
        || intensity > 100
        || threads < 1
        || threads > maxThreads
        || memoryMiB < 16
        || memoryMiB > 4096
        || memory() && memoryMiB > 1024 * threads
        || (gpu() || disk()) && threads != 1
        || cpuLimit < 40
        || cpuLimit > 90
        || gpuLimit < 40
        || gpuLimit > 85
        || diskLimit < 35
        || diskLimit > 65
        || logSeconds < 1
        || logSeconds > 60
        || minFreeMiB < 512
        || minFreeMiB > 65536
        || minDiskMiB < 2048
        || minDiskMiB > 131072
        || (disk() && (drive == null || !drive.matches("[A-Z]|TEMP"))))
      throw new IllegalArgumentException("invalid");
  }
}
