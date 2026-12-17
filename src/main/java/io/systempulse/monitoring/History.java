package io.systempulse.monitoring;

import io.systempulse.dto.Snapshot;
import java.util.*;

public final class History {
  private final Map<String, ArrayDeque<Point>> traces = new LinkedHashMap<>();
  private final Map<String, DoubleSummaryStatistics> statistics = new HashMap<>();
  private static final int CAPACITY = 900;

  public record Point(long time, double value) {}

  public synchronized void accept(Snapshot s) {
    s.readings()
        .forEach(
            (id, m) -> {
              if (m.value() == null || (!traces.containsKey(id) && traces.size() >= 1024)) return;
              var trace = traces.computeIfAbsent(id, k -> new ArrayDeque<>());
              if (trace.size() == CAPACITY) trace.removeFirst();
              trace.addLast(new Point(s.time(), m.value()));
              statistics.computeIfAbsent(id, k -> new DoubleSummaryStatistics()).accept(m.value());
            });
  }

  public synchronized List<Point> points(String id) {
    var q = traces.get(id);
    return q == null ? List.of() : List.copyOf(q);
  }

  public synchronized DoubleSummaryStatistics stats(String id) {
    var stats = new DoubleSummaryStatistics();
    if (statistics.containsKey(id)) stats.combine(statistics.get(id));
    return stats;
  }

  public synchronized void clear() {
    traces.clear();
    statistics.clear();
  }
}
