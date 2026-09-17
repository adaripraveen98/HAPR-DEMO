package com.hapr.fitness;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class FitnessResult {
  public enum CompileFailCategory {
    /** Writeback/splice destroyed structure (e.g. stripped imports). */
    SPLICE,
    /** Proposal content is wrong (arity, types, logic). */
    CONTENT,
    UNKNOWN
  }

  private final double score;
  private final boolean compileOk;
  private final boolean isRepair;
  private final int passing;
  private final int total;
  private final Set<String> failingTests;
  private final Set<String> regressions;
  private final String message;
  private final CompileFailCategory compileFailCategory;
  private final String compileDetail;

  public FitnessResult(
      double score,
      boolean compileOk,
      boolean isRepair,
      int passing,
      int total,
      Set<String> failingTests,
      Set<String> regressions,
      String message) {
    this(score, compileOk, isRepair, passing, total, failingTests, regressions, message, null, null);
  }

  public FitnessResult(
      double score,
      boolean compileOk,
      boolean isRepair,
      int passing,
      int total,
      Set<String> failingTests,
      Set<String> regressions,
      String message,
      CompileFailCategory compileFailCategory,
      String compileDetail) {
    this.score = score;
    this.compileOk = compileOk;
    this.isRepair = isRepair;
    this.passing = passing;
    this.total = total;
    this.failingTests = Collections.unmodifiableSet(new LinkedHashSet<>(failingTests));
    this.regressions = Collections.unmodifiableSet(new LinkedHashSet<>(regressions));
    this.message = Objects.requireNonNull(message);
    this.compileFailCategory = compileFailCategory;
    this.compileDetail = compileDetail;
  }

  public static FitnessResult compileFail(String message) {
    return compileFail(message, CompileFailCategory.UNKNOWN, null);
  }

  public static FitnessResult compileFail(
      String message, CompileFailCategory category, String detail) {
    return new FitnessResult(
        0.0, false, false, 0, 0, Set.of(), Set.of(), message, category, detail);
  }

  public double score() {
    return score;
  }

  public boolean compileOk() {
    return compileOk;
  }

  /** True only when all baseline failures are fixed and no previously-passing test fails. */
  public boolean isRepair() {
    return isRepair;
  }

  public int passing() {
    return passing;
  }

  public int total() {
    return total;
  }

  public Set<String> failingTests() {
    return failingTests;
  }

  public Set<String> regressions() {
    return regressions;
  }

  public String message() {
    return message;
  }

  public CompileFailCategory compileFailCategory() {
    return compileFailCategory;
  }

  public String compileDetail() {
    return compileDetail;
  }

  @Override
  public String toString() {
    String base =
        String.format(
            Locale.ROOT,
            "fitness=%.4f compileOk=%s isRepair=%s passing=%d/%d regressions=%s (%s)",
            score, compileOk, isRepair, passing, total, regressions, message);
    if (!compileOk && compileFailCategory != null) {
      base += " compile_fail_category=" + compileFailCategory.name().toLowerCase(Locale.ROOT);
    }
    return base;
  }
}
