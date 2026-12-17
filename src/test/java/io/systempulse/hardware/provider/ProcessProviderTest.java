package io.systempulse.hardware.provider;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.hardware.provider.ProcessProvider.Counters;
import org.junit.jupiter.api.Test;

class ProcessProviderTest {
  private Counters item(long start, long cpu, long read, long write) {
    return new Counters(90, "editor.exe", start, 32, 12, cpu, 128L << 20, read, write, "APP", true);
  }

  @Test
  void ratesArePerSecondAndCpuIsNormalized() {
    var p =
        ProcessProvider.row(
            item(200, 2_000_000_000L, 4500, 500), item(200, 0, 500, 500), 2_000_000_000L, 4);
    assertEquals(25d, p.cpu());
    assertEquals(2000d, p.readRate());
    assertEquals(0d, p.writeRate());
    assertTrue(p.busy());
  }

  @Test
  void recycledPidAndResetCountersNeverInheritHistory() {
    var old = item(200, 0, 4000, 3000);
    var first = ProcessProvider.row(old, null, 1, 1);
    var second = ProcessProvider.row(item(201, 500, 500, 9000), old, 100, 1);
    assertFalse(second.sameProcess(first));
    assertNull(second.readRate());
    assertNull(second.writeRate());
    assertNull(second.cpu());
    assertFalse(second.busy());
    var reset = ProcessProvider.row(item(200, 500, 500, 500), old, 100, 1);
    assertNull(reset.writeRate());
    assertNull(reset.readRate());
    assertTrue(reset.sameProcess(first));
  }

  @Test
  void backgroundOrUnknownProcessCannotReceiveWindowActions() {
    var p = ProcessProvider.row(item(0, 0, -1, -1), null, 1, 1);
    assertFalse(WinProcesses.allowed(p));
    var other = new Counters(90, "test.exe", 20, 0, 5, 0, 100, 0, 0, "BACKGROUND", false);
    assertFalse(WinProcesses.allowed(ProcessProvider.row(other, null, 1, 1)));
  }

  @Test
  void mirroredCumulativeTimesDoNotTurnIntoFictitiousLoads() {
    var samples = new java.util.LinkedHashMap<Integer, Counters>();
    for (int pid = 1; pid <= 5; pid++)
      samples.put(
          pid, new Counters(pid, "app" + pid, 100 + pid, 1, 1, 500 + pid, 77, 5, 4, "APP", true));
    WinProcesses.rejectMirroredTimes(samples, 1, 502, 504);
    assertEquals(502, samples.get(2).cpuNanos());
    WinProcesses.rejectMirroredTimes(samples, 1, 500, 510);
    assertEquals(501, samples.get(1).cpuNanos());
    assertEquals(-1, samples.get(2).cpuNanos());
    assertEquals(77, samples.get(2).memory());
  }
}
