package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.safety.Guard;
import io.systempulse.security.Windows;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/** Uses the same measurement and threshold as thermal protection. */
final class CpuTemperature extends HBox {
  private final Label reading = label("— °C", "h3");
  private final Tooltip hint = new Tooltip();

  CpuTemperature(boolean compact) {
    getStyleClass().add("temperature");
    getChildren().add(icon("thermometer", 17));
    if (!compact) getChildren().add(label(t("cpuTemp"), "muted small"));
    getChildren().add(reading);
    setMinWidth(Region.USE_PREF_SIZE);
    hint.setWrapText(true);
    hint.setMaxWidth(365);
    hint.setShowDelay(javafx.util.Duration.millis(250));
    Tooltip.install(this, hint);
  }

  static Double measured(Snapshot s) {
    Double v = s.value("cpu.temp");
    return v != null && v > 0 && v < 150 && Guard.measured(s, "cpu.temp") ? v : null;
  }

  static String display(Snapshot s) {
    Double v = measured(s);
    return (v == null ? "—" : num(v)) + " °C";
  }

  static String explanation(Snapshot s) {
    if (s.time() == 0) return t("wait");
    var m = s.readings().get("cpu.temp");
    if (m != null && m.reason() != null && m.reason().startsWith("cpu")) return t(m.reason());
    return t(Windows.HOST ? "cpuAccess" : "missingTemp");
  }

  void update(Snapshot s, int threshold) {
    Double v = measured(s);
    String text = display(s);
    reading.setText(text);
    setAccessibleText(t("cpuTemp") + " " + (v == null ? t("missingTemp") : text));
    getStyleClass().removeAll("hot", "warm");
    if (v != null && v >= threshold - 5) getStyleClass().add(v >= threshold ? "hot" : "warm");
    hint.setText(
        v == null
            ? explanation(s)
            : t("cpuTemp")
                + "  "
                + text
                + "\n"
                + t("cpuHighest")
                + "\n"
                + s.readings().get("cpu.temp").source()
                + "  ·  "
                + t("cpuThreshold")
                + "  "
                + threshold
                + " °C");
  }
}
