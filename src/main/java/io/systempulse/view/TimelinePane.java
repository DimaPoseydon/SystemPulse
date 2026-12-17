package io.systempulse.view;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.config.Settings;
import io.systempulse.dto.Snapshot;
import io.systempulse.model.Reading;
import io.systempulse.monitoring.History;
import io.systempulse.monitoring.History.Point;
import io.systempulse.repository.Repository;
import java.util.*;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

public final class TimelinePane extends VBox {
  private static final int[] MINUTES = {1, 5, 15, 60, 1440};
  private final Plot plot;
  private final HBox ranges = row(1);
  private final Label stats = label("", "small muted");
  private final Button pause;
  private final History history;
  private final Repository repo;
  private final Settings settings;
  private final boolean archived, overview;
  private final List<Reading> chosen = new ArrayList<>();
  private long latest, end, cleared, revision;
  private int index;
  private boolean frozen;

  public TimelinePane(
      Repository repo, History history, Settings settings, boolean archived, boolean overview) {
    this.repo = repo;
    this.history = history;
    this.settings = settings;
    this.archived = archived;
    this.overview = overview;
    plot = new Plot(overview ? 184 : 246, false);
    style(this, "panel");
    setSpacing(13);
    index = archived ? 2 : 0;
    pause = tool("pause", "pause", this::pause);
    style(ranges, "segments");
    ranges.setAlignment(Pos.CENTER);
    for (int i = 0; i < 5; i++) {
      int pos = i, m = MINUTES[i];
      ranges
          .getChildren()
          .add(
              button(
                  (m >= 60 ? m / 60 : m) + " " + t(m >= 60 ? "hour" : "minute"),
                  null,
                  "segment",
                  () -> {
                    index = pos;
                    end = latest;
                    redraw();
                  }));
    }
    var header =
        row(
            8,
            label(t(overview ? "workload" : archived ? "history" : "watch"), "h2"),
            gap(),
            ranges,
            pause);
    if (!overview) {
      header
          .getChildren()
          .addAll(
              tool("back", "back", () -> pan(-duration() / 2)),
              tool("next", "next", () -> pan(duration() / 2)));
      if (!archived)
        header
            .getChildren()
            .add(
                tool(
                    "clear",
                    "clear",
                    () -> {
                      cleared = latest + 1;
                      redraw();
                    }));
    }
    getChildren().add(header);
    if (overview) {
      HBox legend = row(18);
      for (String s : List.of("cpu", "ram", "gpu")) {
        var box = new CheckBox(s.toUpperCase(Locale.ROOT));
        box.setSelected(true);

        String id = s + ".load";
        var m = new Reading(id, s + "Load", "%", null, "", null);
        chosen.add(m);
        box.setOnAction(
            e -> {
              if (box.isSelected()) chosen.add(m);
              else chosen.remove(m);
              redraw();
            });
        var dot = Ui.dot(s);
        box.setGraphic(dot);
        legend.getChildren().add(box);
      }
      getChildren().add(legend);
    }
    getChildren().add(plot);
    if (!overview)
      getChildren().addAll(stats, label(t(archived ? "historyHint" : "drag"), "muted small"));
    plot.navigate(
        step -> {
          index = Math.clamp(index + step, 0, 4);
          redraw();
        },
        this::pan);
  }

  private long duration() {
    return MINUTES[index] * 60000L;
  }

  private void pause() {
    frozen = !frozen;
    pause.setGraphic(icon(frozen ? "resume" : "pause", 17));
    pause.setAccessibleText(t(frozen ? "resume" : "pause"));
    if (!frozen) end = latest;
    redraw();
  }

  private void pan(long delta) {
    end = Math.max(duration(), Math.min(latest, end + delta));
    if (end < latest && !frozen) pause();
    else redraw();
  }

  public void select(Reading m) {
    chosen.clear();
    if (m != null) chosen.add(m);
    redraw();
  }

  public void tick(Snapshot s) {
    latest = s.time();
    if (!frozen) {
      end = latest;
      redraw();
    }
  }

  private void redraw() {
    for (int i = 0; i < 5; i++) {
      var n = ranges.getChildren().get(i);
      n.getStyleClass().remove("active");
      if (i == index) n.getStyleClass().add("active");
    }
    long token = ++revision, from = end - duration(), to = end;
    if (to <= 0 || chosen.isEmpty()) {
      plot.data(List.of(), 0, 1, "", 0);
      stats.setText("");
      return;
    }
    var m = chosen.getFirst();
    double limit = m.unit().equals("°C") ? settings.limit(m.group()) : 0;
    Map<String, Plot.Line> lines = new LinkedHashMap<>();
    for (Reading item : chosen) {
      var live =
          history.points(item.id()).stream()
              .filter(p -> p.time() >= Math.max(from, cleared) && p.time() <= to)
              .toList();
      var line = new Plot.Line(item.name(), item.group(), live);
      lines.put(item.id(), line);
      if (archived || index > 1 || frozen && to < latest - 60000) {
        repo.trace(item.id(), Math.max(from, cleared), to)
            .thenAccept(
                data ->
                    Platform.runLater(
                        () -> {
                          if (token != revision) return;
                          var merged = new ArrayList<Point>();
                          long cutoff =
                              archived || live.isEmpty() ? Long.MAX_VALUE : live.getFirst().time();
                          for (var p : data) if (p.time() < cutoff) merged.add(p);
                          if (!archived) merged.addAll(live);
                          lines.put(item.id(), new Plot.Line(item.name(), item.group(), merged));
                          show(lines, from, to, m, limit);
                        }));
      }
    }
    if (!archived) show(lines, from, to, m, limit);
  }

  private void show(Map<String, Plot.Line> lines, long from, long to, Reading m, double limit) {
    plot.data(List.copyOf(lines.values()), from, to, m.unit(), limit);
    var s =
        lines.values().iterator().next().data().stream()
            .mapToDouble(Point::value)
            .summaryStatistics();
    stats.setText(
        time(from, "dd.MM HH:mm:ss")
            + "  –  "
            + time(to, "dd.MM HH:mm:ss")
            + "     "
            + (s.getCount() == 0
                ? t("na")
                : t("min")
                    + "  "
                    + num(s.getMin())
                    + "     "
                    + t("avg")
                    + "  "
                    + num(s.getAverage())
                    + "     "
                    + t("max")
                    + "  "
                    + num(s.getMax())
                    + "  "
                    + m.unit()));
  }
}
