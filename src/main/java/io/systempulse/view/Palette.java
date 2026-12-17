package io.systempulse.view;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.systempulse.security.Windows;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** CSS is the single source for the theme, including charts drawn directly onto Canvas. */
public enum Palette {
  LIGHT,
  DARK,
  VIOLET,
  NIGHT,
  FOREST,
  SAND,
  WINE;

  private final Map<String, String> colors = new HashMap<>();

  Palette() {
    try (var css = Palette.class.getResourceAsStream("/ui/" + id() + ".css")) {
      var m =
          Pattern.compile("-([a-z]+)\\s*:\\s*(#[a-fA-F0-9]{6})")
              .matcher(new String(css.readAllBytes(), UTF_8));
      while (m.find()) colors.put(m.group(1), m.group(2));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public String id() {
    return name().toLowerCase(Locale.ROOT);
  }

  public String color(String key) {
    return Objects.requireNonNull(colors.get(key), key);
  }

  public static Palette resolve(String id) {
    for (var p : values()) if (p.id().equals(id)) return p;
    return Windows.dark() ? DARK : LIGHT;
  }
}
