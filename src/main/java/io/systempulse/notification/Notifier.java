package io.systempulse.notification;

import static io.systempulse.util.Text.*;

import io.systempulse.config.Settings;
import io.systempulse.dto.Snapshot;
import io.systempulse.repository.Repository;
import io.systempulse.repository.Repository.Event;
import java.util.*;
import java.util.function.Consumer;

public final class Notifier {
  private final Map<String, Long> sent = new HashMap<>();
  private final Repository repo;
  private final Settings settings;
  private final Consumer<Event> listener;
  private final Set<String> previouslyMeasured = new HashSet<>();

  public Notifier(Settings settings, Repository repo, Consumer<Event> listener) {
    this.settings = settings;
    this.repo = repo;
    this.listener = listener;
  }

  public synchronized void emit(String key, String level, String message, boolean force) {
    long now = System.currentTimeMillis();
    sent.values().removeIf(t -> now - t > 300000);
    if (!force && sent.containsKey(key)) return;
    sent.put(key, now);
    var event = new Event(now, level, message);
    boolean alert =
        settings.flag("notify", true) && settings.flag("notify." + key.split("\\.")[0], true);
    repo.event(event, alert);
    if (alert) listener.accept(event);
  }

  public void evaluate(Snapshot s) {
    for (var m : s.readings().values()) {
      if (m.value() == null) continue;
      double v = m.value();
      String category = null;
      if (m.unit().equals("°C") && v >= settings.limit(m.group())) category = "heat";
      else if (m.id().equals("cpu.load") && v >= settings.number("highCpu", 95, 10, 100))
        category = "cpu";
      else if (m.id().equals("ram.load") && v >= settings.number("highRam", 90, 10, 100))
        category = "ram";
      else if (m.id().startsWith("disk.fill.") && 100 - v < settings.number("lowDisk", 10, 1, 50))
        category = "space";
      else if (m.id().endsWith("Errors") && v > 0) category = "smart";
      if (category != null)
        emit(
            category + "." + m.group(),
            category.equals("cpu") ? "WARN" : "ERROR",
            t(category) + " · " + m.name() + " " + m.display(),
            false);
    }
    if (s.facts().stream().anyMatch(x -> x.value().equals("@smartWarning")))
      emit("smart", "ERROR", t("smartWarning"), false);
    List<String> lost = new ArrayList<>();
    for (String key : List.of("cpu.temp", "gpu.temp", "disk.temp")) {
      if (s.value(key) == null) {
        if (previouslyMeasured.remove(key))
          lost.add(s.readings().containsKey(key) ? s.readings().get(key).name() : key);
      } else previouslyMeasured.add(key);
    }
    if (!lost.isEmpty()) emit("missing", "WARN", t("na") + " · " + String.join(", ", lost), false);
  }
}
