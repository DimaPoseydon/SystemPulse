package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.*;
import io.systempulse.model.*;
import io.systempulse.repository.Repository.Event;
import io.systempulse.view.TimelinePane;
import java.util.*;
import java.util.function.*;
import javafx.application.Platform;
import javafx.collections.*;
import javafx.collections.transformation.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

final class DataPages {
  private final MainController c;

  DataPages(MainController c) {
    this.c = c;
  }

  Consumer<Snapshot> open(String key) {
    return switch (key) {
      case "events" -> events();
      case "history" -> history();
      default -> device("sensors");
    };
  }

  private <T> Consumer<List<T>> items(TableView<T> view) {
    ObservableList<T> source = FXCollections.observableArrayList();
    SortedList<T> sorted = new SortedList<>(source);
    sorted.comparatorProperty().bind(view.comparatorProperty());
    view.setItems(sorted);
    return source::setAll;
  }

  private TextField search() {
    var field = new TextField();
    field.setPromptText(t("search") + "…");
    field.setPrefWidth(270);
    return field;
  }

  private Consumer<Snapshot> events() {
    var view = io.systempulse.view.Ui.<Event>table();
    var data = items(view);
    col(view, "time", 180, e -> date(e.time()));
    col(view, "level", 95, Event::level);
    col(view, "event", 540, Event::message);
    var only = new CheckBox(t("notifications"));
    Runnable reload =
        () ->
            c.app
                .db
                .events(only.isSelected())
                .thenAccept(list -> Platform.runLater(() -> data.accept(list)));
    only.setOnAction(e -> reload.run());
    reload.run();
    c.content
        .getChildren()
        .add(panel(row(12, only, gap(), button(t("refresh"), "history", "", reload)), view));
    return s -> reload.run();
  }

  private ComboBox<Reading> selector(TimelinePane chart) {
    var box = new ComboBox<Reading>();
    box.setMaxWidth(465);
    box.setPrefWidth(355);
    box.setPromptText(t("select"));
    box.setConverter(
        new StringConverter<>() {
          public String toString(Reading m) {
            return m == null ? "" : m.name() + "  ·  " + m.unit();
          }

          public Reading fromString(String value) {
            return box.getValue();
          }
        });
    box.setOnAction(e -> chart.select(box.getValue()));
    return box;
  }

  private Consumer<Snapshot> history() {
    var chart = new TimelinePane(c.app.db, c.app.monitor.history, c.cfg, true, false);
    var box = selector(chart);
    var filter = search();
    var catalog = new ArrayList<Reading>();
    Runnable select =
        () -> {
          String q = filter.getText().toLowerCase(Locale.ROOT);
          box.getItems()
              .setAll(
                  catalog.stream()
                      .filter(m -> (m.id() + " " + m.name()).toLowerCase(Locale.ROOT).contains(q))
                      .toList());
          box.getSelectionModel().selectFirst();
          chart.select(box.getValue());
        };
    Runnable load =
        () ->
            c.app
                .db
                .catalog()
                .thenAccept(
                    list ->
                        Platform.runLater(
                            () -> {
                              catalog.clear();
                              catalog.addAll(list);
                              select.run();
                            }));
    load.run();
    filter.textProperty().addListener((o, a, b) -> select.run());
    c.content
        .getChildren()
        .addAll(panel(row(10, filter, box, gap(), tool("history", "refresh", load))), chart);
    return s -> {
      if (catalog.isEmpty()) load.run();
      chart.tick(s);
    };
  }

  private record Row(Reading m, String min, String avg, String max, String star) {}

  Consumer<Snapshot> device(String group) {
    boolean all = group.equals("sensors");
    var chart = new TimelinePane(c.app.db, c.app.monitor.history, c.cfg, false, false);
    var selector = selector(chart);
    var view = io.systempulse.view.Ui.<Row>table();
    var data = items(view);
    view.setPrefHeight(all ? 410 : 320);
    var filter = search();
    var fav = new CheckBox(t("favorite"));
    var favorites = c.cfg.selected("fav", "");
    var star = col(view, "★", 48, Row::star);
    star.setMaxWidth(53);
    col(view, "sensor", 218, r -> r.m.name());
    col(view, "current", 138, r -> r.m.display());
    col(view, "min", 89, Row::min);
    col(view, "avg", 89, Row::avg);
    col(view, "max", 89, Row::max);
    col(view, "source", 176, r -> r.m.hint());
    var hint = note("select");
    var facts = new VBox(4);
    var displayedFacts = new ArrayList<Fact>();
    var info = new TitledPane(t("details"), facts);
    info.setAnimated(true);
    var copy = tool("copy", "copy", () -> c.copy(all ? null : group));
    var temp = new CpuTemperature(false);
    boolean showTemp = all || group.equals("cpu");
    var heading = row(10, selector, gap());
    if (showTemp) heading.getChildren().add(temp);
    heading.getChildren().add(copy);
    var top = panel(heading);
    if (!all) top.getChildren().add(info);
    var list = panel(row(12, filter, fav, gap(), label(t("watch"), "muted small")), view, hint);
    var access = note("cpuAccess");
    if (showTemp && io.systempulse.security.Windows.HOST) top.getChildren().add(access);
    if (all) c.content.getChildren().addAll(top, list, chart);
    else c.content.getChildren().addAll(top, chart, list);
    List<String> signatures = new ArrayList<>();
    Consumer<Snapshot> refresh =
        s -> {
          if (showTemp) temp.update(s, c.cfg.limit("cpu"));
          boolean showAccess = s.time() > 0 && CpuTemperature.measured(s) == null;
          if (showAccess && showTemp) access.setText(CpuTemperature.explanation(s));
          access.setManaged(showAccess);
          access.setVisible(showAccess);
          var metrics =
              s.readings().values().stream()
                  .filter(m -> all || m.group().equals(group) && DeviceSummary.important(m))
                  .toList();
          var ids = metrics.stream().map(Reading::id).toList();
          if (!signatures.equals(ids)) {
            signatures.clear();
            signatures.addAll(ids);
            String selected =
                selector.getValue() == null
                    ? (group.equals("cpu") && CpuTemperature.measured(s) != null
                        ? "cpu.temp"
                        : group + ".load")
                    : selector.getValue().id();
            selector.getItems().setAll(metrics);
            Reading m =
                metrics.stream()
                    .filter(a -> a.id().equals(selected))
                    .findFirst()
                    .orElseGet(
                        () ->
                            metrics.stream()
                                .filter(a -> a.value() != null)
                                .findFirst()
                                .orElse(metrics.isEmpty() ? null : metrics.getFirst()));
            selector.setValue(m);
            chart.select(m);
          }
          chart.tick(s);
          var picked = selector.getValue();
          var actual = picked == null ? null : s.readings().get(picked.id());
          if (actual != null)
            hint.setText(actual.name() + "  ·  " + actual.display() + "  ·  " + actual.hint());
          String q = filter.getText().toLowerCase(Locale.ROOT);
          var rows = new ArrayList<Row>();
          for (var m : metrics) {
            boolean favorite = favorites.contains(m.id());
            if (fav.isSelected() && !favorite
                || !(m.name() + " " + m.id() + " " + m.source())
                    .toLowerCase(Locale.ROOT)
                    .contains(q)) continue;
            var st = c.app.monitor.history.stats(m.id());
            rows.add(
                new Row(
                    m,
                    st.getCount() > 0 ? num(st.getMin()) : "—",
                    st.getCount() > 0 ? num(st.getAverage()) : "—",
                    st.getCount() > 0 ? num(st.getMax()) : "—",
                    favorite ? "★" : "☆"));
          }
          data.accept(rows);
          if (!all) {
            var details = DeviceSummary.facts(s, group);
            if (!details.equals(displayedFacts) || facts.getChildren().isEmpty()) {
              displayedFacts.clear();
              displayedFacts.addAll(details);
              facts.getChildren().clear();
              for (Fact f : details)
                if (!f.label().equals("temperature"))
                  facts.getChildren().add(Devices.property(t(f.label()), f.display()));
              if (details.isEmpty()) facts.getChildren().add(note("reasonMissing"));
            }
          }
        };
    view.setRowFactory(
        v -> {
          var r = new TableRow<Row>();
          r.setOnMouseClicked(
              e -> {
                if (r.isEmpty()) return;
                var item = r.getItem().m;
                if (e.getX() < star.getWidth()) {
                  if (!favorites.add(item.id())) favorites.remove(item.id());
                  c.cfg.put("fav", String.join(",", favorites));
                  c.app.save();
                } else {
                  selector.setValue(item);
                  chart.select(item);
                }
                refresh.accept(c.app.monitor.latest());
              });
          return r;
        });
    filter.textProperty().addListener((o, a, b) -> refresh.accept(c.app.monitor.latest()));
    fav.setOnAction(e -> refresh.accept(c.app.monitor.latest()));
    return refresh;
  }
}
