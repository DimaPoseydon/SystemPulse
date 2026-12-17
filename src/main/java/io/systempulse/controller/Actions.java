package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.report.Export;
import io.systempulse.repository.Repository.TestEntry;
import io.systempulse.safety.Guard;
import io.systempulse.security.Windows;
import io.systempulse.stress.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

final class Actions {
  private final MainController c;
  private final Map<String, TextField> numbers = new LinkedHashMap<>();
  private final Map<String, CheckBox> flags = new LinkedHashMap<>();
  private final Map<String, int[]> ranges = new LinkedHashMap<>();
  private final int processors = Math.min(64, Runtime.getRuntime().availableProcessors());

  Actions(MainController c) {
    this.c = c;
  }

  Consumer<Snapshot> open(String key) {
    return switch (key) {
      case "stress" -> stress();
      case "reports" -> reports();
      case "settings" -> settings();
      default -> about();
    };
  }

  private ComboBox<String> choose(List<String> items, String value) {
    var box = new ComboBox<String>();
    box.getItems().addAll(items);
    box.setPrefWidth(190);
    box.setConverter(
        new StringConverter<>() {
          public String toString(String k) {
            return k == null ? "" : k.equals("ru") ? "Русский" : k.equals("en") ? "English" : t(k);
          }

          public String fromString(String s) {
            return box.getValue();
          }
        });
    box.setValue(items.contains(value) ? value : items.isEmpty() ? null : items.getFirst());
    return box;
  }

  private HBox field(String key, Node node) {
    return row(12, grow(label(t(key), "")), node);
  }

  private Node numeric(String key, int value, int min, int max) {
    var node = new TextField("" + value);
    node.setPrefWidth(78);
    node.setMinWidth(66);
    numbers.put(key, node);
    ranges.put(key, new int[] {min, max});
    node.setTextFormatter(
        new TextFormatter<String>(
            change -> change.getControlNewText().matches("[0-9]{0,6}") ? change : null));
    var range = label(min + "–" + max, "tiny muted");
    return row(8, grow(label(t(key), "")), range, node);
  }

  private int number(String key) {
    int value = Integer.parseInt(numbers.get(key).getText());
    int[] range = ranges.get(key);
    if (value < range[0] || value > range[1]) {
      numbers.get(key).requestFocus();
      throw new IllegalArgumentException(key);
    }
    return value;
  }

  private CheckBox flag(String key, String title, boolean def) {
    var box = new CheckBox(t(title));
    box.setSelected(c.cfg.flag(key, def));
    flags.put(key, box);
    return box;
  }

  private Node configNum(String key, int def, int min, int max) {
    return numeric(key, c.cfg.number(key, def, min, max), min, max);
  }

  private Consumer<Snapshot> settings() {
    var language = choose(List.of("ru", "en"), c.cfg.get("language", "ru"));
    language.setId("language");
    var tray = flag("tray", "tray", true);
    tray.setDisable(!c.trayAvailable());
    var startup = new CheckBox(t("autorun"));
    startup.setSelected(Windows.auto());
    startup.setDisable(!Windows.packaged());
    var general =
        panel(
            label(t("general"), "h2"),
            field("language", language),
            rule(),
            tray,
            startup,
            flag("pin", "pin", false),
            note("restrictedOptions"));
    var logging =
        panel(
            label(t("watch"), "h2"),
            configNum("interval", 2, 1, 60),
            configNum("record", 10, 1, 300),
            configNum("days", 7, 1, 365),
            note("settingsInfo"));
    var alerts =
        panel(
            label(t("thresholds"), "h2"),
            configNum("highCpu", 95, 10, 100),
            configNum("highRam", 90, 10, 100),
            configNum("lowDisk", 10, 1, 50),
            numeric("cpuLimit", c.cfg.limit("cpu"), 40, 90),
            numeric("gpuLimit", c.cfg.limit("gpu"), 40, 85),
            numeric("diskLimit", c.cfg.limit("disk"), 35, 65));
    var options = panel(label(t("notifications"), "h2"), flag("notify", "notify", true), rule());
    for (String key : List.of("heat", "cpu", "ram", "space", "smart", "missing", "stress", "error"))
      options.getChildren().add(flag("notify." + key, key, true));
    // Language changes apply immediately. Rebuild the translated controls while retaining
    // pending input (including empty or invalid fields) without applying unrelated settings.
    startup.setId("autoStart");
    numbers.forEach((key, field) -> field.setId("setting-" + key));
    flags.forEach((key, box) -> box.setId("setting-" + key.replace('.', '-')));
    language
        .valueProperty()
        .addListener(
            (observable, previous, newValue) -> {
              var selected = language.getValue();
              if (selected == null || selected.equals(c.cfg.get("language", "ru"))) return;
              double scroll = c.scroll.getVvalue();
              c.cfg.put("language", selected);
              c.app.save();
              c.reload();
              numbers
                  .values()
                  .forEach(
                      field ->
                          ((TextField) c.content.lookup("#" + field.getId()))
                              .setText(field.getText()));
              flags
                  .values()
                  .forEach(
                      box ->
                          ((CheckBox) c.content.lookup("#" + box.getId()))
                              .setSelected(box.isSelected()));
              ((CheckBox) c.content.lookup("#autoStart")).setSelected(startup.isSelected());
              c.scroll.setVvalue(scroll);
            });
    var apply =
        button(
            t("save"),
            null,
            "primary",
            () -> {
              try {
                var updates = new HashMap<String, Integer>();
                for (String k : numbers.keySet())
                  updates.put(
                      k.endsWith("Limit") ? "limit." + k.substring(0, k.length() - 5) : k,
                      number(k));
                if (startup.isSelected() != Windows.auto()) Windows.startup(startup.isSelected());
                updates.forEach(c.cfg::put);
                flags.forEach((k, v) -> c.cfg.put(k, v.isSelected()));
                c.cfg.put("language", language.getValue());
                c.stage.setAlwaysOnTop(c.cfg.flag("pin", false));
                c.app.save();
                c.app.monitor.refresh();
                c.reload();
                c.toast(t("settingsSaved"), "INFO");
              } catch (IllegalArgumentException ex) {
                c.toast(t("invalid"), "ERROR");
              } catch (RuntimeException ex) {
                c.toast(t("denied"), "ERROR");
              }
            });
    var reset =
        button(
            t("reset"),
            null,
            "",
            () -> {
              if (c.confirm("resetAsk")) {
                try {
                  if (Windows.auto()) Windows.startup(false);
                } catch (RuntimeException ex) {
                  c.toast(t("denied"), "ERROR");
                  return;
                }
                c.cfg.reset();
                c.stage.setAlwaysOnTop(false);
                c.app.save();
                c.app.monitor.refresh();
                c.reload();
              }
            });
    c.content
        .getChildren()
        .addAll(
            c.themePanel(),
            row(16, equal(new VBox(16, general, logging)), equal(new VBox(16, alerts, options))),
            row(10, reset, gap(), apply));
    return null;
  }

  private Consumer<Snapshot> about() {
    var top =
        panel(
            row(14, icon("sensors", 34), label("SystemPulse", "title"), label("1.3.1", "pill")),
            note("aboutText"),
            note("local"),
            rule(),
            field("privileges", label(t(Windows.admin() ? "admin" : "limited"), "h3")),
            field("Java", label(Runtime.version().toString(), "h3")),
            field("folder", label(c.app.home.toString(), "small")),
            note("tempSource"));
    if (Windows.HOST && !Windows.admin()) top.getChildren().add(note("adminHint"));
    if (Windows.HOST)
      top.getChildren()
          .add(
              button(
                  t("extended"),
                  "system",
                  "",
                  () -> {
                    if (c.confirm("confirmDiag"))
                      CompletableFuture.supplyAsync(Windows::diagnostics, c.app.io)
                          .thenAccept(
                              ok ->
                                  Platform.runLater(
                                      () ->
                                          c.toast(
                                              t(ok ? "done" : "denied"), ok ? "INFO" : "ERROR")));
                  }));
    var facts = new VBox(10);
    c.content.getChildren().addAll(top, panel(label(t("info"), "h2"), facts));
    return s -> {
      facts.getChildren().clear();
      DeviceSummary.facts(s, "system").stream()
          .forEach(f -> facts.getChildren().add(field(f.label(), label(f.display(), "h3"))));
    };
  }

  private FileChooser chooser(String suffix, String name) {
    var chooser = new FileChooser();
    chooser.setTitle(t("save"));
    chooser
        .getExtensionFilters()
        .add(new FileChooser.ExtensionFilter(suffix.toUpperCase(Locale.ROOT), "*." + suffix));
    chooser.setInitialFileName(
        "SystemPulse-"
            + name
            + "-"
            + time(System.currentTimeMillis(), "yyyyMMdd-HHmmss")
            + "."
            + suffix);
    return chooser;
  }

  private void save(Export.Format format, TestEntry test) {
    var file =
        chooser(
                format == null ? "db" : format.name().toLowerCase(Locale.ROOT),
                format == null ? "backup" : test == null ? "system" : "stress")
            .showSaveDialog(c.stage);
    if (file == null) return;
    var path = file.toPath();
    var s = c.app.monitor.latest();
    if (Files.exists(path)) {
      c.toast(t("fileExists"), "ERROR");
      return;
    }
    CompletableFuture<Void> task;
    if (format == null) task = c.app.db.backup(path);
    else {
      var input =
          test == null
              ? CompletableFuture.<TestResult>completedFuture(null)
              : c.app.db.result(test.id());
      task =
          input.thenAcceptAsync(
              r -> {
                try {
                  (r == null ? Export.system(s) : Export.test(r)).write(path, format);
                } catch (Exception e) {
                  throw new CompletionException(e);
                }
              },
              c.app.io);
    }
    task.whenComplete(
        (v, e) ->
            Platform.runLater(
                () -> {
                  if (e == null) c.toast(t("okExport") + " · " + file.getName(), "INFO");
                  else c.app.error(e);
                }));
  }

  private Consumer<Snapshot> reports() {
    var format = new ComboBox<Export.Format>();
    format.getItems().setAll(Export.Format.values());
    format.setValue(Export.Format.PDF);
    var system =
        button(t("exportSystem"), "export", "primary", () -> save(format.getValue(), null));
    var backup = button(t("backup"), "disk", "", () -> save(null, null));
    TableView<TestEntry> view = table();
    view.setPrefHeight(335);
    view.setPlaceholder(note("noTests"));
    col(view, "startTime", 185, item -> date(item.time()));
    col(view, "kind", 165, item -> t(item.kind()));
    col(view, "reason", 365, item -> t(item.reason()));
    var export =
        button(
            t("export"),
            "export",
            "primary",
            () -> save(format.getValue(), view.getSelectionModel().getSelectedItem()));
    export.disableProperty().bind(view.getSelectionModel().selectedItemProperty().isNull());
    VBox detail = new VBox(8);
    var latest = new TestResult[] {c.app.stress.completed()};
    view.getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (o, a, b) -> {
              detail.getChildren().clear();
              if (b != null)
                c.app
                    .db
                    .result(b.id())
                    .thenAccept(
                        r ->
                            Platform.runLater(
                                () -> {
                                  if (view.getSelectionModel().getSelectedItem() != b) return;
                                  detail.getChildren().add(RunSummary.card(r, null));
                                  if (!r.temperatures().isEmpty())
                                    detail.getChildren().add(RunSummary.temperatures(r));
                                  for (String err : r.errors())
                                    detail.getChildren().add(label(err, "bad"));
                                }));
            });
    Runnable reload =
        () ->
            c.app
                .db
                .tests()
                .thenAccept(
                    entries ->
                        Platform.runLater(
                            () -> {
                              view.getItems().setAll(entries);
                              view.getSelectionModel().selectFirst();
                            }));
    reload.run();
    c.content
        .getChildren()
        .addAll(
            panel(label(t("export"), "h2"), note("local"), row(12, format, system, gap(), backup)),
            panel(
                row(
                    12,
                    label(t("exportTest"), "h2"),
                    gap(),
                    tool("history", "refresh", reload),
                    export),
                detail,
                view,
                note("caution")));
    return s -> {
      system.setDisable(s.time() == 0);
      var last = c.app.stress.completed();
      if (last != latest[0]) {
        latest[0] = last;
        reload.run();
      }
    };
  }

  private Consumer<Snapshot> stress() {
    var kind = choose(Arrays.stream(TestPlan.Kind.values()).map(Enum::name).toList(), "CPU");
    var profile = choose(List.of("easy", "standard", "intense", "custom"), "standard");
    var charts = new TestCharts(c);
    int usual = Math.max(1, (processors * 3 + 3) / 4);
    var drive = choose(List.of(), "");
    drive.setPromptText(t("notSelected"));
    var driveRow = field("chooseDisk", drive);
    var left =
        panel(
            label(t("load"), "h2"),
            field("kind", kind),
            field("profile", profile),
            numeric("seconds", 60, 5, 3600),
            numeric("intensity", 85, 5, 100),
            numeric("threads", usual, 1, processors),
            numeric("memoryMiB", 512, 16, 4096),
            driveRow,
            note("profileInfo"));
    var right =
        panel(
            label(t("limit"), "h2"),
            numeric("cpuLimit", c.cfg.limit("cpu"), 40, 90),
            numeric("gpuLimit", c.cfg.limit("gpu"), 40, 85),
            numeric("diskLimit", c.cfg.limit("disk"), 35, 65),
            numeric("logSeconds", 1, 1, 60),
            numeric("minFreeMiB", 768, 512, 65536),
            numeric("minDiskMiB", 2048, 2048, 131072),
            note("statusError"));
    boolean[] editing = {false};
    var profileThreads = new String[] {Integer.toString(usual)};
    Runnable controls =
        () -> {
          String k = kind.getValue();
          boolean special = k.equals("DISK") || k.equals("GPU");
          var threads = numbers.get("threads");
          if (special != threads.isDisable()) {
            if (special) profileThreads[0] = threads.getText();
            threads.setDisable(special);
            threads.setText(special ? "1" : profileThreads[0]);
          }
          numbers.get("memoryMiB").setDisable(!List.of("RAM", "COMBINED", "STABILITY").contains(k));
          driveRow.setManaged(k.equals("DISK"));
          driveRow.setVisible(k.equals("DISK"));
          numbers.get("gpuLimit").setDisable(!k.equals("GPU"));
          numbers.get("diskLimit").setDisable(!k.equals("DISK"));
          numbers.get("minDiskMiB").setDisable(!k.equals("DISK"));
        };
    kind.setOnAction(
        e -> {
          editing[0] = true;
          controls.run();
          editing[0] = false;
        });
    controls.run();
    profile.setOnAction(
        e -> {
          if (editing[0] || profile.getValue().equals("custom")) return;
          int[] values =
              switch (profile.getValue()) {
                case "standard" -> new int[] {60, 85, usual, 512};
                case "intense" ->
                    new int[] {180, 100, processors, Math.min(2048, processors * 1024)};
                default -> new int[] {30, 50, Math.max(1, processors / 2), 128};
              };
          editing[0] = true;
          profileThreads[0] = Integer.toString(values[2]);
          if (numbers.get("threads").isDisable()) values[2] = 1;
          int i = 0;
          for (String key : List.of("seconds", "intensity", "threads", "memoryMiB"))
            numbers.get(key).setText("" + values[i++]);
          editing[0] = false;
        });
    numbers
        .values()
        .forEach(
            field ->
                field
                    .textProperty()
                    .addListener(
                        (o, a, b) -> {
                          if (!editing[0]) profile.setValue("custom");
                        }));
    var current = c.app.stress.active();
    if (current != null) {
      kind.setValue(current.kind().name());
      controls.run();
      profile.setValue("custom");
      int[] fields = {
        current.seconds(),
        current.intensity(),
        current.threads(),
        current.memoryMiB(),
        current.cpuLimit(),
        current.gpuLimit(),
        current.diskLimit(),
        current.logSeconds(),
        current.minFreeMiB(),
        current.minDiskMiB()
      };
      int index = 0;
      for (var field : numbers.values()) field.setText(Integer.toString(fields[index++]));
      if (!current.memory()) numbers.get("memoryMiB").setText("512");
      if (current.disk()) drive.setValue(current.drive());
    }
    boolean[] pending = {false};
    var status = label("", "h3");
    status.setWrapText(true);
    var progress = new ProgressBar(0);
    progress.setMaxWidth(Double.MAX_VALUE);
    var start =
        button(
            t("start"),
            "stress",
            "primary",
            () -> {
              if (pending[0] || c.app.stress.running()) return;
              try {
                var type = TestPlan.Kind.valueOf(kind.getValue());
                var plan =
                    new TestPlan(
                        type,
                        number("seconds"),
                        number("intensity"),
                        numbers.get("threads").isDisabled() ? 1 : number("threads"),
                        numbers.get("memoryMiB").isDisabled() ? 16 : number("memoryMiB"),
                        number("cpuLimit"),
                        number("gpuLimit"),
                        number("diskLimit"),
                        number("logSeconds"),
                        number("minFreeMiB"),
                        number("minDiskMiB"),
                        drive.getValue());
                plan.validate();
                var missing = Guard.missing(plan, c.app.monitor.latest());
                String warning = t("testWarning");
                if (!missing.isEmpty())
                  warning += "\n\n" + missingText(missing) + "\n" + t("noShutdown");
                if (!c.confirmText(warning)) return;
                pending[0] = true;
                left.setDisable(true);
                right.setDisable(true);
                CompletableFuture.runAsync(
                        () -> c.app.stress.start(plan, c.app.monitor.forStart(), true, missing),
                        c.app.io)
                    .whenComplete(
                        (ok, error) ->
                            Platform.runLater(
                                () -> {
                                  pending[0] = false;
                                  if (error != null)
                                    c.toast(
                                        t("blocked") + " · " + t(error.getCause().getMessage()),
                                        "ERROR");
                                }));
              } catch (IllegalArgumentException e) {
                c.toast(t("invalid"), "ERROR");
              }
            });
    var stop = button("STOP", null, "danger", () -> c.app.stress.stop("manual"));
    var safety = note("tempSource");
    safety.getStyleClass().add("small");
    var temperature = new CpuTemperature(false);
    var summary =
        style(panel(row(14, grow(status), temperature, start, stop), progress, safety), "runPanel");
    var resultBox = new VBox();
    resultBox.setVisible(false);
    resultBox.managedProperty().bind(resultBox.visibleProperty());
    TestResult[] displayed = {null};
    c.content
        .getChildren()
        .addAll(summary, resultBox, charts.view(), row(16, equal(left), equal(right)));
    return s -> {
      var engine = c.app.stress;
      var trace = engine.trace();
      boolean active = trace != null && trace.reason() == null;
      var p = active ? trace.plan() : null;
      var last = engine.completed();
      if (last != null && displayed[0] != last && !active) {
        resultBox.getChildren().setAll(RunSummary.card(last, () -> c.go("reports")));
        displayed[0] = last;
        c.scroll.setVvalue(0);
      }
      resultBox.setVisible(!active && !pending[0] && last != null);
      int threshold = c.cfg.limit("cpu");
      String configured = numbers.get("cpuLimit").getText();
      if (configured.matches("[0-9]{2}")) {
        int n = Integer.parseInt(configured);
        if (n >= 40 && n <= 90) threshold = n;
      }
      temperature.update(s, active ? p.cpuLimit() : threshold);
      boolean locked = active || pending[0];
      left.setDisable(locked);
      right.setDisable(locked);
      stop.setDisable(!active);
      stop.setVisible(active);
      stop.setManaged(active);
      start.setVisible(!active);
      start.setManaged(!active);
      var selected = active ? p.kind().name() : kind.getValue();
      var letters = new ArrayList<String>();
      if (Windows.HOST) letters.add("TEMP");
      s.readings().keySet().stream()
          .filter(k -> k.startsWith("disk.mount.") && s.value(k) != null)
          .map(k -> k.substring(k.length() - 1))
          .sorted()
          .forEach(letters::add);
      if (!drive.getItems().equals(letters)) {
        var before = drive.getValue();
        drive.getItems().setAll(letters);
        if (letters.contains(before)) drive.setValue(before);
        else drive.getSelectionModel().selectFirst();
      }
      var absent = new LinkedHashSet<String>();
      if (!Guard.measured(s, "cpu.temp")) absent.add("cpu.temp");
      if (selected.equals("GPU") && !Guard.measured(s, "gpu.temp")) absent.add("gpu.temp");
      String diskKey = "disk.mount." + (active ? p.drive() : drive.getValue());
      if (selected.equals("DISK") && !Guard.measured(s, diskKey)) absent.add(diskKey);
      String why = "";
      if (s.time() == 0) why = "wait";
      else if (!Guard.fresh(s, System.currentTimeMillis())) why = "refreshing";
      else if (s.value("ram.free") == null) why = "ramMissing";
      else if (selected.equals("DISK") && letters.isEmpty()) why = "noDiskTemp";
      start.setDisable(locked || !why.isEmpty());
      status.setText(
          active
              ? t("running")
                  + " · "
                  + t(selected)
                  + " · "
                  + duration(trace.elapsed())
                  + " / "
                  + duration(p.seconds())
                  + " · "
                  + p.intensity()
                  + "%"
              : pending[0]
                  ? t("wait")
                  : !why.isEmpty()
                      ? (why.equals("wait") || why.equals("refreshing") ? t("wait") : t("blocked"))
                      : t("ready"));
      String message =
          !why.isEmpty()
              ? t(why)
              : !absent.isEmpty() ? missingText(absent) + " " + t("noShutdown") : t("testInfo");
      if (selected.equals("DISK")) message += " " + t("diskHint");
      if (selected.equals("GPU")) message += " " + t("gpuHint");
      safety.setText(message);
      safety
          .getStyleClass()
          .setAll("label", "small", !why.isEmpty() || !absent.isEmpty() ? "warn" : "muted");
      progress.setVisible(active);
      progress.setManaged(active);
      progress.setProgress(
          trace == null ? 0 : Math.min(1, trace.elapsed() / (double) trace.plan().seconds()));
      charts.update(s, trace, selected);
    };
  }

  private static String missingText(Set<String> sensors) {
    return t("unmonitored")
        + " "
        + sensors.stream()
            .map(k -> k.startsWith("cpu.") ? "CPU" : k.startsWith("gpu.") ? "GPU" : t("drive"))
            .collect(java.util.stream.Collectors.joining(", "))
        + ".";
  }
}
