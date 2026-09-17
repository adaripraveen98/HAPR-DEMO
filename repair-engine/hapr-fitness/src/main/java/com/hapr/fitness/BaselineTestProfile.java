package com.hapr.fitness;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Baseline test profile captured on the buggy project before the GA starts. */
public final class BaselineTestProfile {
  private final Set<String> failing;
  private final Set<String> passing;
  private final int total;

  public BaselineTestProfile(Set<String> failing, Set<String> passing) {
    this.failing = Collections.unmodifiableSet(new LinkedHashSet<>(failing));
    this.passing = Collections.unmodifiableSet(new LinkedHashSet<>(passing));
    this.total = this.failing.size() + this.passing.size();
  }

  public Set<String> failing() {
    return failing;
  }

  public Set<String> passing() {
    return passing;
  }

  public int total() {
    return total;
  }

  @Override
  public String toString() {
    return "Baseline{failing=" + failing.size() + ", passing=" + passing.size() + "}";
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof BaselineTestProfile b)) return false;
    return Objects.equals(failing, b.failing) && Objects.equals(passing, b.passing);
  }

  @Override
  public int hashCode() {
    return Objects.hash(failing, passing);
  }
}
