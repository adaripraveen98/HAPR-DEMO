package com.hapr.defects4j;

import com.hapr.ast.Mutation;
import com.hapr.ast.MutationApplier;
import com.hapr.ast.CompileFailClassifier;
import com.hapr.fitness.BaselineTestProfile;
import com.hapr.fitness.FitnessResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Fitness via {@code defects4j compile} + {@code defects4j test}.
 * Repair = no failing tests (Defects4J known-fix criterion on the run suite).
 */
public final class Defects4JFitnessEvaluator {
  private final Path originalCheckout;
  private final Path workRoot;
  private final BaselineTestProfile baseline;
  private final Defects4JRunner runner;
  private final String sourceRoot;

  public Defects4JFitnessEvaluator(
      Path originalCheckout,
      Path workRoot,
      BaselineTestProfile baseline,
      Defects4JRunner runner,
      String sourceRoot) {
    this.originalCheckout = originalCheckout.toAbsolutePath().normalize();
    this.workRoot = workRoot.toAbsolutePath().normalize();
    this.baseline = baseline;
    this.runner = runner;
    this.sourceRoot = sourceRoot;
  }

  public BaselineTestProfile baseline() {
    return baseline;
  }

  public static BaselineTestProfile captureBaseline(Path checkout, Defects4JRunner runner)
      throws Exception {
    Defects4JRunner.Outcome compile = runner.runInCheckout(checkout, List.of("compile"));
    if (compile.exitCode() != 0) {
      throw new IllegalStateException("Baseline defects4j compile failed:\n" + compile.output());
    }
    Defects4JRunner.Outcome test = runner.runInCheckout(checkout, List.of("test", "-r"));
    Set<String> failing = readFailingTests(checkout);
    if (failing.isEmpty() && test.exitCode() != 0) {
      failing = parseFailingFromOutput(test.output());
    }
    // Passing set unknown cheaply; treat non-failing as empty and rely on "all clear" for repair.
    return new BaselineTestProfile(failing, Set.of());
  }

  public FitnessResult evaluate(List<Mutation> mutations, String workName) throws Exception {
    Path work = workRoot.resolve(workName);
    MutationApplier.applyAll(originalCheckout, work, mutations, sourceRoot);

    Defects4JRunner.Outcome compile = runner.runInCheckout(work, List.of("compile"));
    if (compile.exitCode() != 0) {
      return compileFailResult(mutations, work, compile.output());
    }

    Defects4JRunner.Outcome test = runner.runInCheckout(work, List.of("test", "-r"));
    Set<String> failing = readFailingTests(work);
    if (failing.isEmpty() && test.exitCode() != 0) {
      failing = parseFailingFromOutput(test.output());
    }

    Set<String> stillFailing = new LinkedHashSet<>();
    for (String f0 : baseline.failing()) {
      if (failing.contains(f0)) {
        stillFailing.add(f0);
      }
    }

    // New failures not in the original F0 set count as regressions.
    Set<String> regressions = new LinkedHashSet<>();
    for (String f : failing) {
      if (!baseline.failing().contains(f)) {
        regressions.add(f);
      }
    }

    boolean fixedAllOriginal = stillFailing.isEmpty();
    boolean noRegressions = regressions.isEmpty();
    boolean allPass = failing.isEmpty();
    boolean isRepair = fixedAllOriginal && noRegressions && allPass;

    int total = Math.max(baseline.failing().size(), failing.size());
    if (total == 0) {
      total = 1;
    }
    int passing = isRepair ? total : Math.max(0, total - failing.size());
    double score = allPass ? 1.0 : (double) passing / total;

    String msg =
        isRepair
            ? "REPAIR"
            : (!noRegressions
                ? "REGRESSION"
                : (!fixedAllOriginal ? "ORIGINAL_STILL_FAILING" : "PARTIAL"));

    return new FitnessResult(
        score, true, isRepair, passing, total, failing, regressions, msg);
  }

  private FitnessResult compileFailResult(List<Mutation> mutations, Path work, String compileOut)
      throws Exception {
    String origText = null;
    String mutText = null;
    if (mutations != null) {
      for (Mutation m : mutations) {
        String rel;
        if (m.kind() == Mutation.Kind.REPLACE_FILE) {
          rel = m.relativeSourcePath();
        } else {
          rel = m.typeQualifiedName().replace('.', '/') + ".java";
        }
        Path orig = originalCheckout.resolve(sourceRoot).resolve(rel);
        Path mut = work.resolve(sourceRoot).resolve(rel);
        if (Files.isRegularFile(orig)) {
          origText = Files.readString(orig, StandardCharsets.UTF_8);
        }
        if (Files.isRegularFile(mut)) {
          mutText = Files.readString(mut, StandardCharsets.UTF_8);
        }
        if (origText != null || mutText != null) {
          break;
        }
      }
    }
    CompileFailClassifier.Category cat =
        CompileFailClassifier.classify(origText, mutText, compileOut);
    FitnessResult.CompileFailCategory mapped =
        switch (cat) {
          case SPLICE -> FitnessResult.CompileFailCategory.SPLICE;
          case CONTENT -> FitnessResult.CompileFailCategory.CONTENT;
          default -> FitnessResult.CompileFailCategory.UNKNOWN;
        };
    String detail = CompileFailClassifier.summarizeOutput(compileOut, 1200);
    System.out.println(
        "[hapr-d4j] compile_fail_category="
            + mapped.name().toLowerCase()
            + " detail="
            + detail.replace('\n', ' ').substring(0, Math.min(240, detail.length())));
    return FitnessResult.compileFail("COMPILE_FAIL", mapped, detail);
  }

  static Set<String> readFailingTests(Path checkout) throws Exception {
    Path f = checkout.resolve("failing_tests");
    if (!Files.isRegularFile(f)) {
      return Set.of();
    }
    Set<String> out = new LinkedHashSet<>();
    for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
      String s = line.trim();
      if (s.startsWith("---")) {
        out.add(normalizeTestName(s));
      }
    }
    return out;
  }

  static Set<String> parseFailingFromOutput(String output) {
    return Arrays.stream(output.split("\n"))
        .map(String::trim)
        .filter(s -> s.startsWith("--- "))
        .map(s -> s.substring(4).trim())
        .map(Defects4JFitnessEvaluator::normalizeTestName)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private static String normalizeTestName(String raw) {
    String s = raw.trim();
    if (s.startsWith("--- ")) {
      s = s.substring(4).trim();
    }
    return s;
  }
}
