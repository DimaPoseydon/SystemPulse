package io.systempulse.controller;

import static io.systempulse.util.Text.t;

import io.systempulse.dto.Snapshot;
import io.systempulse.model.Fact;
import io.systempulse.model.Reading;
import java.util.*;
import java.util.stream.Collectors;

/** Short, human-readable device cards. Raw readings stay available on the Sensors page. */
final class DeviceSummary {
  static final List<String> GROUPS =
      List.of("cpu", "gpu", "ram", "disk", "board", "net", "battery", "system");
  private final List<Fact> input;
  private final List<Fact> rows = new ArrayList<>();
  private final String group;

  private DeviceSummary(Snapshot s, String group) {
    this.group = group;
    input = s.facts().stream().filter(f -> group.equals(f.group())).toList();
  }

  static boolean useful(String text) {
    if (text == null || text.isBlank()) return false;
    String value = text.strip().toLowerCase(Locale.ROOT);
    return !Set.of(
                "@na",
                "@restricted",
                "@nogpu",
                "@nobattery",
                "@nosmart",
                "unknown",
                "unknown unknown",
                "n/a",
                "unavailable",
                "none",
                "null",
                "-",
                "default string",
                "system product name",
                "system manufacturer system product name")
            .contains(value)
        && !value.contains("to be filled by o.e.m.");
  }

  static boolean important(Reading r) {
    String id = r.id();
    return !id.startsWith("cpu.thread.")
        && !id.startsWith("cpu.core.")
        && !id.contains(".lhm.")
        && !id.equals("ram.heap")
        && (r.value() != null || id.equals("cpu.temp") || id.equals("cpu.load"));
  }

  private void add(String label, String value) {
    if (useful(value)) rows.add(new Fact(group, label, value));
  }

  private String get(String label) {
    return input.stream()
        .filter(f -> f.label().equals(label) && useful(f.value()))
        .map(Fact::value)
        .findFirst()
        .orElse("");
  }

  private List<String> values(String prefix) {
    return input.stream()
        .filter(f -> f.label().startsWith(prefix + "#") && useful(f.value()))
        .map(Fact::value)
        .toList();
  }

  private void simple(String... labels) {
    for (String label : labels) add(label, get(label));
  }

  private void graphics() {
    List<String> cards = new ArrayList<>();
    String name = "";
    for (Fact f : input) {
      if (f.label().equals("gpuModel") && useful(f.value())) {
        name = f.value();
        cards.add(name);
      } else if (f.label().equals("VRAM") && !name.isEmpty() && useful(f.value())) {
        cards.set(cards.size() - 1, name + "  ·  " + f.value());
      }
    }
    if (cards.isEmpty()) {
      for (Fact f : input)
        if (f.label().startsWith("driver#") && useful(f.label().substring(7)))
          cards.add(f.label().substring(7));
    }
    add("model", String.join("\n", cards));
    var drivers = values("driver");
    add(
        "driver",
        drivers.isEmpty() ? get("driver") : String.join(" · ", new LinkedHashSet<>(drivers)));
  }

  private void network() {
    var active = new LinkedHashSet<String>();
    String name = "";
    boolean up = false;
    for (Fact f : input) {
      if (f.label().startsWith("adapter#")) {
        name = f.value();
        up = false;
      } else if (f.label().equals("status") && f.value().equals("@up") && useful(name)) {
        active.add(name);
        up = true;
      } else if (f.label().equals("link") && up && useful(f.value())) {
        active.remove(name);
        active.add(name + "  ·  " + f.value());
      }
    }
    add("adapter", String.join("\n", active));
  }

  private void memory() {
    add("capacity", get("ramTotal"));
    simple("available");
    var modules =
        values("module").stream()
            .map(
                s ->
                    Arrays.stream(s.split(" · "))
                        .filter(DeviceSummary::useful)
                        .collect(Collectors.joining(" · ")))
            .filter(DeviceSummary::useful)
            .collect(Collectors.groupingBy(s -> s, LinkedHashMap::new, Collectors.counting()));
    add(
        "modules",
        modules.entrySet().stream()
            .map(e -> (e.getValue() > 1 ? e.getValue() + " × " : "") + e.getKey())
            .collect(Collectors.joining("\n")));
  }

  private void storage() {
    var drives = values("drive");
    var sized = drives.stream().filter(v -> v.contains(" · ")).toList();
    var entries = sized.isEmpty() ? drives : sized;
    add(
        "drive",
        entries.stream()
            .map(
                name ->
                    Arrays.stream(name.split(" · "))
                        .filter(DeviceSummary::useful)
                        .collect(Collectors.joining(" · ")))
            .filter(DeviceSummary::useful)
            .collect(Collectors.joining("\n")));
    add("osUsage", get("space"));
    var health = values("health");
    if (health.contains("@smartWarning")) add("health", "@smartWarning");
    else if (health.contains("@healthy")
        && health.size() >= entries.size()
        && input.stream()
            .filter(f -> f.label().startsWith("health#"))
            .allMatch(f -> f.value().equals("@healthy"))) add("health", "@healthy");
  }

  static List<Fact> facts(Snapshot s, String key) {
    DeviceSummary d = new DeviceSummary(s, key);
    switch (key) {
      case "cpu" -> {
        d.add("model", d.get("cpuModel"));
        if (!d.get("cores").isEmpty() && !d.get("threads").isEmpty())
          d.add("coresThreads", d.get("cores") + " / " + d.get("threads"));
        else d.simple("cores", "threads");
        if (s.time() > 0) d.add("temperature", CpuTemperature.display(s));
      }
      case "gpu" -> d.graphics();
      case "ram" -> d.memory();
      case "disk" -> d.storage();
      case "net" -> d.network();
      case "board" -> d.simple("vendor", "model", "BIOS / UEFI");
      case "system" -> {
        d.add("osShort", d.get("osShort").isEmpty() ? d.get("os") : d.get("osShort"));
        d.simple("machine");
      }
      case "battery" -> {
        d.simple("model", "status");
        for (String suffix : List.of(".level", ".wear"))
          s.readings().values().stream()
              .filter(
                  r ->
                      r.id().startsWith("battery.") && r.id().endsWith(suffix) && r.value() != null)
              .findFirst()
              .ifPresent(r -> d.add(suffix.equals(".level") ? "charge" : "wear", r.display()));
      }
      default -> {}
    }
    return List.copyOf(d.rows);
  }

  static Map<String, List<Fact>> cards(Snapshot s, String query) {
    String q = query.strip().toLowerCase(Locale.ROOT);
    var result = new LinkedHashMap<String, List<Fact>>();
    for (String group : GROUPS) {
      var facts = facts(s, group);
      if (!facts.isEmpty()
          && (q.isEmpty()
              || t(group).toLowerCase(Locale.ROOT).contains(q)
              || facts.stream()
                  .anyMatch(
                      f ->
                          (t(f.label()) + " " + f.display()).toLowerCase(Locale.ROOT).contains(q))))
        result.put(group, facts);
    }
    return result;
  }
}
