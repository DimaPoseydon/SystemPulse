package io.systempulse.controller;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.service.PulseService;
import io.systempulse.util.Text;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

@EnabledIfSystemProperty(named = "pulse.ui", matches = "true")
class DesktopTest {
  @TempDir Path home;
  MainController main;
  PulseService service;
  Stage stage;

  static void fx(Runnable task) throws Exception {
    FutureTask<Void> invocation = new FutureTask<>(task, null);
    Platform.runLater(invocation);
    invocation.get(6, TimeUnit.SECONDS);
  }

  void assertHeader() {
    assertEquals(3, main.tools.getChildren().size());
    for (var n : main.tools.getChildren()) {
      assertTrue(n instanceof Button);
      assertFalse("В реальном времени".equals(((Button) n).getText()));
      assertFalse("Компактный режим".equals(n.getAccessibleText()));
    }
  }

  void capture(String name) {
    if (!Boolean.getBoolean("pulse.capture")) return;
    try {
      var im = stage.getScene().snapshot(null);
      int w = (int) im.getWidth(), h = (int) im.getHeight();
      var buf = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
      var pixels = im.getPixelReader();
      for (int y = 0; y < h; y++)
        for (int x = 0; x < w; x++) buf.setRGB(x, y, pixels.getArgb(x, y));
      javax.imageio.ImageIO.write(buf, "png", Path.of("target", name + ".png").toFile());
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  @SuppressWarnings("unchecked")
  private void changeLanguage(String id) {
    ComboBox<String> box = (ComboBox<String>) main.content.lookup("#language");
    box.getSelectionModel().select(id);
    main.root.applyCss();
    main.root.layout();
    assertEquals(id, service.settings.get("language", ""));
  }

  @SuppressWarnings("unchecked")
  private TableView<io.systempulse.dto.ProcessRow> processList() {
    return (TableView<io.systempulse.dto.ProcessRow>) main.content.lookup("#processTable");
  }

  @Test
  void allSectionsAndUiHeartbeat() throws Exception {
    List<Throwable> errors = new CopyOnWriteArrayList<>();
    Platform.startup(
        () -> {
          Thread.currentThread().setUncaughtExceptionHandler((t, e) -> errors.add(e));
          Platform.setImplicitExit(false);
        });
    service = new PulseService(home);
    service.settings.put("interval", 1);
    service.settings.put("record", 2);
    try {
      fx(
          () -> {
            try {
              stage = new Stage();
              main = new MainController(stage, service);
              var loader = new FXMLLoader(getClass().getResource("/ui/shell.fxml"));
              loader.setController(main);
              Parent root = loader.load();
              stage.setScene(new Scene(root));
              main.open();
              stage.show();
              service.monitor.start();
            } catch (Exception ex) {
              throw new AssertionError(ex);
            }
          });
      for (int i = 0; i < 60 && service.monitor.latest().value("cpu.load") == null; i++)
        Thread.sleep(150);
      assertNotNull(service.monitor.latest().value("cpu.load"));
      for (String page :
          List.of(
              "devices",
              "cpu",
              "gpu",
              "ram",
              "disk",
              "net",
              "battery",
              "board",
              "processes",
              "sensors",
              "stress",
              "history",
              "reports",
              "events",
              "settings",
              "about",
              "dashboard")) {
        fx(
            () -> {
              main.go(page);
              main.root.applyCss();
              main.root.layout();
              assertFalse(main.content.getChildren().isEmpty());
            });
        Thread.sleep(260);
        fx(
            () -> {
              assertEquals(Text.t(page), main.title.getText());
              assertHeader();
              if (List.of("cpu", "dashboard", "sensors", "stress").contains(page))
                assertNotNull(main.content.lookup(".temperature"), page);
              if (page.equals("stress")) {
                assertNotNull(main.content.lookup("#loadChart"));
                assertNotNull(main.content.lookup("#detailChart"));
                Button start = (Button) main.content.lookup(".primary");
                assertEquals(Text.t("start"), start.getText());
                assertFalse(start.isDisabled());
              }
              if (page.equals("dashboard")) {
                assertTrue(
                    main.content.lookupAll(".button").stream()
                        .anyMatch(
                            n -> n instanceof Button b && b.getText().equals(Text.t("devices"))));
              }
              capture(page);
            });
      }
      fx(
          () -> {
            var sample = new io.systempulse.hardware.Frame();
            sample.source = "SystemPulse";
            var widget = new CpuTemperature(false);
            sample.temp("cpu.temp", "cpuTemp", 82.5);
            widget.update(sample.snapshot(), 85);
            assertTrue(widget.getStyleClass().contains("warm"));
            assertTrue(widget.getAccessibleText().contains("82.5 °C"));
            sample.temp("cpu.temp", "cpuTemp", 86);
            widget.update(sample.snapshot(), 85);
            assertTrue(widget.getStyleClass().contains("hot"));
            widget.update(io.systempulse.dto.Snapshot.empty(), 85);
            assertFalse(widget.getStyleClass().contains("hot"));
            main.go("settings");
          });
      Thread.sleep(320);
      fx(
          () -> {
            var field = (TextField) main.content.lookup(".text-field");
            assertNotNull(field);
            field.setText("23");
            assertEquals(8, main.content.lookupAll(".themeChoice").size());
            for (String choice :
                List.of(
                    "night", "sand", "forest", "wine", "dark", "light", "systemTheme", "violet")) {
              var btn = (Button) main.content.lookup("#theme-" + choice);
              btn.fire();
              assertEquals(choice, service.settings.get("theme", ""));
              assertEquals(1, main.content.lookupAll(".themeChoice.active").size());
              assertTrue(btn.getStyleClass().contains("active"));
              assertEquals("23", field.getText());
              assertSame(field, main.content.lookup(".text-field"));
              main.root.applyCss();
              main.root.layout();
            }
          });
      Thread.sleep(260);
      fx(
          () -> {
            ((TextField) main.content.lookup("#setting-days")).setText("45");
            ((CheckBox) main.content.lookup("#setting-pin")).setSelected(true);
            changeLanguage("en");
            assertEquals("Settings", main.title.getText());
            assertEquals("45", ((TextField) main.content.lookup("#setting-days")).getText());
            assertTrue(((CheckBox) main.content.lookup("#setting-pin")).isSelected());
            assertFalse(service.settings.flag("pin", false));
            assertNotEquals("45", service.settings.get("days", ""));
            changeLanguage("ru");
            assertEquals("Настройки", main.title.getText());
            capture("settingsViolet");
            main.go("devices");
          });
      Thread.sleep(350);
      fx(
          () -> {
            capture("devicesViolet");
            main.go("dashboard");
          });
      Thread.sleep(350);
      fx(
          () -> {
            capture("dashboardViolet");
            var tile = main.content.lookup(".temperature");
            Platform.runLater(
                () -> {
                  var dialog =
                      javafx.stage.Window.getWindows().stream()
                          .filter(
                              w ->
                                  w != stage
                                      && w.isShowing()
                                      && w.getScene().lookup("#theme-night") != null)
                          .findFirst()
                          .orElseThrow();
                  try {
                    ((Button) dialog.getScene().lookup("#theme-night")).fire();
                    assertTrue(
                        dialog
                            .getScene()
                            .getRoot()
                            .getStylesheets()
                            .getFirst()
                            .contains("night.css"));
                  } finally {
                    dialog.hide();
                  }
                });
            ((Button) main.tools.getChildren().get(1)).fire();
            assertSame(tile, main.content.lookup(".temperature"));
            assertEquals("night", service.settings.get("theme", ""));
          });
      Thread.sleep(330);
      fx(
          () -> {
            capture("dashboardNight");
            main.go("stress");
          });
      var plan =
          new io.systempulse.stress.TestPlan(
              io.systempulse.stress.TestPlan.Kind.CPU,
              8,
              80,
              1,
              16,
              85,
              80,
              55,
              10,
              512,
              2048,
              null);
      var snap = service.monitor.latest();
      service.stress.start(plan, snap, true, io.systempulse.safety.Guard.missing(plan, snap));
      Thread.sleep(3400);
      assertTrue(service.stress.running());
      assertTrue(service.stress.trace().samples().size() >= 3);
      assertTrue(
          service.stress.trace().samples().getLast().values().get("test.batchesPerSecond") > 0);
      fx(
          () -> {
            capture("running");
            main.go("devices");
            main.go("stress");
            var stop = (Button) main.content.lookup(".danger");
            assertTrue(stop.isVisible());
            stop.fire();
          });
      Thread.sleep(500);
      assertFalse(service.stress.running());
      assertEquals("manual", service.stress.trace().reason());
      fx(
          () -> {
            assertNotNull(main.content.lookup("#miniReport"));
            capture("completed");
            main.go("reports");
          });
      Thread.sleep(650);
      fx(
          () -> {
            assertNotNull(main.content.lookup("#miniReport"));
            capture("reportsAfter");
            main.go("settings");
            changeLanguage("en");
            main.go("processes");
          });
      Thread.sleep(1250);
      assertEquals("en", service.db.settings().get().get("language"));
      fx(
          () -> {
            assertEquals("Processes", main.title.getText());
            var table = processList();
            assertTrue(table.getItems().size() > 0);
            var search = (TextField) main.content.lookup("#processSearch");
            search.setText("unmatched0000000000");
            assertTrue(table.getItems().isEmpty());
            search.setText("" + ProcessHandle.current().pid());
            var thisProcess =
                table.getItems().stream()
                    .filter(p -> p.pid() == ProcessHandle.current().pid())
                    .findFirst()
                    .orElseThrow();
            table.getSelectionModel().select(thisProcess);
            search.clear();
            assertTrue(thisProcess.sameProcess(table.getSelectionModel().getSelectedItem()));
            ((Button) main.content.lookup("#pauseProcess")).fire();
            assertEquals(
                "Resume list updates", main.content.lookup("#pauseProcess").getAccessibleText());
            capture("processesEn");
          });
      Thread.sleep(1150);
      fx(
          () -> {
            assertEquals(
                ProcessHandle.current().pid(),
                processList().getSelectionModel().getSelectedItem().pid());
            ((Button) main.content.lookup("#pauseProcess")).fire();
          });
      Thread.sleep(1350);
      fx(
          () -> {
            assertEquals(
                ProcessHandle.current().pid(),
                processList().getSelectionModel().getSelectedItem().pid());
            ((ToggleButton) main.content.lookup("#scope-busyTasks")).fire();
            assertTrue(
                processList().getItems().stream().allMatch(io.systempulse.dto.ProcessRow::busy));
            main.go("dashboard");
          });
      fx(
          () -> {
            stage.setWidth(1030);
            stage.setHeight(735);
            service.settings.put("theme", "dark");
            service.settings.put("language", "en");
            main.reload();
          });
      Thread.sleep(500);
      fx(
          () -> {
            assertEquals("Overview", main.title.getText());
            capture("narrow");
            main.go("devices");
          });
      Thread.sleep(400);
      fx(
          () -> {
            capture("devicesDark");
            main.go("stress");
          });
      Thread.sleep(450);
      fx(
          () -> {
            capture("stressDark");
            main.go("processes");
          });
      Thread.sleep(480);
      fx(
          () -> {
            capture("processNarrow");
            main.go("dashboard");
          });
      fx(
          () -> {
            stage.setWidth(1390);
            stage.setHeight(920);
            service.settings.put("language", "ru");
            main.reload();
          });
      long start = service.monitor.latest().time();
      int seconds = Integer.getInteger("pulse.soak", 4);
      var latency = new ArrayList<Long>();
      for (int i = 0; i < seconds * 4; i++) {
        Thread.sleep(250);
        long at = System.nanoTime();
        fx(() -> assertTrue(stage.isShowing()));
        latency.add((System.nanoTime() - at) / 1000000);
      }
      assertTrue(service.monitor.latest().time() > start);
      System.out.printf(
          "JavaFX heartbeat: %d samples, worst FX dispatch %d ms; %d sensor samples%n",
          latency.size(),
          Collections.max(latency),
          service.monitor.history.points("cpu.load").size());
      fx(
          () -> {
            capture("dark");
            service.settings.put("theme", "light");
            main.reload();
          });
      Thread.sleep(460);
      fx(
          () -> {
            capture("light");
            main.go("cpu");
          });
      fx(this::assertHeader);
      service.db.result(io.systempulse.report.ReportMetricTest.example()).get(4, TimeUnit.SECONDS);
      for (String lang : List.of("ru", "en")) {
        fx(
            () -> {
              service.settings.put("language", lang);
              service.settings.put("theme", "violet");
              main.reload();
              main.go("reports");
            });
        Thread.sleep(800);
        fx(
            () -> {
              var grid = main.content.lookup("#reportTemperatures");
              assertNotNull(grid);
              var labels =
                  grid.lookupAll(".label").stream()
                      .filter(Label.class::isInstance)
                      .map(n -> ((Label) n).getText())
                      .toList();
              assertTrue(
                  labels.contains(lang.equals("ru") ? "Температура видеокарты" : "GPU temperature"),
                  labels.toString());
              assertTrue(
                  labels.contains(lang.equals("ru") ? "Температура процессора" : "CPU temperature"),
                  labels.toString());
              assertFalse(labels.contains("cpu.temp"));
              assertFalse(labels.contains("gpu.temp"));
              assertTrue(
                  labels.containsAll(
                      List.of("54.9 °C", "67.8 °C", "69.9 °C", "52 °C", "52.4 °C", "54 °C")),
                  labels.toString());
              capture("reportLabels" + lang);
            });
      }
      assertTrue(errors.isEmpty(), errors.toString());
    } finally {
      fx(
          () -> {
            if (main != null) main.dispose();
            stage.hide();
          });
      service.close();
      Platform.exit();
    }
  }
}
