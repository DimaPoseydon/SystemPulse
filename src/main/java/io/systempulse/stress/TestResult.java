package io.systempulse.stress;

import io.systempulse.model.Fact;
import java.util.*;

public record TestResult(
    TestPlan plan,
    long start,
    long finish,
    String reason,
    List<String> errors,
    List<Fact> computer,
    List<Sample> samples,
    Map<String, Summary> temperatures) {
  public record Sample(long time, Map<String, Double> values) {}

  public record Summary(double min, double average, double max) {}
}
