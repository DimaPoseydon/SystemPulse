package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.report.Assessment;
import io.systempulse.report.ReportMetric;
import io.systempulse.stress.TestResult;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.*;

final class RunSummary {
  private RunSummary() {}

  private static Label line(String text, String style) {
    var l = label(text, style);
    l.setWrapText(true);
    l.setMinHeight(Region.USE_PREF_SIZE);
    return l;
  }

  private static Label temperatureCell(String value, boolean header) {
    var label = label(value, header ? "muted small" : "h3");
    label.setAlignment(Pos.CENTER_RIGHT);
    label.setPrefWidth(104);
    label.setMinWidth(83);
    return label;
  }

  static VBox temperatures(TestResult run) {
    var grid = style(new VBox(0), "thermalTable");
    grid.setId("reportTemperatures");
    grid.getChildren()
        .add(
            style(
                row(
                    10,
                    grow(label(t("reportSensor"), "muted small")),
                    temperatureCell(t("reportMin"), true),
                    temperatureCell(t("reportAvg"), true),
                    temperatureCell(t("reportMax"), true)),
                "thermalHeader"));
    run.temperatures().entrySet().stream()
        .sorted(java.util.Map.Entry.comparingByKey())
        .forEach(
            entry -> {
              var stat = entry.getValue();
              var key = entry.getKey();
              var sensor = grow(line(ReportMetric.of(key).name(), "h3"));
              var badge =
                  style(
                      new StackPane(
                          icon(
                              key.startsWith("gpu.")
                                  ? "gpu"
                                  : key.startsWith("cpu.") ? "cpu" : "disk",
                              17)),
                      "thermalIcon "
                          + (key.startsWith("gpu.")
                              ? "gpu"
                              : key.startsWith("cpu.") ? "cpu" : "disk"));
              var values =
                  row(
                      10,
                      grow(row(9, badge, sensor)),
                      temperatureCell(num(stat.min()) + " °C", false),
                      temperatureCell(num(stat.average()) + " °C", false),
                      temperatureCell(num(stat.max()) + " °C", false));
              grid.getChildren().add(style(values, "thermalRow"));
            });
    return grid;
  }

  static VBox card(TestResult run, Runnable reports) {
    var check = Assessment.of(run);
    String tone =
        switch (check.level()) {
          case OK -> "positive";
          case CAUTION -> "warn";
          case FAILED -> "bad";
          case INCOMPLETE -> "neutral";
        };
    var title = grow(line(check.headline(), "h2"));
    var kind = label(t(run.plan().kind().name()), "pill " + tone);
    var timing =
        label(
            duration(Math.max(0, run.finish() - run.start()) / 1000)
                + "  ·  "
                + run.plan().intensity()
                + "%",
            "muted small");
    var top = row(11, kind, title, timing);
    if (reports != null) top.getChildren().add(button(t("reports"), "next", "action", reports));
    var panel = style(panel(top, line(check.explanation(), "")), "runSummary " + tone);
    panel.setSpacing(7);
    panel.setId("miniReport");
    if (!check.evidence().isEmpty()) panel.getChildren().add(line(check.evidence(), "muted small"));
    return panel;
  }
}
