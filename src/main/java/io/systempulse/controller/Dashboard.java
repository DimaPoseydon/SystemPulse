package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.*;
import io.systempulse.view.*;
import java.util.*;
import java.util.function.*;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

final class Dashboard {
  private final MainController c;
  private final List<Consumer<Snapshot>> jobs = new ArrayList<>();
  private static final String DEFAULT = "cpu,gpu,ram,disk,net,processes";

  Dashboard(MainController c) {
    this.c = c;
  }

  Consumer<Snapshot> build() {
    var selected = c.cfg.selected("tiles", DEFAULT);
    HBox cards = row(15);
    for (String key : List.of("cpu", "gpu", "ram", "disk"))
      if (selected.contains(key)) cards.getChildren().add(equal(tile(key)));
    if (!cards.getChildren().isEmpty()) c.content.getChildren().add(cards);
    var chart = grow(new TimelinePane(c.app.db, c.app.monitor.history, c.cfg, false, true));
    chart.setPrefWidth(520);
    jobs.add(chart::tick);
    var info = info(!selected.contains("cpu"));
    info.setPrefWidth(314);
    info.setMinWidth(267);
    info.setMaxWidth(365);
    var middle = new FlowPane(17, 17);
    middle.getChildren().setAll(chart, info);
    middle.setPrefWrapLength(0);
    middle
        .widthProperty()
        .addListener(
            (o, old, width) -> {
              double a = width.doubleValue();
              boolean narrow = a < 932;
              chart.setPrefWidth(narrow ? a : a - 331);
              info.setPrefWidth(narrow ? a : 314);
              info.setMaxWidth(narrow ? a : 314);
            });
    info.setMinHeight(303);
    c.content.getChildren().add(middle);
    var bottom = row(17);
    if (selected.contains("net")) bottom.getChildren().add(equal(network()));
    if (selected.contains("processes")) bottom.getChildren().add(equal(processes()));
    if (!bottom.getChildren().isEmpty()) c.content.getChildren().add(bottom);
    return s -> jobs.forEach(j -> j.accept(s));
  }

  private StackPane badge(String key) {
    return style(new StackPane(icon(key, 21)), "tileIcon " + key);
  }

  private VBox tile(String key) {
    String id = key + ".load";
    var value = label("", "big");
    value.setMinHeight(34);
    var unit = label("%", "unit");
    var sub = label("", "muted small");
    sub.setMaxWidth(Double.MAX_VALUE);
    var heading =
        label(t(key.equals("ram") ? "memory" : key.equals("disk") ? "systemDrive" : key), "h3");
    var graph = new Plot(44, true);
    var temp = key.equals("cpu") ? new CpuTemperature(true) : null;
    if (temp != null) jobs.add(s -> temp.update(s, c.cfg.limit("cpu")));
    var card =
        style(
            panel(
                row(11, badge(key), heading, gap(), icon("next", 14)),
                row(6, value, unit),
                graph,
                temp == null ? sub : row(6, temp, gap(), sub)),
            "clickable");
    String full = heading.getText();
    String shortLabel = key.equals("disk") ? t("drive") : key.toUpperCase(Locale.ROOT);
    card.widthProperty()
        .addListener(
            (o, old, width) ->
                heading.setText(
                    width.doubleValue() < (key.equals("disk") ? 248 : 223) ? shortLabel : full));
    card.setSpacing(7);
    card.setOnMouseClicked(e -> c.go(key));
    jobs.add(
        s -> {
          Double v = s.value(id);
          value.setText(v == null ? t("na") : num(v));
          unit.setVisible(v != null);
          value
              .getStyleClass()
              .setAll(
                  "label",
                  v == null ? "mid" : "big",
                  v == null ? "muted" : v >= 95 ? "bad" : v >= 85 ? "warn" : "metric");
          String info =
              switch (key) {
                case "cpu" -> s.value("cpu.freq") == null ? "" : format(s, "cpu.freq");
                case "gpu" ->
                    s.value("gpu.temp") == null
                        ? s.fact("gpuModel")
                        : format(s, "gpu.temp") + "   ·   " + format(s, "gpu.vram");
                case "ram" -> s.fact("ramUsed") + " / " + s.fact("ramTotal");
                default -> s.fact("space");
              };
          if (temp == null && v != null && v >= 85)
            info = t(v >= 95 ? "critical" : "elevated") + " · " + info;
          if (key.equals("gpu") && v == null && (info.equals(t("na")) || info.equals(t("noGpu"))))
            info = t("noGpuShort");
          sub.setText(info);
          var m = s.readings().get(id);
          if (m != null) sub.setTooltip(new Tooltip(v == null ? m.hint() : info));
          spark(graph, s, id);
        });
    return card;
  }

  private void spark(Plot graph, Snapshot s, String id) {
    var points = c.app.monitor.history.points(id);
    long from =
        points.isEmpty() ? s.time() - 60000 : Math.max(s.time() - 60000, points.getFirst().time());
    graph.data(
        List.of(new Plot.Line("", id, points)), Math.min(from, s.time() - 1), s.time(), "", 0);
  }

  private String format(Snapshot s, String key) {
    var m = s.readings().get(key);
    if (m == null || m.value() == null) return t("na");
    if (m.unit().equals("MHz")) return String.format(Locale.ROOT, "%.2f GHz", m.value() / 1000);
    if (m.unit().equals("MiB/s") && m.value() < 1) return num(m.value() * 1024) + " KiB/s";
    return m.display();
  }

  private VBox info(boolean showTemperature) {
    var b =
        panel(
            row(
                4,
                label(t("system"), "h2"),
                gap(),
                tip(button("", "tune", "bare", this::customize), t("customize")),
                tip(button("", "copy", "bare", () -> c.copy(null)), t("copy"))));
    b.setSpacing(12);
    for (String key : List.of("os", "cpuModel", "uptime")) {
      var v = label("", "h3");
      v.setMaxWidth(Double.MAX_VALUE);
      jobs.add(
          s -> {
            String text = s.fact(key);
            v.setText(key.equals("os") && text.length() > 36 ? s.fact("osShort") : text);
            v.setTooltip(new Tooltip(text));
          });
      if (key.equals("os") || key.equals("cpuModel"))
        b.getChildren().add(new VBox(4, label(t(key), "muted small"), v));
      else b.getChildren().add(row(5, label(t(key), "muted"), gap(), v));
      if (key.equals("cpuModel")) b.getChildren().add(rule());
    }
    if (showTemperature) {
      var temp = new CpuTemperature(false);
      jobs.add(s -> temp.update(s, c.cfg.limit("cpu")));
      b.getChildren().add(temp);
    }
    b.getChildren().add(button(t("devices"), "next", "action", () -> c.go("devices")));
    return b;
  }

  private void customize() {
    var d = new Dialog<ButtonType>();
    d.initOwner(c.stage);
    d.setTitle(t("customize"));
    d.getDialogPane().getStylesheets().addAll(c.root.getStylesheets());
    var box = new VBox(12);
    box.setPrefWidth(285);
    var selected = c.cfg.selected("tiles", DEFAULT);
    for (String key : DEFAULT.split(",")) {
      var cb = new CheckBox(t(key));
      cb.setSelected(selected.contains(key));
      cb.setOnAction(
          e -> {
            if (cb.isSelected()) selected.add(key);
            else selected.remove(key);
          });
      box.getChildren().add(cb);
    }
    d.getDialogPane().setContent(box);
    var apply = new ButtonType(t("save"), ButtonBar.ButtonData.OK_DONE);
    d.getDialogPane()
        .getButtonTypes()
        .addAll(apply, new ButtonType(t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
    if (d.showAndWait().orElse(null) == apply) {
      c.cfg.put("tiles", String.join(",", selected));
      c.app.save();
      c.go("dashboard");
    }
  }

  private VBox network() {
    var down = label("", "h2");
    var up = label("", "h2");
    var chart = new Plot(76, true);
    var box =
        panel(
            row(
                8,
                label(t("connection"), "h2"),
                gap(),
                button("", "next", "bare", () -> c.go("net"))),
            row(
                14,
                equal(new VBox(5, label("↓  " + t("download"), "link small"), down)),
                equal(new VBox(5, label("↑  " + t("upload"), "positive small"), up))),
            chart);
    jobs.add(
        s -> {
          down.setText(format(s, "net.in"));
          up.setText(format(s, "net.out"));
          var in = c.app.monitor.history.points("net.in");
          var out = c.app.monitor.history.points("net.out");
          long from =
              in.isEmpty() ? s.time() - 60000 : Math.max(s.time() - 60000, in.getFirst().time());
          chart.data(
              List.of(
                  new Plot.Line(t("download"), "cpu", in), new Plot.Line(t("upload"), "ram", out)),
              Math.min(s.time() - 1, from),
              s.time(),
              "",
              0);
        });
    return box;
  }

  private VBox processes() {
    VBox rows = new VBox(9);
    var b =
        panel(
            row(
                8,
                label(t("active"), "h2"),
                gap(),
                button(t("viewAll"), "next", "action", () -> c.go("processes"))),
            rows);
    jobs.add(
        s -> {
          rows.getChildren().clear();
          rows.getChildren().add(processRow(t("process"), "CPU", "RAM", "muted small"));
          s.processes().stream()
              .limit(4)
              .forEach(
                  p ->
                      rows.getChildren()
                          .add(
                              processRow(
                                  p.name(),
                                  p.cpu() == null ? t("na") : num(p.cpu()) + " %",
                                  p.bytes() < 0 ? "—" : size(p.bytes()),
                                  "")));
        });
    return b;
  }

  HBox processRow(String name, String cpu, String ram, String css) {
    var a = label(cpu, css);
    a.setPrefWidth(83);
    var b = label(ram, css);
    b.setPrefWidth(97);
    b.setAlignment(Pos.CENTER_RIGHT);
    return row(8, grow(label(name, css)), a, b);
  }
}
