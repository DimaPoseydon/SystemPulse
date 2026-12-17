package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.monitoring.History.Point;
import io.systempulse.stress.StressEngine.Trace;
import io.systempulse.view.Plot;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

/** The preview uses system history. A run owns its own one-second series, including after stop. */
final class TestCharts {
  private record Metric(String id, String label, String ink) {
    Metric(String id, String label) {
      this(id, label, id);
    }
  }

  private static final Metric CPU = new Metric("cpu.load", "CPU"),
      RAM = new Metric("ram.load", "RAM"),
      GPU = new Metric("gpu.load", "GPU"),
      DISK = new Metric("disk.busy", "drive");
  private final MainController c;
  private final Plot load = new Plot(135, false), detail = new Plot(135, false);
  private final HBox loadLegend = row(14), detailLegend = row(14);
  private final Label mode = label("", "tiny muted");
  private final ComboBox<String> picker = new ComboBox<>();
  private final Label unit = label("", "tiny muted");
  private long lastTime = -1, lastRun = -1;
  private String lastChoice = "", lastKind = "";
  private boolean auto = true;

  TestCharts(MainController c) {
    this.c = c;
    picker.getItems().setAll("temperatures", "clocks", "diskIO", "watts", "batchRate");
    picker.setConverter(
        new StringConverter<>() {
          public String toString(String key) {
            return t(key);
          }

          public String fromString(String value) {
            return picker.getValue();
          }
        });
    picker.setPrefWidth(182);
    picker.setOnAction(e -> auto = false);
    load.setId("loadChart");
    detail.setId("detailChart");
  }

  HBox view() {
    var header = row(8, label(t("workload"), "h2"), gap(), mode);
    header.setMinHeight(34);
    var a = style(panel(header, loadLegend, load), "chartPanel");
    var b = style(panel(row(8, picker, gap(), unit), detailLegend, detail), "chartPanel");
    return row(16, equal(a), equal(b));
  }

  void update(Snapshot s, Trace trace, String kind) {
    var series = trace == null ? null : trace.samples();
    if (trace != null) kind = trace.plan().kind().name();
    long end = series == null ? s.time() : series.getLast().time();
    long run = trace == null ? 0 : trace.start();
    if (!lastKind.equals(kind) || run != lastRun) auto = true;
    if (auto) {
      String key =
          kind.equals("DISK") && (trace == null || value(s, trace, "disk.read") != null)
              ? "diskIO"
              : value(s, trace, kind.equals("GPU") ? "gpu.temp" : "cpu.temp") != null
                  ? "temperatures"
                  : trace == null ? "clocks" : "batchRate";
      if (!key.equals(picker.getValue())) picker.setValue(key);
      auto = true;
    }
    String choice = picker.getValue();
    if (end == lastTime && run == lastRun && lastChoice.equals(choice) && lastKind.equals(kind))
      return;
    lastTime = end;
    lastRun = run;
    lastChoice = choice;
    lastKind = kind;
    long from =
        trace == null
            ? end - 60000
            : Math.max(end - 120000, Math.min(end - 5000, series.getFirst().time()));
    mode.setText(
        t(trace == null ? "preview" : trace.reason() != null ? "lastResult" : "testWindow"));
    List<Metric> metrics = kind.equals("DISK") ? List.of(DISK, CPU, RAM) : List.of(CPU, RAM, GPU);
    draw(load, loadLegend, metrics, "%", from, end, s, trace);
    String u =
        switch (choice) {
          case "temperatures" -> "°C";
          case "diskIO" -> "MiB/s";
          case "watts" -> "W";
          case "batchRate" -> t("batchesPerSec");
          default -> "MHz";
        };
    unit.setText(u);
    List<Metric> secondary =
        switch (choice) {
          case "temperatures" ->
              List.of(
                  new Metric("cpu.temp", "CPU"),
                  new Metric("gpu.temp", "GPU"),
                  new Metric("disk.temp", "drive"));
          case "diskIO" ->
              List.of(new Metric("disk.read", "read"), new Metric("disk.write", "write", "cpu"));
          case "batchRate" ->
              List.of(
                  new Metric(
                      "test.batchesPerSecond",
                      kind,
                      kind.equals("GPU")
                          ? "gpu"
                          : kind.equals("DISK") ? "disk" : kind.equals("RAM") ? "ram" : "cpu"));
          case "watts" -> List.of(new Metric("cpu.power", "CPU"), new Metric("gpu.power", "GPU"));
          default -> List.of(new Metric("cpu.freq", "CPU"), new Metric("gpu.freq", "GPU"));
        };
    draw(detail, detailLegend, secondary, u, from, end, s, trace);
  }

  private Double value(Snapshot snapshot, Trace trace, String key) {
    return trace == null ? snapshot.value(key) : trace.samples().getLast().values().get(key);
  }

  private void draw(
      Plot plot,
      HBox legend,
      List<Metric> metrics,
      String unit,
      long from,
      long end,
      Snapshot snapshot,
      Trace trace) {
    List<Plot.Line> lines = new ArrayList<>();
    legend.getChildren().clear();
    legend.setMinHeight(19);
    for (var m : metrics) {
      var pts =
          trace == null
              ? c.app.monitor.history.points(m.id())
              : trace.samples().stream()
                  .filter(sample -> sample.values().containsKey(m.id()))
                  .map(sample -> new Point(sample.time(), sample.values().get(m.id())))
                  .toList();
      var v = value(snapshot, trace, m.id());
      if (v == null && pts.isEmpty() && plot == detail) continue;
      String name = t(m.label());
      String ink = m.ink();
      var dot = io.systempulse.view.Ui.dot(ink);
      var metric =
          label(
              name + "  " + (v == null ? "—" : num(v) + (unit.equals("%") ? "%" : "")), "small h3");
      var entry = row(6, dot, metric);
      var stats =
          pts.stream()
              .filter(p -> p.time() >= from && p.time() <= end)
              .mapToDouble(Point::value)
              .summaryStatistics();
      if (stats.getCount() > 0)
        tip(
            entry,
            t("avg")
                + " "
                + num(stats.getAverage())
                + " "
                + unit
                + "    "
                + t("max")
                + " "
                + num(stats.getMax())
                + " "
                + unit);
      legend.getChildren().add(entry);
      lines.add(new Plot.Line(name, ink, pts));
    }
    if (legend.getChildren().isEmpty())
      legend.getChildren().add(label(t("reasonMissing"), "muted small"));
    plot.data(lines, from, end, unit, 0);
  }
}
