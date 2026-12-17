package io.systempulse.util;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class Text {
  private static volatile ResourceBundle bundle;

  static {
    language("ru");
  }

  private Text() {}

  public static void language(String lang) {
    // English lives in the base bundle. Never fall back to the host's default locale.
    Locale selected = "en".equalsIgnoreCase(lang) ? Locale.ROOT : Locale.forLanguageTag("ru");
    bundle =
        ResourceBundle.getBundle(
            "i18n.messages",
            selected,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
  }

  public static String t(String key) {
    if (key == null) return "";
    String[] parts = key.split("#", 2);
    String label = bundle.containsKey(parts[0]) ? bundle.getString(parts[0]) : parts[0];
    return label + (parts.length == 2 ? " " + parts[1] : "");
  }

  public static String num(double x) {
    return String.format(
        Locale.ROOT,
        Math.abs(x) < 0.1 && x != 0
            ? "%.3f"
            : Math.abs(x) < 100 && x != Math.rint(x) ? "%.1f" : "%.0f",
        x);
  }

  public static String time(long millis, String pattern) {
    return DateTimeFormatter.ofPattern(pattern)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
  }

  public static String date(long millis) {
    return time(millis, "dd.MM.yyyy HH:mm:ss");
  }

  public static String duration(long sec) {
    return "%02d:%02d:%02d".formatted(sec / 3600, sec % 3600 / 60, sec % 60);
  }

  public static String size(long bytes) {
    if (bytes < 0) return t("na");
    int i = 0;
    double v = bytes;
    while (v >= 1024 && i < 4) {
      i++;
      v /= 1024;
    }
    return num(v) + " " + List.of("B", "KiB", "MiB", "GiB", "TiB").get(i);
  }
}
