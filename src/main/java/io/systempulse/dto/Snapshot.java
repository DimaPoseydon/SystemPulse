package io.systempulse.dto;

import io.systempulse.model.*;
import java.util.*;

public record Snapshot(
    long time, Map<String, Reading> readings, List<Fact> facts, List<ProcessRow> processes) {
  public Snapshot {
    readings = Collections.unmodifiableMap(new LinkedHashMap<>(readings));
    facts = List.copyOf(facts);
    processes = List.copyOf(processes);
  }

  public Double value(String id) {
    var m = readings.get(id);
    return m == null ? null : m.value();
  }

  public String fact(String key) {
    return facts.stream()
        .filter(f -> f.label().equals(key))
        .findFirst()
        .map(Fact::display)
        .orElse(io.systempulse.util.Text.t("na"));
  }

  public static Snapshot empty() {
    return new Snapshot(0, Map.of(), List.of(), List.of());
  }
}
