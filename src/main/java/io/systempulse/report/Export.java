package io.systempulse.report;

import static io.systempulse.util.Text.*;

import com.google.gson.GsonBuilder;
import io.systempulse.dto.Snapshot;
import io.systempulse.model.Fact;
import io.systempulse.stress.TestResult;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;

public final class Export {
  public enum Format {
    PDF,
    CSV,
    JSON,
    HTML
  }

  private record Row(String group, String metric, String value) {}

  private final List<Row> rows = new ArrayList<>();
  private final TestResult test;
  private final String heading;
  private final Map<String, List<double[]>> traces = new LinkedHashMap<>();

  private Export(TestResult test, String title) {
    this.test = test;
    heading = "SystemPulse   /   " + title;
  }

  private void facts(List<Fact> facts) {
    for (var f : facts) rows.add(new Row(t(f.group()), t(f.label()), f.display()));
  }

  public static Export system(Snapshot s) {
    var file = new Export(null, t("exportSystem"));
    file.rows.add(new Row("SystemPulse", t("time"), date(s.time())));
    file.facts(s.facts());
    s.readings()
        .values()
        .forEach(
            m -> file.rows.add(new Row(t(m.group()), m.name(), m.display() + " · " + m.hint())));
    return file;
  }

  public static Export test(TestResult result) {
    var file = new Export(result, t("stress") + "   /   " + t(result.plan().kind().name()));
    var p = result.plan();
    String status = t("result");
    file.rows.add(new Row(status, t("kind"), t(p.kind().name())));
    var verdict = Assessment.of(result);
    file.rows.add(new Row(status, t("assessment"), verdict.headline()));
    file.rows.add(new Row(status, t("summaryNote"), verdict.explanation()));
    if (!verdict.evidence().isEmpty())
      file.rows.add(new Row(status, t("temperatures"), verdict.evidence()));
    file.rows.add(new Row(status, t("startTime"), date(result.start())));
    file.rows.add(new Row(status, t("endTime"), date(result.finish())));
    file.rows.add(
        new Row(status, t("actualDuration"), duration((result.finish() - result.start()) / 1000)));
    file.rows.add(new Row(status, t("reason"), t(result.reason())));
    file.rows.add(
        new Row(
            status,
            t("errors"),
            result.errors().isEmpty() ? t("noErrors") : String.join(", ", result.errors())));
    file.rows.add(new Row(status, "SystemPulse", t("caution")));
    var params =
        new int[] {
          p.seconds(),
          p.intensity(),
          p.threads(),
          p.memoryMiB(),
          p.cpuLimit(),
          p.gpuLimit(),
          p.diskLimit(),
          p.logSeconds(),
          p.minFreeMiB(),
          p.minDiskMiB()
        };
    int i = 0;
    for (var key :
        List.of(
            "seconds",
            "intensity",
            "threads",
            "memoryMiB",
            "cpuLimit",
            "gpuLimit",
            "diskLimit",
            "logSeconds",
            "minFreeMiB",
            "minDiskMiB")) file.rows.add(new Row(t("settings"), t(key), "" + params[i++]));
    if (p.disk()) file.rows.add(new Row(t("settings"), t("drive"), p.drive()));
    result
        .temperatures()
        .forEach(
            (key, stat) ->
                file.rows.add(
                    new Row(
                        t("temperatures") + " (°C)",
                        ReportMetric.of(key).name(),
                        t("min")
                            + " "
                            + num(stat.min())
                            + "   "
                            + t("avg")
                            + " "
                            + num(stat.average())
                            + "   "
                            + t("max")
                            + " "
                            + num(stat.max()))));
    for (var sample : result.samples())
      sample
          .values()
          .forEach(
              (key, v) ->
                  file.traces
                      .computeIfAbsent(key, k -> new ArrayList<>())
                      .add(new double[] {sample.time(), v}));
    file.facts(result.computer());
    return file;
  }

  public void write(Path path, Format type) throws IOException {
    Path parent = path.toAbsolutePath().getParent();
    Path tmp = Files.createTempFile(parent, ".SystemPulse-export-", ".tmp");
    try {
      switch (type) {
        case JSON ->
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(this));
        case CSV -> csv(tmp);
        case HTML -> html(tmp);
        case PDF -> pdf(tmp);
      }
      Files.move(tmp, path);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private static String quote(String text) {
    if (text.stripLeading().matches("(?s)^[=+@\\-].*")) text = "'" + text;
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }

  private void csv(Path path) throws IOException {
    try (var out = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
      out.write(
          "\ufeff"
              + quote(t("reportSection"))
              + ","
              + quote(t("reportMetric"))
              + ","
              + quote(t("reportValue"))
              + "\r\n");
      for (var row : rows)
        out.write(quote(row.group) + "," + quote(row.metric) + "," + quote(row.value) + "\r\n");
      if (test != null)
        for (var s : test.samples())
          for (var e : s.values().entrySet())
            out.write(
                quote(date(s.time()))
                    + ","
                    + quote(ReportMetric.of(e.getKey()).title())
                    + ","
                    + e.getValue()
                    + "\r\n");
    }
  }

  private static String esc(String s) {
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  private List<double[]> points(List<double[]> values) {
    if (values.isEmpty()) return List.of();
    double maximum = Math.max(1, values.stream().mapToDouble(a -> a[1]).max().orElse(1));
    double first = values.getFirst()[0], range = Math.max(1, values.getLast()[0] - first);
    return values.stream().map(v -> new double[] {(v[0] - first) / range, v[1] / maximum}).toList();
  }

  private String caption(String key, List<double[]> values) {
    var metric = ReportMetric.of(key);
    String unit = metric.unit();
    return metric.name()
        + "  ·  0 – "
        + num(Math.max(1, values.stream().mapToDouble(p -> p[1]).max().orElse(1)))
        + " "
        + unit
        + "  ·  "
        + time((long) values.getFirst()[0], "HH:mm:ss")
        + " – "
        + time((long) values.getLast()[0], "HH:mm:ss");
  }

  private void html(Path file) throws IOException {
    StringBuilder out =
        new StringBuilder(
            "<!doctype html><meta charset=utf-8><title>SystemPulse</title><style>body{font:15px"
                + " system-ui;color:#17233c;max-width:980px;margin:40px"
                + " auto}h1,h3{color:#365d85}table,svg{width:100%;border-collapse:collapse}td{padding:10px;border-bottom:1px"
                + " solid"
                + " #e5e7eb;overflow-wrap:anywhere}tr:nth-child(even),svg{background:#f5f7fa}article{break-inside:avoid}</style><h1>");
    out.append(esc(heading)).append("</h1><table>");
    for (Row r : rows)
      out.append("<tr><td>")
          .append(esc(r.group))
          .append("</td><td>")
          .append(esc(r.metric))
          .append("</td><td>")
          .append(esc(r.value))
          .append("</td></tr>");
    out.append("</table>");
    traces.forEach(
        (key, values) -> {
          out.append("<article><h3>")
              .append(esc(caption(key, values)))
              .append(
                  "</h3><svg viewBox='-2 -3 904 126'><polyline fill='none' stroke='#365d85'"
                      + " stroke-width='2' points='");
          for (var pt : points(values))
            out.append(Math.round(900 * pt[0]))
                .append(',')
                .append(Math.round(120 - 120 * pt[1]))
                .append(' ');
          out.append("'/></svg></article>");
        });
    Files.writeString(file, out.toString());
  }

  private void pdf(Path path) throws IOException {
    try (var doc = new PDDocument();
        var in = Export.class.getResourceAsStream("/ui/DejaVuSans.ttf")) {
      PDFont font = PDType0Font.load(doc, Objects.requireNonNull(in));
      class Writer {
        PDPageContentStream stream;
        float y;

        void page() throws IOException {
          if (stream != null) stream.close();
          var page = new PDPage(PDRectangle.A4);
          doc.addPage(page);
          stream = new PDPageContentStream(doc, page);
          y = 797;
          stream.setNonStrokingColor(.14f, .38f, .9f);
          text(heading, 15);
          y -= 12;
        }

        void text(String str, int size) throws IOException {
          if (y < 44) page();
          stream.beginText();
          stream.setFont(font, size);
          stream.newLineAtOffset(36, y);
          stream.showText(str);
          stream.endText();
          y -= size + 6;
        }

        void wrap(String str) throws IOException {
          var line = new StringBuilder();
          float width = 0;
          for (int cp : str.codePoints().toArray()) {
            String ch = Character.isISOControl(cp) ? " " : Character.toString(cp);
            float advance;
            try {
              advance = font.getStringWidth(ch) * .01f;
            } catch (IllegalArgumentException ex) {
              ch = "?";
              advance = 6;
            }
            if (width + advance > 516) {
              text(line.toString(), 10);
              line.setLength(0);
              width = 0;
            }
            line.append(ch);
            width += advance;
          }
          text(line.toString(), 10);
        }
      }
      var w = new Writer();
      w.page();
      for (var row : rows) {
        if (w.y < 58) w.page();
        w.stream.setNonStrokingColor(.12f, .17f, .26f);
        w.wrap(row.group + "   /   " + row.metric + "     " + row.value);
        w.y -= 3;
      }
      for (var entry : traces.entrySet()) {
        if (w.y < 200) w.page();
        w.y -= 12;
        w.wrap(caption(entry.getKey(), entry.getValue()));
        var g = w.stream;
        g.setStrokingColor(.85f, .88f, .92f);
        g.addRect(36, w.y - 111, 518, 110);
        g.stroke();
        g.setStrokingColor(.14f, .39f, .92f);
        g.setLineWidth(1.3f);
        boolean first = true;
        for (var pt : points(entry.getValue())) {
          float x = 36 + (float) pt[0] * 518, y = w.y - 111 + (float) pt[1] * 110;
          if (first) g.moveTo(x, y);
          g.lineTo(x, y);
          first = false;
        }
        g.stroke();
        w.y -= 126;
      }
      w.stream.close();
      doc.save(path.toFile());
    }
  }
}
