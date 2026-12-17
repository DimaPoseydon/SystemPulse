package io.systempulse.view;

import static io.systempulse.util.Text.*;

import java.util.*;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.*;

public final class Ui {
  private Ui() {}

  public static Palette palette = Palette.LIGHT;

  public static String token(String id) {
    return switch (id.split("\\.", 2)[0]) {
      case "gpu" -> "purple";
      case "ram", "net" -> "teal";
      case "disk" -> "orange";
      default -> "accent";
    };
  }

  public static Circle dot(String id) {
    var dot = new Circle(4);
    dot.setStyle("-fx-fill: -" + token(id) + ";");
    return dot;
  }

  public static String color(String id) {
    return palette.color(token(id));
  }

  public static <T extends Node> T style(T n, String css) {
    if (!css.isBlank()) n.getStyleClass().addAll(css.split(" "));
    return n;
  }

  public static <T extends Region> T grow(T n) {
    n.setMinWidth(0);
    n.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(n, Priority.ALWAYS);
    return n;
  }

  public static <T extends Region> T equal(T n) {
    grow(n);
    n.setPrefWidth(0);
    return n;
  }

  public static Region gap() {
    return grow(new Region());
  }

  public static Label label(String s, String css) {
    return style(new Label(s), css);
  }

  public static Label note(String key) {
    var l = label(t(key), "muted");
    l.setWrapText(true);
    l.setMinHeight(Region.USE_PREF_SIZE);
    return l;
  }

  public static HBox row(double spacing, Node... nodes) {
    var box = new HBox(spacing, nodes);
    box.setAlignment(Pos.CENTER_LEFT);
    return box;
  }

  public static VBox panel(Node... nodes) {
    return style(new VBox(12, nodes), "panel");
  }

  public static Region rule() {
    return style(new Region(), "divider");
  }

  public static <T extends Node> T tip(T node, String s) {
    var tt = new Tooltip(s);
    tt.setShowDelay(javafx.util.Duration.millis(250));
    tt.setWrapText(true);
    tt.setMaxWidth(360);
    Tooltip.install(node, tt);
    return node;
  }

  public static Button button(String text, String icon, String css, Runnable action) {
    var b = style(new Button(text), css);
    if (icon != null) b.setGraphic(icon(icon, 17));
    b.setOnAction(e -> action.run());
    b.setMinWidth(Region.USE_PREF_SIZE);
    return b;
  }

  public static Button tool(String icon, String key, Runnable action) {
    var b = button("", icon, "tool", action);
    b.setAccessibleText(t(key));
    return tip(b, t(key));
  }

  public static Node icon(String key, int size) {
    String path =
        switch (key) {
          case "folder" -> "M2 5h8l2 3h10v12H2z M2 10h20";
          case "devices" -> "M2 4h14v12H2z M9 16v4 M5 20h8 M19 4h3v16h-3z M20.5 16v.2";
          case "dashboard" -> "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z";
          case "cpu" ->
              "M5 5h14v14H5z M9 9h6v6H9z M9 2v3 M15 2v3 M9 19v3 M15 19v3 M2 9h3 M2 15h3 M19 9h3 M19"
                  + " 15h3";
          case "gpu" ->
              "M2 5h20v13H2z M4 18v2h9v-2 M17 18v2h3v-2 M8 8a3.5 3.5 0 1 1 0 7 3.5 3.5 0 1 1 0 -7"
                  + " M15 10h4 M15 13h4";
          case "ram" ->
              "M2 6h20v11H2z M5 10v3 M9 10v3 M13 10v3 M17 10v3 M5 17v2 M9 17v2 M14 17v2 M18 17v2";
          case "disk" -> "M2 13l4 -9h12l4 9v6H2z M2 13h20 M6 16h.1 M10 16h.1";
          case "board" -> "M3 3h18v18H3z M7 7h6v6H7z M17 7v6 M7 17h4 M15 17h2";
          case "net" -> "M2 8q10 -9 20 0 M5 12q7 -6 14 0 M8.5 15.5q3.5 -3 7 0 M12 19h.1";
          case "battery" -> "M2 6h17v12H2z M22 10v4 M5 9v6 M9 9v6";
          case "processes" -> "M4 20v-6 M10 20V4 M16 20V8 M22 20v-9";
          case "sensors" -> "M1 12h5l4 -9 4 18 4 -9h5";
          case "stress" -> "M14 2L3 14h8l-1 8 11 -13h-8z";
          case "history" -> "M3 11a9 9 0 1 1 2 7 M3 5v6h6 M12 7v5l4 2";
          case "reports" -> "M5 2h10l4 4v16H5z M14 2v6h5 M9 12h6 M9 16h6";
          case "events" -> "M8 5h13M8 12h13M8 19h13 M3 5h.2 M3 12h.2 M3 19h.2";
          case "settings" ->
              "M9 3l1-1h4l1 3 3 1 2 -1 2 4 -2 2v2l2 2 -2 4 -3 -1 -2 1 -1 3h-4l-1-3 -3 -1 -2 1 -2 -4"
                  + " 2-2v-2l-2-2 2-4 3 1 2-1z M12 8.5a3.5 3.5 0 1 1 -0.01 0";
          case "about" -> "M12 2a10 10 0 1 1 -.01 0 M12 11v6 M12 7v.4";
          case "system" -> "M2 4h20v13H2z M12 17v4 M8 21h8";
          case "thermometer" -> "M9 14V5a3 3 0 0 1 6 0v9a5 5 0 1 1-6 0 M12 9v9 M18 5h3 M18 9h2";
          case "palette" ->
              "M12 2a10 10 0 1 0 0 20c4 0 1-3 1-4.5s1-2.5 3-2.5h2c3 0 4-2 4-5C22 5 17 2 12 2Z M6"
                  + " 12h.2 M8.5 7.5h.2 M13 6h.2 M17.5 9h.2";
          case "moon" -> "M20 15A9 9 0 0 1 9 3a9.5 9.5 0 1 0 11 12z";
          case "sun" ->
              "M12 7a5 5 0 1 1 -.01 0 M12 1v2 M12 21v2 M1 12h2 M21 12h2 M4 4l1 1 M19 19l1 1 M4"
                  + " 20l1-1 M19 5l1-1";
          case "bell" -> "M4 17h16l-2-4v-3a6 6 0 0 0-12 0v3z M10 20q2 3 4 0 M12 2v2";
          case "expand" -> "M3 9V3h6 M15 3h6v6 M3 15v6h6 M15 21h6v-6";
          case "copy" -> "M9 9h12v12H9z M5 15H3V3h12v2";
          case "tune" -> "M3 7h4m4 0h10 M3 17h10m4 0h4 M7 5h4v4H7z M13 15h4v4h-4z";
          case "pause" -> "M8 5v14 M16 5v14";
          case "resume" -> "M6 4l13 8 -13 8z";
          case "clear" -> "M3 6h18 M9 6V3h6v3 M6 6l1 15h10l1-15 M10 10v7 M14 10v7";
          case "close" -> "M5 5l14 14 M19 5L5 19";
          case "back" -> "M15 5l-7 7 7 7";
          case "next" -> "M9 5l7 7 -7 7";
          case "in" -> "M12 3v17 M5 13l7 7 7-7";
          case "out" -> "M12 21V4 M5 11l7-7 7 7";
          case "export" -> "M12 3v12 M6 9l6 6 6-6 M3 17v4h18v-4";
          default -> "M12 2a10 10 0 1 1 -.01 0 M7 12l4 4 6-8";
        };
    var svg = style(new SVGPath(), "icon");
    svg.setContent(path);
    svg.setScaleX(size / 23d);
    svg.setScaleY(size / 23d);
    var wrapper = new StackPane(svg);
    wrapper.setMinSize(size, size);
    wrapper.setPrefSize(size, size);
    wrapper.setMaxSize(size, size);
    return wrapper;
  }

  public static <T> TableView<T> table() {
    var v = new TableView<T>();
    v.setPlaceholder(label(t("empty"), "muted"));
    v.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    v.setFixedCellSize(39);
    v.setPrefHeight(540);
    return v;
  }

  public static <T, R> TableColumn<T, R> col(
      TableView<T> view, String key, double width, Function<T, R> value) {
    TableColumn<T, R> c = new TableColumn<>(t(key));
    c.setPrefWidth(width);
    c.setCellValueFactory(e -> new ReadOnlyObjectWrapper<>(value.apply(e.getValue())));
    c.setCellFactory(
        tc ->
            new TableCell<>() {
              @Override
              protected void updateItem(R item, boolean empty) {
                super.updateItem(item, empty);
                String str = empty ? null : item == null ? t("na") : item.toString();
                setText(str);
                setTooltip(str != null && str.length() > 14 ? new Tooltip(str) : null);
              }
            });
    view.getColumns().add(c);
    return c;
  }
}
