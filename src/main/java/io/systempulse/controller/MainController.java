package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.config.Settings;
import io.systempulse.dto.Snapshot;
import io.systempulse.repository.Repository.Event;
import io.systempulse.security.Windows;
import io.systempulse.service.PulseService;
import io.systempulse.view.*;
import java.util.*;
import java.util.function.*;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.Duration;

public final class MainController {
  @FXML BorderPane root;
  @FXML VBox rail, main, navigation, foot, content;
  @FXML ScrollPane scroll;
  @FXML HBox tools, banner;
  @FXML Label title;
  final Stage stage;
  final PulseService app;
  final Settings cfg;
  private Timeline clock;
  private final Map<String, Button> links = new LinkedHashMap<>();
  private boolean unread;
  private String current = "dashboard";
  private long shown, until;
  private Button emergency, bell;
  private Consumer<Snapshot> render;
  private java.awt.TrayIcon tray;
  private double w, h, x, y;
  private boolean maximized;

  public MainController(Stage stage, PulseService app) {
    this.stage = stage;
    this.app = app;
    cfg = app.settings;
  }

  public void open() {
    var screen = Screen.getPrimary().getVisualBounds();
    stage.setMinWidth(990);
    stage.setMinHeight(660);
    w = Math.min(screen.getWidth(), cfg.number("width", 1390, 990, 5000));
    h = Math.min(screen.getHeight(), cfg.number("height", 920, 660, 4000));
    stage.setWidth(w);
    stage.setHeight(h);
    x = cfg.number("x", (int) ((screen.getWidth() - w) / 2), -10000, 10000);
    y = cfg.number("y", (int) ((screen.getHeight() - h) / 2), -10000, 10000);
    if (!Screen.getScreensForRectangle(x, y, 150, 45).isEmpty()) {
      stage.setX(x);
      stage.setY(y);
    }
    stage.setMaximized(cfg.flag("max", false));
    stage.setAlwaysOnTop(cfg.flag("pin", false));
    stage.setOnCloseRequest(
        e -> {
          if (app.stress.running() && !confirm("exitTest")) e.consume();
        });
    stage
        .iconifiedProperty()
        .addListener(
            (o, old, iconified) -> {
              if (iconified && tray != null && cfg.flag("tray", true)) stage.hide();
            });
    stage
        .widthProperty()
        .addListener((o, a, b) -> rail.setPrefWidth(b.doubleValue() < 1160 ? 210 : 228));
    root.setStyle("-fx-font-family:'" + (Windows.HOST ? "Segoe UI" : "DejaVu Sans") + "';");
    reload();
    clock = new Timeline(new KeyFrame(Duration.millis(350), e -> tick()));
    clock.setCycleCount(Animation.INDEFINITE);
    clock.play();
  }

  void reload() {
    language(cfg.get("language", "ru"));
    until = 0;
    visible(banner, false);
    theme();
    navigation.getChildren().clear();
    foot.getChildren().clear();
    links.clear();
    nav(navigation, "dashboard");
    nav(navigation, "devices");
    for (var group :
        List.of(
            List.of("watch", "cpu", "gpu", "ram", "disk", "board", "net", "battery"),
            List.of("tools", "processes", "sensors", "stress", "history", "reports", "events"))) {
      navigation.getChildren().add(label(t(group.getFirst()).toUpperCase(Locale.ROOT), "group"));
      for (var key : group.subList(1, group.size())) nav(navigation, key);
    }
    nav(foot, "settings");
    nav(foot, "about");
    installTray();
    header();
    go(current);
  }

  private void nav(VBox parent, String key) {
    var b = button(t(key), key, "nav", () -> go(key));
    b.setMaxWidth(Double.MAX_VALUE);
    b.setMinWidth(0);
    parent.getChildren().add(b);
    links.put(key, b);
  }

  private void theme() {
    palette = Palette.resolve(cfg.get("theme", "systemTheme"));
    root.getStylesheets().setAll(url(palette.id() + ".css"), url("base.css"));
    root.lookupAll(".plot")
        .forEach(
            n -> {
              if (n instanceof Plot plot) plot.repaint();
            });
  }

  private void showThemes() {
    var dialog = new Dialog<ButtonType>();
    dialog.initOwner(stage);
    dialog.setTitle(t("theme"));
    var pane = dialog.getDialogPane();
    pane.getStylesheets().setAll(root.getStylesheets());
    pane.setContent(themePanel());
    pane.setPrefWidth(710);
    pane.getButtonTypes().add(new ButtonType(t("close"), ButtonBar.ButtonData.CANCEL_CLOSE));
    dialog.showAndWait();
  }

  private void selection(javafx.scene.Parent group) {
    String active = cfg.get("theme", "systemTheme");
    for (var node : group.lookupAll(".themeChoice")) {
      boolean selected = node.getId().equals("theme-" + active);
      node.getStyleClass().remove("active");
      if (selected) node.getStyleClass().add("active");
      ((Button) node).getGraphic().lookup(".tick").setVisible(selected);
      node.setAccessibleHelp(selected ? t("selectedTheme") : "");
    }
  }

  VBox themePanel() {
    var first = row(10);
    var second = row(10);
    var group =
        panel(
            row(10, label(t("theme"), "h2"), gap(), label(t("instantTheme"), "muted small")),
            first,
            second);
    var options = new ArrayList<String>();
    options.add("systemTheme");
    for (var p : Palette.values()) options.add(p.id());
    for (String id : options) {
      var swatches = row(0);
      var p = Palette.resolve(id);
      var colors =
          id.equals("systemTheme")
              ? List.of(
                  Palette.LIGHT.color("border"),
                  Palette.LIGHT.color("accent"),
                  Palette.DARK.color("soft"),
                  Palette.DARK.color("card"))
              : List.of(p.color("border"), p.color("accent"), p.color("teal"), p.color("purple"));
      int i = 0;
      for (String color : colors) {
        var swatch = equal(new Region());
        swatch.setPrefHeight(15);
        swatch.setStyle(
            "-fx-background-color:"
                + color
                + ";-fx-background-radius:"
                + (i == 0 ? "5 0 0 5" : i == 3 ? "0 5 5 0" : "0")
                + ";");
        swatches.getChildren().add(swatch);
        i++;
      }
      var tick = style(icon("ok", 14), "tick");
      var preview = new VBox(8, swatches, row(3, grow(label(t(id), "h3")), tick));
      var choice = equal(new Button());
      choice.setId("theme-" + id);
      choice.setAccessibleText(t(id));
      choice.getStyleClass().add("themeChoice");
      choice.setGraphic(preview);
      preview.prefWidthProperty().bind(choice.widthProperty().subtract(28));
      choice.setOnAction(
          e -> {
            cfg.put("theme", id);
            app.save();
            theme();
            selection(root);
            if (group.getScene() != root.getScene()) {
              var popup = group.getScene().getRoot();
              popup.getStylesheets().setAll(root.getStylesheets());
              selection(group);
            }
          });
      (first.getChildren().size() < 4 ? first : second).getChildren().add(choice);
    }
    selection(group);
    return group;
  }

  private String url(String name) {
    return getClass().getResource("/ui/" + name).toExternalForm();
  }

  private void header() {
    emergency = button("STOP", null, "danger", () -> app.stress.stop("manual"));
    visible(emergency, app.stress.running());
    bell =
        tool(
            "bell",
            "notifications",
            () -> {
              unread = false;
              go("events");
            });
    tools.getChildren().setAll(emergency, tool("palette", "theme", this::showThemes), bell);
  }

  private void visible(Node n, boolean value) {
    n.setManaged(value);
    n.setVisible(value);
  }

  void go(String key) {
    current = key;
    app.monitor.stressView("stress".equals(key));
    app.monitor.processView("processes".equals(key));
    links.forEach(
        (id, b) -> {
          b.getStyleClass().remove("active");
          if (key.equals(id)) b.getStyleClass().add("active");
        });
    title.setText(t(key));
    content.getChildren().clear();
    scroll.setVvalue(0);
    render =
        switch (key) {
          case "devices" -> new Devices(this).build();
          case "dashboard" -> new Dashboard(this).build();
          case "processes" -> new Processes(this).build();
          case "sensors", "history", "events" -> new DataPages(this).open(key);
          case "settings", "reports", "about", "stress" -> new Actions(this).open(key);
          default -> new DataPages(this).device(key);
        };
    shown = -1;
    tick();
    FadeTransition fade = new FadeTransition(Duration.millis(145), content);
    fade.setFromValue(.5);
    fade.setToValue(1);
    fade.play();
  }

  private void tick() {
    if (stage.isIconified()) return;
    Snapshot s = app.monitor.latest();
    long now = System.currentTimeMillis();
    visible(emergency, app.stress.running());
    if (s.time() != shown || current.equals("stress") || current.equals("reports")) {
      shown = s.time();
      if (render != null) render.accept(s);
    }
    Event ev = app.notice.getAndSet(null);
    if (ev != null) {
      unread = true;
      if (ev.message().startsWith(t("na")) && ev.level().equals("WARN"))
        bell.setTooltip(new Tooltip(ev.message()));
      else toast(ev.message(), ev.level());
    }
    bell.setStyle(unread ? "-fx-border-color:-accent;" : "");
    if (now > until) visible(banner, false);
  }

  void toast(String message, String level) {
    var text = grow(label(message, level.equals("ERROR") ? "bad" : "link"));
    text.setWrapText(true);
    banner.getChildren().setAll(text, button("", "close", "bare", () -> visible(banner, false)));
    VBox.setMargin(banner, new Insets(0, 28, 14, 28));
    until = System.currentTimeMillis() + 5200;
    visible(banner, true);
  }

  boolean confirm(String key) {
    return confirmText(t(key));
  }

  boolean confirmText(String text) {
    var d = new Alert(Alert.AlertType.WARNING, text, ButtonType.OK, ButtonType.CANCEL);
    d.initOwner(stage);
    d.setTitle("SystemPulse");
    d.setHeaderText(t("warning"));
    d.getDialogPane().getStylesheets().setAll(root.getStylesheets());
    d.getDialogPane().setPrefWidth(490);
    ((Button) d.getDialogPane().lookupButton(ButtonType.CANCEL)).setText(t("cancel"));
    ((Button) d.getDialogPane().lookupButton(ButtonType.OK)).setDefaultButton(false);
    ((Button) d.getDialogPane().lookupButton(ButtonType.CANCEL)).setDefaultButton(true);
    return d.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
  }

  void copy(String group) {
    Snapshot s = app.monitor.latest();
    StringBuilder text = new StringBuilder("SystemPulse · " + date(s.time()) + "\n");
    DeviceSummary.cards(s, "").values().stream()
        .flatMap(Collection::stream)
        .filter(f -> (group == null || group.equals(f.group())) && !f.label().equals("temperature"))
        .forEach(f -> text.append(t(f.label())).append("  ").append(f.display()).append("\n"));
    s.readings().values().stream()
        .filter(r -> (group == null || group.equals(r.group())) && DeviceSummary.important(r))
        .forEach(r -> text.append(r.name()).append("  ").append(r.display()).append("\n"));
    clipboard(text.toString());
  }

  void clipboard(String text) {
    var data = new javafx.scene.input.ClipboardContent();
    data.putString(text);
    if (javafx.scene.input.Clipboard.getSystemClipboard().setContent(data))
      toast(t("copied"), "INFO");
  }

  private void remember() {
    maximized = stage.isMaximized();
    if (!maximized && !stage.isIconified()) {
      x = stage.getX();
      y = stage.getY();
      w = stage.getWidth();
      h = stage.getHeight();
    }
  }

  boolean trayAvailable() {
    return tray != null;
  }

  private void installTray() {
    try {
      if (!java.awt.SystemTray.isSupported()) return;
      var system = java.awt.SystemTray.getSystemTray();
      if (tray != null) system.remove(tray);
      var menu = new java.awt.PopupMenu();
      var open = new java.awt.MenuItem(t("open"));
      var exit = new java.awt.MenuItem(t("exit"));
      menu.add(open);
      menu.add(exit);
      var icon =
          new java.awt.TrayIcon(
              java.awt.Toolkit.getDefaultToolkit()
                  .createImage(getClass().getResource("/ui/mark16.png")),
              "SystemPulse",
              menu);
      icon.setImageAutoSize(true);
      java.awt.event.ActionListener show =
          e ->
              Platform.runLater(
                  () -> {
                    stage.show();
                    stage.setIconified(false);
                    stage.toFront();
                  });
      open.addActionListener(show);
      icon.addActionListener(show);
      exit.addActionListener(
          e ->
              Platform.runLater(
                  () -> {
                    if (!app.stress.running() || confirm("exitTest")) Platform.exit();
                  }));
      system.add(icon);
      tray = icon;
      Platform.setImplicitExit(false);
      stage.setOnHidden(
          e -> {
            // Allow JavaFX to finish detaching the native window before closing Glass.
            if (!stage.isIconified()) Platform.runLater(Platform::exit);
          });
    } catch (Exception | LinkageError ex) {
      tray = null;
    }
  }

  public void dispose() {
    if (clock != null) clock.stop();
    remember();
    cfg.put("width", (int) w);
    cfg.put("height", (int) h);
    cfg.put("x", (int) x);
    cfg.put("y", (int) y);
    cfg.put("max", maximized);
    if (tray != null) java.awt.SystemTray.getSystemTray().remove(tray);
  }
}
