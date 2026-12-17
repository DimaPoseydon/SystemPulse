package io.systempulse.view;

import static io.systempulse.util.Text.*;

import io.systempulse.monitoring.History.Point;
import java.util.*;
import java.util.function.*;
import javafx.scene.canvas.*;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.paint.*;
import javafx.scene.text.*;

public final class Plot extends Region {
  public record Line(String name, String key, List<Point> data) {}

  private final Canvas canvas = new Canvas();
  private final boolean tiny;
  private List<Line> lines = List.of();
  private long left, right;
  private double mouse = -1, drag, limit;
  private String unit = "";
  private final Tooltip tip = new Tooltip();

  public void repaint() {
    draw();
  }

  public Plot(int height, boolean tiny) {
    getStyleClass().add("plot");
    this.tiny = tiny;
    getChildren().add(canvas);
    setMinWidth(0);
    setPrefHeight(height);
    setMinHeight(height);
    setMaxWidth(Double.MAX_VALUE);
    if (tiny) {
      setMouseTransparent(true);
      return;
    }
    setOnMouseMoved(
        e -> {
          mouse = e.getX();
          String s = draw();
          if (s.isEmpty()) {
            tip.hide();
            return;
          }
          tip.setText(s);
          tip.show(this, e.getScreenX() + 12, e.getScreenY() + 9);
        });
    setOnMouseExited(
        e -> {
          mouse = -1;
          tip.hide();
          draw();
        });
  }

  public void navigate(IntConsumer zoom, LongConsumer pan) {
    setOnScroll(
        e -> {
          if (e.getDeltaY() != 0) {
            zoom.accept(e.getDeltaY() > 0 ? -1 : 1);
            e.consume();
          }
        });
    setOnMousePressed(e -> drag = e.getX());
    setOnMouseReleased(
        e -> {
          double dx = drag - e.getX();
          if (Math.abs(dx) > 4)
            pan.accept((long) (dx * (right - left) / Math.max(1, getWidth() - 60)));
        });
  }

  @Override
  protected void layoutChildren() {
    canvas.setWidth(getWidth());
    canvas.setHeight(getHeight());
    draw();
  }

  public void data(List<Line> lines, long from, long to, String unit, double limit) {
    this.lines = lines;
    left = from;
    right = to;
    this.unit = unit;
    this.limit = limit;
    draw();
  }

  private String draw() {
    double w = canvas.getWidth(), h = canvas.getHeight();
    if (w < 5 || h < 5 || right <= left) return "";
    var g = canvas.getGraphicsContext2D();
    g.clearRect(0, 0, w, h);
    double x0 = tiny ? 2 : 53,
        x1 = tiny ? w - 2 : w - 14,
        y0 = tiny ? 4 : 12,
        y1 = tiny ? h - 3 : h - 26;
    if (x1 <= x0) return "";
    Color muted = Color.web(Ui.palette.color("sub")), grid = Color.web(Ui.palette.color("border"));
    var stats =
        lines.stream()
            .flatMap(l -> l.data.stream())
            .filter(p -> p.time() >= left && p.time() <= right)
            .mapToDouble(Point::value)
            .summaryStatistics();
    double max =
        unit.equals("%") ? 100 : Math.max(limit, stats.getCount() == 0 ? 1 : stats.getMax() * 1.12);
    double min = 0;
    if (tiny && stats.getCount() > 0) {
      double padding = Math.max(0.5, (stats.getMax() - stats.getMin()) * .15);
      min = Math.max(0, stats.getMin() - padding);
      max = stats.getMax() + padding;
    }
    if (max <= 0) max = 1;
    if (!tiny) {
      g.setFill(muted);
      g.setFont(Font.font(11));
      g.setTextAlign(TextAlignment.RIGHT);
      int steps = h >= 160 ? 4 : 2;
      for (int i = 0; i <= steps; i++) {
        double y = y0 + (y1 - y0) * i / steps;
        g.setStroke(grid);
        g.setLineWidth(1);
        g.setLineDashes(4, 4);
        g.strokeLine(x0, y, x1, y);
        g.setLineDashes();
        g.fillText(
            num(max * (steps - i) / steps) + (unit.equals("%") ? "%" : ""), x0 - 10, y + 4, 43);
      }
      int ticks = Math.max(2, Math.min(6, (int) ((x1 - x0) / 78)));
      for (int i = 0; i <= ticks; i++) {
        g.setTextAlign(
            i == 0 ? TextAlignment.LEFT : i == ticks ? TextAlignment.RIGHT : TextAlignment.CENTER);
        g.fillText(
            time(left + (right - left) * i / ticks, right - left <= 300000 ? "HH:mm:ss" : "HH:mm"),
            x0 + (x1 - x0) * i / ticks,
            h - 4);
      }
      if (limit > 0) {
        double y = y1 - (y1 - y0) * limit / max;
        g.setStroke(Color.web(Ui.palette.color("bad")));
        g.setLineDashes(6, 4);
        g.strokeLine(x0, y, x1, y);
        g.setLineDashes();
      }
      if (stats.getCount() == 0) {
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(t("noPoints"), (x0 + x1) / 2, (y0 + y1) / 2);
      }
    }
    boolean hover = mouse >= x0 && mouse <= x1;
    StringBuilder text = new StringBuilder();
    if (hover) {
      g.setStroke(muted);
      g.setLineWidth(1);
      g.strokeLine(mouse, y0, mouse, y1);
    }
    for (var l : lines) {
      Color c = Color.web(Ui.color(l.key));
      double best = Double.MAX_VALUE, hx = 0, hy = 0;
      Point nearest = null;
      double first = 0, last = 0, ly = 0;
      int count = 0;
      g.beginPath();
      for (Point p : l.data) {
        if (p.time() < left || p.time() > right) continue;
        double x = x0 + (x1 - x0) * (p.time() - left) / (right - left),
            y = y1 - (y1 - y0) * (p.value() - min) / (max - min);
        if (count++ == 0) {
          first = x;
          g.moveTo(x, y);
        } else g.lineTo(x, y);
        last = x;
        ly = y;
        if (hover && Math.abs(mouse - x) < best) {
          best = Math.abs(mouse - x);
          hx = x;
          hy = y;
          nearest = p;
        }
      }
      if (count == 0) continue;
      g.setStroke(c);
      g.setLineWidth(tiny ? 1.8 : 2.2);
      g.setLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
      g.stroke();
      g.lineTo(last, y1);
      g.lineTo(first, y1);
      g.closePath();
      g.setFill(
          new LinearGradient(
              0,
              y0,
              0,
              y1,
              false,
              CycleMethod.NO_CYCLE,
              new Stop(0, c.deriveColor(0, 1, 1, .20)),
              new Stop(1, c.deriveColor(0, 1, 1, .012))));
      g.fill();
      g.setFill(c);
      if (!tiny || count == 1) g.fillOval(last - 2.7, ly - 2.7, 5.4, 5.4);
      if (nearest != null) {
        g.fillOval(hx - 4, hy - 4, 8, 8);
        if (text.isEmpty()) text.append(time(nearest.time(), "dd.MM HH:mm:ss"));
        text.append("\n")
            .append(l.name)
            .append("  ")
            .append(num(nearest.value()))
            .append(" ")
            .append(unit);
      }
    }
    return text.toString();
  }
}
