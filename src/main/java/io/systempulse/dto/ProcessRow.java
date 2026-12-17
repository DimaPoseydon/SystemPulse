package io.systempulse.dto;

/** Byte totals and rates are distinct. A missing counter or first sample has no rate. */
public record ProcessRow(
    int pid,
    String name,
    Double cpu,
    long bytes,
    long read,
    long written,
    String state,
    int parent,
    int threads,
    long start,
    Double readRate,
    Double writeRate,
    boolean app) {
  public boolean sameProcess(ProcessRow other) {
    return other != null
        && pid == other.pid
        && start > 0
        && start == other.start
        && name.equals(other.name);
  }

  public boolean busy() {
    return cpu != null && cpu >= 0.1
        || readRate != null && readRate > 0
        || writeRate != null && writeRate > 0;
  }
}
