package io.systempulse.model;

import static io.systempulse.util.Text.*;

public record Reading(
    String id, String label, String unit, Double value, String source, String reason) {
  public Reading {
    if (value != null && !Double.isFinite(value)) throw new IllegalArgumentException(id);
  }

  public String group() {
    return id.split("\\.", 2)[0];
  }

  public String name() {
    return t(label);
  }

  public String display() {
    return value == null ? t("na") : num(value) + " " + unit;
  }

  public String hint() {
    return source + (reason == null ? "" : " · " + t(reason));
  }
}
