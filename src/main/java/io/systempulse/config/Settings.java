package io.systempulse.config;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class Settings {
  private final Map<String, String> values = new ConcurrentHashMap<>();

  public Settings(Map<String, String> initial) {
    values.putAll(initial);
  }

  public String get(String key, String fallback) {
    return values.getOrDefault(key, fallback);
  }

  public boolean flag(String key, boolean fallback) {
    return Boolean.parseBoolean(get(key, "" + fallback));
  }

  public int number(String key, int fallback, int min, int max) {
    try {
      return Math.clamp(Integer.parseInt(get(key, "")), min, max);
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  public int interval() {
    return number("interval", 2, 1, 60);
  }

  public int days() {
    return number("days", 7, 1, 365);
  }

  public int limit(String group) {
    return switch (group) {
      case "gpu" -> number("limit.gpu", 80, 40, 85);
      case "disk" -> number("limit.disk", 55, 35, 65);
      default -> number("limit.cpu", 85, 40, 90);
    };
  }

  public Set<String> selected(String key, String fallback) {
    Set<String> ids = new LinkedHashSet<>(List.of(get(key, fallback).split(",")));
    ids.remove("");
    return ids;
  }

  public void put(String key, Object v) {
    values.put(key, String.valueOf(v));
  }

  public void reset() {
    values.clear();
  }

  public Map<String, String> copy() {
    return Map.copyOf(values);
  }
}
