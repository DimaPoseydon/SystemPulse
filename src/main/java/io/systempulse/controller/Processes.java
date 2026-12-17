package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.*;
import io.systempulse.hardware.provider.WinProcesses;
import io.systempulse.security.Windows;
import io.systempulse.view.Plot;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.*;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;

/** Live process manager. All actions refer to a specific process instance, never a row index. */
final class Processes {
  private final MainController c;
  private final TextField search = new TextField();
  private final ToggleGroup scope = new ToggleGroup();
  private final TableView<ProcessRow> table = table();
  private final ObservableList<ProcessRow> source = FXCollections.observableArrayList();
  private final Label totals = label("", "small muted"), selected = grow(label("", "h3"));
  private final Button pause = button("", "pause", "tool", this::pause);
  private final Button info = button(t("taskDetails"), "about", "", this::details);
  private final Button folder = tool("folder", "showFolder", () -> action("showFolder"));
  private final Button focus = button(t("switchApp"), "expand", "", () -> action("switchApp"));
  private final Button close = button(t("closeApp"), "close", "closeApp", () -> action("closeApp"));
  private final List<Consumer<Snapshot>> metrics = new ArrayList<>();
  private Snapshot displayed = Snapshot.empty();
  private boolean paused, oneFrame, updating;
  private double memoryScale = 1;

  Processes(MainController c) {
    this.c = c;
  }

  Consumer<Snapshot> build() {
    var cards = row(12);
    for (String id : List.of("cpu.load", "ram.load", "disk.read", "disk.write"))
      cards.getChildren().add(equal(card(id)));
    var modes = style(row(3), "segments");
    for (String key :
        Windows.HOST ? List.of("all", "apps", "busyTasks") : List.of("all", "busyTasks")) {
      var toggle = style(new ToggleButton(t(key)), "segment");
      toggle.setToggleGroup(scope);
      toggle.setUserData(key);
      toggle.setId("scope-" + key);
      if (key.equals("all")) toggle.setSelected(true);
      if (key.equals("busyTasks")) tip(toggle, t("activeHelp"));
      modes.getChildren().add(toggle);
    }
    scope
        .selectedToggleProperty()
        .addListener(
            (o, a, b) -> {
              if (b == null) {
                scope.selectToggle(a);
                return;
              }
              filter();
            });
    search.setPromptText(t("searchTasks"));
    search.setId("processSearch");
    search.setPrefWidth(242);
    search.setMinWidth(105);
    search.textProperty().addListener((o, a, b) -> filter());
    pause.setId("pauseProcess");
    updatePause();
    var refresh =
        tool(
            "history",
            "refresh",
            () -> {
              oneFrame = true;
              c.app.monitor.refresh();
            });
    refresh.setId("refreshProcess");
    var bar = row(9, modes, search, gap(), totals, pause, refresh);
    configureTable();
    var actions = row(8, selected, info, tool("copy", "copy", this::copy), folder);
    ((Button) actions.getChildren().get(2)).disableProperty().bind(info.disableProperty());
    if (Windows.HOST) actions.getChildren().addAll(focus, close);
    var panel = style(panel(bar, table, actions), "processPanel");
    c.content.getChildren().addAll(cards, panel);
    table.prefHeightProperty().bind(Bindings.max(200, c.scroll.heightProperty().subtract(274)));
    table.setMinHeight(190);
    selection();
    return s -> {
      if (paused && !oneFrame) return;
      oneFrame = false;
      displayed = s;
      double used = Optional.ofNullable(s.value("ram.used")).orElse(0d);
      double free = Optional.ofNullable(s.value("ram.free")).orElse(0d);
      memoryScale = Math.max(1, (used * 1024 + free) * 1048576);
      metrics.forEach(job -> job.accept(s));
      filter();
    };
  }

  private VBox card(String id) {
    String group = id.substring(0, id.indexOf('.'));
    String title =
        switch (id) {
          case "cpu.load" -> "CPU";
          case "ram.load" -> "RAM";
          case "disk.read" -> t("diskReading");
          default -> t("diskWriting");
        };
    var heading = grow(label(title, "muted small"));
    var value = label("—", "mid");
    var plot = new Plot(25, true);
    var box = style(panel(row(7, dot(group), heading), value, plot), "processCard");
    box.setSpacing(3);
    metrics.add(
        s -> {
          String metric = id;
          if (id.startsWith("disk.") && s.value(id) == null)
            metric = id.equals("disk.read") ? "processes.count" : "processes.threads";
          heading.setText(
              metric.equals(id) ? title : t(metric.endsWith("count") ? "processes" : "threads"));
          var n = s.value(metric);
          value.setText(
              n == null
                  ? "—"
                  : metric.endsWith("load")
                      ? num(n) + "%"
                      : metric.startsWith("processes.") ? num(n) : rateText(n * 1048576));
          var points = c.app.monitor.history.points(metric);
          var from =
              points.isEmpty()
                  ? s.time() - 60_000
                  : Math.max(points.getFirst().time(), s.time() - 60_000);
          plot.data(
              List.of(new Plot.Line("", group, points)),
              Math.min(from, s.time() - 1),
              s.time(),
              "",
              0);
        });
    return box;
  }

  private void updatePause() {
    String text = t(paused ? "resumeTasks" : "pauseTasks");
    pause.setGraphic(icon(paused ? "resume" : "pause", 17));
    pause.setAccessibleText(text);
    pause.setTooltip(new Tooltip(text));
  }

  private void pause() {
    paused = !paused;
    updatePause();
    if (!paused) c.app.monitor.refresh();
    filter();
  }

  static String rateText(Double v) {
    if (v == null || v < 0) return "—";
    return size(Math.round(v)) + "/s";
  }

  static String state(ProcessRow p) {
    return t("state" + p.state());
  }

  private static String memory(long value) {
    return value < 0 ? "—" : size(value);
  }

  private static String percent(Double value) {
    return value == null ? "—" : num(value) + "%";
  }

  private void configureTable() {
    table.setId("processTable");
    table.getStyleClass().add("taskTable");
    var sorted = new SortedList<>(source);
    sorted.comparatorProperty().bind(table.comparatorProperty());
    table.setItems(sorted);
    table.setFixedCellSize(42);
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    var name = col(table, "process", 240, ProcessRow::name);
    name.setMinWidth(134);
    name.setCellFactory(
        tc ->
            new TableCell<>() {
              final Label initial = label("", "appInitial");
              final Label text = grow(label("", "h3"));
              final HBox box = row(9, initial, text);

              {
                box.prefWidthProperty().bind(widthProperty().subtract(17));
              }

              @Override
              protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                setText(null);
                setGraphic(null);
                setTooltip(null);
                if (empty || v == null) return;
                initial.setText(
                    v.isBlank()
                        ? "?"
                        : v.substring(0, v.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT));
                initial
                    .getStyleClass()
                    .setAll("label", "appInitial", "mark" + Math.floorMod(v.hashCode(), 4));
                text.setText(v);
                setGraphic(box);
                setTooltip(new Tooltip(v));
              }
            });
    var pid = col(table, "PID", 76, ProcessRow::pid);
    pid.setMinWidth(60);
    pid.setMaxWidth(92);
    var cpu = number("CPU", 102, ProcessRow::cpu, Processes::percent, () -> 100, "cpu");
    var ram =
        number(
            "RAM",
            128,
            p -> p.bytes() < 0 ? null : (double) p.bytes(),
            v -> v == null ? "—" : size(v.longValue()),
            () -> memoryScale,
            "ram");
    number("read", 112, ProcessRow::readRate, Processes::rateText, null, "");
    number("write", 112, ProcessRow::writeRate, Processes::rateText, null, "");
    var threads = col(table, "threads", 90, ProcessRow::threads);
    threads.visibleProperty().bind(table.widthProperty().greaterThan(890));
    var state = col(table, "status", 141, Processes::state);
    state.setMinWidth(103);
    state.visibleProperty().bind(table.widthProperty().greaterThan(790));
    cpu.setSortType(TableColumn.SortType.DESCENDING);
    ram.setSortType(TableColumn.SortType.DESCENDING);
    table.getSortOrder().add(ram);
    table
        .getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (o, a, b) -> {
              if (!updating) selection();
            });
    table.setRowFactory(
        tv -> {
          var row = new TableRow<ProcessRow>();
          row.setOnMouseClicked(
              e -> {
                if (!row.isEmpty()
                    && e.getButton() == MouseButton.PRIMARY
                    && e.getClickCount() == 2) details();
              });
          return row;
        });
    table.setOnKeyPressed(
        e -> {
          if (e.getCode() == KeyCode.ENTER) details();
          if (e.isShortcutDown() && e.getCode() == KeyCode.C) copy();
        });
  }

  private TableColumn<ProcessRow, Double> number(
      String title,
      int width,
      Function<ProcessRow, Double> get,
      Function<Double, String> format,
      DoubleSupplier scale,
      String kind) {
    var column = col(table, title, width, get);
    column.setMinWidth(kind.isEmpty() ? 83 : 82);
    column.setComparator(Comparator.nullsFirst(Double::compare));
    column.setCellFactory(
        tc ->
            new TableCell<>() {
              final Region fill = style(new Region(), "meter " + kind);
              final Label value = label("", "small");
              final StackPane area = new StackPane(fill, value);

              {
                area.setAlignment(Pos.CENTER_LEFT);
                area.prefWidthProperty().bind(widthProperty().subtract(17));
              }

              @Override
              protected void updateItem(Double n, boolean empty) {
                super.updateItem(n, empty);
                setText(null);
                setGraphic(null);
                setTooltip(null);
                if (empty) return;
                value.setText(format.apply(n));
                fill.maxWidthProperty().unbind();
                double ratio =
                    scale == null || n == null ? 0 : Math.clamp(n / scale.getAsDouble(), 0d, 1d);
                fill.maxWidthProperty().bind(area.widthProperty().multiply(ratio));
                fill.setVisible(ratio > 0);
                setGraphic(area);
                setTooltip(
                    new Tooltip(value.getText() + (scale == null ? " · " + t("ioHint") : "")));
              }
            });
    return column;
  }

  private ProcessRow current() {
    return table.getSelectionModel().getSelectedItem();
  }

  private void filter() {
    String q = search.getText().strip().toLowerCase(Locale.ROOT);
    String mode = scope.getSelectedToggle().getUserData().toString();
    var before = current();
    var rows =
        displayed.processes().stream()
            .filter(
                p ->
                    switch (mode) {
                      case "apps" -> p.app();
                      case "busyTasks" -> p.busy();
                      default -> true;
                    })
            .filter(
                p ->
                    q.isEmpty()
                        || p.name().toLowerCase(Locale.ROOT).contains(q)
                        || Integer.toString(p.pid()).contains(q))
            .toList();
    updating = true;
    try {
      if (!source.equals(rows)) {
        table.getSelectionModel().clearSelection();
        source.setAll(rows);
        if (before != null)
          rows.stream()
              .filter(before::sameProcess)
              .findFirst()
              .ifPresent(table.getSelectionModel()::select);
      }
    } finally {
      updating = false;
    }
    totals.setText(
        (paused ? t("pausedTasks") + "  ·  " : "")
            + rows.size()
            + " / "
            + displayed.processes().size());
    totals.setTooltip(new Tooltip(t("lastSample") + "  " + time(displayed.time(), "HH:mm:ss")));
    if (rows.isEmpty())
      table.setPlaceholder(note(displayed.processes().isEmpty() ? "standby" : "notFound"));
    selection();
  }

  private void selection() {
    var p = current();
    selected.setText(p == null ? t("pickTask") : p.name() + "  ·  PID " + p.pid());
    selected.setTooltip(p == null ? null : new Tooltip(p.name() + "   " + state(p)));
    info.setDisable(p == null);
    folder.setDisable(p == null || p.start() <= 0);
    close.setDisable(!WinProcesses.allowed(p));
    focus.setDisable(!WinProcesses.allowed(p));
  }

  private Map<String, String> facts(ProcessRow p) {
    Map<String, String> pairs = new LinkedHashMap<>();
    pairs.put("PID", "" + p.pid());
    pairs.put("status", state(p));
    var parent =
        displayed.processes().stream()
            .filter(row -> row.pid() == p.parent() && row.start() > 0 && row.start() <= p.start())
            .findFirst();
    pairs.put(
        "parentTask",
        parent
            .map(v -> v.name() + "  ·  PID " + p.parent())
            .orElse(p.parent() > 0 ? "PID " + p.parent() : "—"));
    pairs.put("startTime", p.start() > 0 ? date(p.start()) : "—");
    pairs.put(
        "uptime", p.start() > 0 ? duration(Math.max(0, displayed.time() - p.start()) / 1000) : "—");
    pairs.put("threads", "" + p.threads());
    pairs.put("CPU", percent(p.cpu()));
    pairs.put("RAM", memory(p.bytes()));
    pairs.put("read", rateText(p.readRate()) + "   ·   " + memory(p.read()) + " " + t("totalIO"));
    pairs.put(
        "write", rateText(p.writeRate()) + "   ·   " + memory(p.written()) + " " + t("totalIO"));
    return pairs;
  }

  private void copy() {
    var p = current();
    if (p == null) return;
    StringBuilder s = new StringBuilder(p.name()).append('\n');
    facts(p).forEach((k, v) -> s.append(t(k)).append("   ").append(v).append('\n'));
    c.clipboard(s.toString());
  }

  private void details() {
    var p = current();
    if (p == null) return;
    var dialog = new Dialog<ButtonType>();
    dialog.setTitle(t("taskDetails"));
    dialog.initOwner(c.stage);
    var pane = dialog.getDialogPane();
    pane.getStylesheets().setAll(c.root.getStylesheets());
    var box =
        new VBox(
            5,
            row(
                10,
                icon("processes", 20),
                grow(label(p.name(), "h2")),
                label(time(displayed.time(), "HH:mm:ss"), "small muted")),
            rule());
    facts(p).forEach((k, v) -> box.getChildren().add(Devices.property(t(k), v)));
    box.getChildren().add(note("ioHint"));
    pane.setContent(box);
    pane.setPrefWidth(505);
    pane.getButtonTypes().add(new ButtonType(t("close"), ButtonBar.ButtonData.CANCEL_CLOSE));
    dialog.showAndWait();
  }

  private void action(String key) {
    var p = current();
    if (p == null) return;
    if (key.equals("closeApp")
        && !c.confirmText(t("askCloseTask") + "\n\n" + p.name() + "  ·  PID " + p.pid())) return;
    CompletableFuture.supplyAsync(
            () -> {
              try {
                if (key.equals("showFolder")) {
                  var path =
                      WinProcesses.identity(p)
                          .flatMap(ProcessHandle.Info::command)
                          .map(Path::of)
                          .orElseThrow();
                  if (!path.isAbsolute() || !Files.isRegularFile(path) || path.getParent() == null)
                    return false;
                  java.awt.Desktop.getDesktop().open(path.getParent().toFile());
                  return true;
                }
                return Windows.HOST && WinProcesses.windowAction(p, key.equals("closeApp"));
              } catch (Exception | LinkageError ex) {
                return false;
              }
            },
            c.app.io)
        .thenAccept(
            ok ->
                Platform.runLater(
                    () -> {
                      if (!ok) c.toast(t("taskUnavailable"), "ERROR");
                      else if (key.equals("closeApp")) c.toast(t("closeRequested"), "INFO");
                      if (!paused) c.app.monitor.refresh();
                    }));
  }
}
