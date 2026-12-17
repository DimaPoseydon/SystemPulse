package io.systempulse.controller;

import static io.systempulse.util.Text.*;
import static io.systempulse.view.Ui.*;

import io.systempulse.dto.Snapshot;
import io.systempulse.hardware.WinKernels;
import io.systempulse.model.Fact;
import io.systempulse.security.Windows;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.util.StringConverter;

/** The overview uses the same snapshot as the dashboard, the Windows list uses SetupAPI. */
final class Devices {
  private record Entry(int group, String name, String maker, String driver, int problem) {
    String status() {
      return problem < 0
          ? t("na")
          : problem == 0
              ? t("deviceOK")
              : problem == 22 ? t("disabledDevice") : t("deviceCode") + " " + problem;
    }
  }

  private static final List<String> GROUPS =
      List.of(
          "all",
          "groupCpu",
          "groupVideo",
          "disk",
          "groupNet",
          "groupMedia",
          "groupInput",
          "system",
          "other",
          "mainDevices");
  private static final List<String> ICONS =
      List.of("devices", "cpu", "gpu", "disk", "net", "sensors", "board", "system", "devices");
  private final MainController c;
  private final TextField search = new TextField();
  private final VBox body = new VBox(14);
  private final ListView<Entry> rows = new ListView<>();
  private final ComboBox<String> group = new ComboBox<>();
  private final Label count = label("", "small muted");
  private final Label hint = note("wait");
  private final ToggleGroup tabs = new ToggleGroup();
  private final ToggleButton summary = new ToggleButton(t("overviewDevices"));
  private final ToggleButton windows = new ToggleButton(t("windowsDevices"));
  private final List<Entry> all = new ArrayList<>();
  private Snapshot snapshot = Snapshot.empty();
  private boolean loading;
  private Map<String, List<Fact>> shown = Map.of();
  private final List<Label> values = new ArrayList<>();

  Devices(MainController c) {
    this.c = c;
  }

  Consumer<Snapshot> build() {
    summary.setToggleGroup(tabs);
    windows.setToggleGroup(tabs);
    summary.setSelected(true);
    windows.setVisible(Windows.HOST);
    windows.setManaged(Windows.HOST);
    search.setPromptText(t("deviceSearch"));
    search.setPrefWidth(245);
    search.setMinWidth(105);
    search.textProperty().addListener((o, a, b) -> render());
    group.getItems().setAll(GROUPS);
    group.setValue("mainDevices");
    group.setConverter(
        new StringConverter<>() {
          public String toString(String value) {
            return t(value);
          }

          public String fromString(String value) {
            return group.getValue();
          }
        });
    group.setPrefWidth(226);
    group.setOnAction(e -> filter());
    rows.setFixedCellSize(78);
    rows.setPlaceholder(hint);
    rows.setCellFactory(
        view ->
            new ListCell<>() {
              @Override
              protected void updateItem(Entry item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                setGraphic(null);
                if (empty || item == null) return;
                String key = ICONS.get(item.group);
                var name = label(item.name, "h3");
                var subtitle =
                    label(
                        join(
                            t(GROUPS.get(item.group)),
                            DeviceSummary.useful(item.maker) ? item.maker : ""),
                        "muted small");
                name.setMinWidth(0);
                subtitle.setMinWidth(0);
                var text = grow(new VBox(5, name, subtitle));
                text.setPrefWidth(0);
                var state =
                    label(
                        item.status(),
                        "pill "
                            + (item.problem == 0 ? "positive" : item.problem < 0 ? "warn" : "bad"));
                state.setMinWidth(Region.USE_PREF_SIZE);
                var line = row(14, badge(key), text, state, icon("next", 15));
                line.prefWidthProperty().bind(view.widthProperty().subtract(52));
                line.setMaxWidth(Region.USE_PREF_SIZE);
                setGraphic(line);
              }
            });
    rows.getStyleClass().add("deviceList");
    rows.prefHeightProperty().bind(c.stage.heightProperty().subtract(290));
    rows.setMinHeight(330);
    rows.setOnMouseClicked(
        e -> {
          if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
            var node = e.getPickResult().getIntersectedNode();
            while (node != null && !(node instanceof ListCell<?>)) node = node.getParent();
            if (node instanceof ListCell<?> cell && cell.getItem() instanceof Entry item)
              details(item);
          }
        });
    rows.setOnKeyPressed(
        e -> {
          var item = rows.getSelectionModel().getSelectedItem();
          if (e.getCode() == KeyCode.ENTER && item != null) details(item);
        });
    tabs.selectedToggleProperty()
        .addListener(
            (o, a, b) -> {
              if (b == null) {
                tabs.selectToggle(a);
                return;
              }
              if (b == windows && all.isEmpty()) scan();
              render();
            });
    var refresh =
        tool(
            "history",
            "refresh",
            () -> {
              snapshot = c.app.monitor.latest();
              if (windows.isSelected()) scan();
              render();
            });
    var header =
        row(10, summary, windows, gap(), search, refresh, tool("copy", "copy", this::copyVisible));
    c.content.getChildren().addAll(header, body);
    return s -> {
      snapshot = s;
      if (!windows.isSelected()) render();
    };
  }

  private void scan() {
    if (loading) return;
    loading = true;
    hint.setText(t("wait"));
    CompletableFuture.supplyAsync(
            () -> {
              var result = new ArrayList<Entry>();
              var api = WinKernels.API;
              if (api == null
                  || api.enumerateDevices(
                          (g, n, m, ty, d, l, id, p) ->
                              result.add(new Entry(g, n.toString(), m.toString(), d.toString(), p)))
                      != 1) throw new IllegalStateException("SetupAPI");
              return result;
            },
            c.app.io)
        .whenComplete(
            (list, error) ->
                Platform.runLater(
                    () -> {
                      loading = false;
                      all.clear();
                      if (error == null)
                        all.addAll(
                            list.stream()
                                .distinct()
                                .sorted(
                                    Comparator.comparing((Entry e) -> e.problem <= 0)
                                        .thenComparingInt(Entry::group)
                                        .thenComparing(Entry::name))
                                .toList());
                      hint.setText(t(error == null ? "notFound" : "reasonMissing"));
                      filter();
                    }));
  }

  private static String join(String... parts) {
    return String.join("  ·  ", Arrays.stream(parts).filter(s -> !s.isBlank()).distinct().toList());
  }

  private static StackPane badge(String key) {
    return style(new StackPane(icon(key, 21)), "tileIcon " + key);
  }

  private void copyVisible() {
    StringBuilder text = new StringBuilder();
    if (windows.isSelected()) {
      for (var entry : rows.getItems())
        text.append(join(entry.name, entry.maker, entry.driver, entry.status())).append("\n");
    } else {
      shown.forEach(
          (key, facts) -> {
            text.append(t(key)).append("\n");
            for (Fact f : facts)
              text.append(t(f.label())).append("  ").append(f.display()).append("\n");
            text.append("\n");
          });
    }
    if (!text.isEmpty()) c.clipboard(text.toString());
  }

  private static boolean primary(Entry d) {
    if (d.problem > 0) return true;
    if (d.group < 1 || d.group > 6) return false;
    String name = d.name.toLowerCase(Locale.ROOT);
    return !name.contains("wan miniport")
        && !name.contains("минипорт wan")
        && !name.contains("root enumerator");
  }

  private void filter() {
    String q = search.getText().strip().toLowerCase(Locale.ROOT);
    int index = group.getSelectionModel().getSelectedIndex();
    var found =
        all.stream()
            .filter(
                d ->
                    (index <= 0
                            || d.group == index
                            || index == GROUPS.size() - 1 && (!q.isEmpty() || primary(d)))
                        && join(d.name, d.maker, d.driver, d.status(), t(GROUPS.get(d.group)))
                            .toLowerCase(Locale.ROOT)
                            .contains(q))
            .toList();
    rows.getItems().setAll(found);
    count.setText(loading ? t("wait") : t("found") + "  " + found.size() + " / " + all.size());
  }

  private void details(Entry item) {
    var d = new Dialog<ButtonType>();
    d.initOwner(c.stage);
    d.setTitle(t("details"));
    var pane = d.getDialogPane();
    pane.getStylesheets().setAll(c.root.getStylesheets());
    var title = grow(label(item.name, "h2"));
    title.setWrapText(true);
    var info = new VBox(12, row(12, badge(ICONS.get(item.group)), title), rule());
    for (var pair :
        List.of(
            new String[] {"status", item.status()},
            new String[] {"vendor", item.maker},
            new String[] {"driver", item.driver}))
      if (DeviceSummary.useful(pair[1])) info.getChildren().add(property(t(pair[0]), pair[1]));
    var scroll = new ScrollPane(info);
    scroll.setFitToWidth(true);
    scroll.setPrefViewportWidth(530);
    scroll.setMaxHeight(450);
    pane.setContent(scroll);
    pane.getButtonTypes().add(new ButtonType(t("close"), ButtonBar.ButtonData.CANCEL_CLOSE));
    d.showAndWait();
  }

  static HBox property(String key, String value) {
    var k = label(key, "muted small");
    k.setWrapText(true);
    k.setMinWidth(85);
    k.setPrefWidth(112);
    var v = grow(label(value, "h3"));
    v.setWrapText(true);
    v.setPrefWidth(80);
    v.setMinHeight(Region.USE_PREF_SIZE);
    var line = style(row(12, k, v), "propertyLine");
    line.setAlignment(Pos.TOP_LEFT);
    return line;
  }

  private void render() {
    if (windows.isSelected()) {
      shown = Map.of();
      if (rows.getScene() == null) {
        body.getChildren().setAll(panel(row(12, group, gap(), count), rows));
      }
      filter();
      return;
    }
    var next = DeviceSummary.cards(snapshot, search.getText());
    if (!next.isEmpty()
        && shown.keySet().equals(next.keySet())
        && next.entrySet().stream()
            .allMatch(
                entry ->
                    entry.getValue().stream()
                        .map(Fact::label)
                        .toList()
                        .equals(shown.get(entry.getKey()).stream().map(Fact::label).toList()))) {
      int i = 0;
      for (var list : next.values()) for (var fact : list) values.get(i++).setText(fact.display());
      shown = next;
      return;
    }
    shown = next;
    values.clear();
    var cards = new ArrayList<VBox>();
    for (var entry : next.entrySet()) {
      String key = entry.getKey();
      String destination = key.equals("system") ? "about" : key;
      var header =
          row(
              10,
              badge(key),
              grow(label(t(key), "h2")),
              tip(button("", "next", "bare", () -> c.go(destination)), t("details")));
      var card = style(panel(header, rule()), "deviceCard");
      card.setSpacing(6);
      for (Fact fact : entry.getValue()) {
        var line = property(t(fact.label()), fact.display());
        values.add((Label) line.getChildren().getLast());
        card.getChildren().add(line);
      }
      cards.add(card);
    }
    body.getChildren().clear();
    for (int i = 0; i < cards.size(); i += 2) {
      var line =
          row(
              16,
              equal(cards.get(i)),
              i + 1 < cards.size() ? equal(cards.get(i + 1)) : equal(new Region()));
      line.setAlignment(Pos.TOP_LEFT);
      body.getChildren().add(line);
    }
    if (cards.isEmpty())
      body.getChildren().add(panel(note(snapshot.time() == 0 ? "wait" : "notFound")));
  }
}
