package io.systempulse.model;

import static io.systempulse.util.Text.*;

public record Fact(String group, String label, String value) {
  public String display() {
    return value.startsWith("@") ? t(value.substring(1)) : value;
  }
}
