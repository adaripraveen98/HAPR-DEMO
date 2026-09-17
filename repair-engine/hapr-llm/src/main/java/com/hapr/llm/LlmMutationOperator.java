package com.hapr.llm;

import com.hapr.ast.MethodPatch;
import com.hapr.ast.Mutation;
import com.hapr.ast.MutationOperator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtMethod;

/**
 * LLM Tier-1 mutation operator.
 *
 * <p>Primary path: method-level prompts (matches fine-tune shape) with <b>bounded local context</b>
 * (callee signatures, class fields, failing-test assertions) → {@link Mutation.Kind#REPLACE_METHOD}
 * text-spliced into the original file.
 *
 * <p>{@code llm_success} means a balanced, non-empty method proposal was accepted as a mutation —
 * <b>not</b> that compile/tests passed.
 */
public final class LlmMutationOperator implements MutationOperator {
  private final FixClient client;
  private final Path projectRoot;
  private final String failingTestHint;
  private final List<String> preferRelativeFiles;
  /** Ochiai-ranked methods; when non-empty, target pick is score-weighted (not uniform). */
  private final List<RankedMethodHint> rankedMethods;

  public LlmMutationOperator(FixClient client, Path projectRoot, String failingTestHint) {
    this(client, projectRoot, "src/main/java", failingTestHint, List.of(), List.of());
  }

  public LlmMutationOperator(
      FixClient client,
      Path projectRoot,
      String sourceRootRelative,
      String failingTestHint,
      List<String> preferRelativeFiles) {
    this(client, projectRoot, sourceRootRelative, failingTestHint, preferRelativeFiles, List.of());
  }

  public LlmMutationOperator(
      FixClient client,
      Path projectRoot,
      String sourceRootRelative,
      String failingTestHint,
      List<String> preferRelativeFiles,
      List<RankedMethodHint> rankedMethods) {
    this.client = client;
    this.projectRoot = projectRoot;
    this.failingTestHint = failingTestHint == null ? "" : failingTestHint;
    this.preferRelativeFiles =
        preferRelativeFiles == null ? List.of() : List.copyOf(preferRelativeFiles);
    this.rankedMethods = rankedMethods == null ? List.of() : List.copyOf(rankedMethods);
  }

  @Override
  public String name() {
    return "llm-fix";
  }

  @Override
  public List<Mutation> propose(CtModel model, Random rng, int limit) {
    return proposeTracked(model, rng, limit, 0, "propose").mutations();
  }

  public LlmProposeResult proposeTracked(
      CtModel model, Random rng, int limit, int generation, String phase) {
    List<Mutation> out = new ArrayList<>();
    List<LlmAttemptRecord> attempts = new ArrayList<>();
    try {
      List<CtMethod<?>> methods = selectTargetMethods(model, rng, Math.max(limit, 1));
      if (methods.isEmpty()) {
        int id = LlmVerboseTrace.nextAttemptId();
        attempts.add(
            new LlmAttemptRecord(
                generation,
                phase,
                LlmAttemptOutcome.LLM_EMPTY_RESPONSE,
                "",
                "no concrete methods in model"));
        LlmVerboseTrace.logProposal(
            id,
            generation,
            phase,
            "",
            "llm_empty_response",
            "no concrete methods in model",
            "",
            "",
            "",
            "",
            false);
        return new LlmProposeResult(out, attempts);
      }
      int n = methods.size();
      for (int i = 0; i < n; i++) {
        CtMethod<?> method = methods.get(i);
        String typeQn = MethodPatch.typeName(method);
        String sig = MethodPatch.signature(method);
        String loc = typeQn + "#" + sig;
        int attemptId = LlmVerboseTrace.nextAttemptId();
        try {
          String methodSrc = MethodPatch.extractSource(method);
          if (methodSrc.length() > 6000) {
            methodSrc = methodSrc.substring(0, 6000);
          }
          String localCtx = LlmLocalContext.build(model, method, projectRoot, failingTestHint);
          String codeForModel =
              localCtx.isBlank()
                  ? methodSrc
                  : methodSrc + "\n\n/* ---- local context (do not regenerate) ---- */\n" + localCtx;
          if (codeForModel.length() > 7800) {
            codeForModel = codeForModel.substring(0, 7800) + "\n/* … truncated to token budget … */";
          }
          String errorMsg =
              failingTestHint.isBlank() ? null : "Failing tests: " + failingTestHint;
          if (localCtx.contains("Failing test assertions")) {
            // Assertions already in code block; keep test names in error for redundancy.
            errorMsg =
                (errorMsg == null ? "" : errorMsg + "\n")
                    + "Use the assertion snippets in local context; match expected values/arity.";
          }
          FixResponse resp =
              client.fix(
                  codeForModel,
                  "java",
                  errorMsg,
                  "Produce a minimal correct fix for the TARGET Java method only (the first method "
                      + "in Code). Honor callee signatures and fields from local context — do not "
                      + "invent different method arities. Return fixedCode as the full corrected "
                      + "method (modifiers + signature + body), not the whole file and not the "
                      + "local-context comments.",
                  FixClient.Scope.METHOD);
          System.out.printf(
              "[hapr-llm] local_context chars=%d callees=%b fields=%b asserts=%b%n",
              localCtx.length(),
              localCtx.contains("Callee signatures"),
              localCtx.contains("Fields of"),
              localCtx.contains("Failing test assertions"));
          String fixed = resp.fixedCode();
          String extract = resp.extractionPath() == null ? "unknown" : resp.extractionPath();
          if (fixed == null || fixed.isBlank() || fixed.equals(methodSrc)) {
            String detail =
                fixed == null || fixed.isBlank() ? "empty fixedCode" : "unchanged fixedCode";
            LlmAttemptRecord rec =
                new LlmAttemptRecord(
                    generation, phase, LlmAttemptOutcome.LLM_EMPTY_RESPONSE, loc, detail);
            attempts.add(rec);
            System.out.println(rec.toLogLine());
            LlmVerboseTrace.logProposal(
                attemptId,
                generation,
                phase,
                loc,
                "llm_empty_response",
                detail,
                extract,
                resp.summary(),
                resp.rootCause(),
                fixed,
                false);
            continue;
          }
          if (!MethodPatch.isBalancedJavaSnippet(fixed)) {
            String detail =
                "truncated/unbalanced method snippet chars="
                    + fixed.length()
                    + " (rejected before fitness)";
            LlmAttemptRecord rec =
                new LlmAttemptRecord(
                    generation, phase, LlmAttemptOutcome.LLM_TRUNCATED, loc, detail);
            attempts.add(rec);
            System.out.println(rec.toLogLine());
            LlmVerboseTrace.logProposal(
                attemptId,
                generation,
                phase,
                loc,
                "llm_truncated",
                detail,
                extract,
                resp.summary(),
                resp.rootCause(),
                fixed,
                false);
            continue;
          }
          Mutation m = Mutation.replaceMethod(name(), typeQn, sig, fixed);
          out.add(m);
          LlmVerboseTrace.bindMutation(m, attemptId);
          LlmAttemptRecord rec =
              new LlmAttemptRecord(
                  generation,
                  phase,
                  LlmAttemptOutcome.LLM_SUCCESS,
                  loc,
                  "usable REPLACE_METHOD proposal");
          attempts.add(rec);
          System.out.println(rec.toLogLine());
          LlmVerboseTrace.logProposal(
              attemptId,
              generation,
              phase,
              loc,
              "llm_success",
              "usable REPLACE_METHOD + local_context chars=" + localCtx.length(),
              extract,
              resp.summary(),
              resp.rootCause(),
              fixed,
              true);
        } catch (Throwable e) {
          String detail = e.getClass().getSimpleName() + ": " + e.getMessage();
          LlmAttemptRecord rec =
              new LlmAttemptRecord(
                  generation, phase, LlmAttemptOutcome.LLM_FAILED_EXCEPTION, loc, detail);
          attempts.add(rec);
          System.err.println(rec.toLogLine());
          LlmVerboseTrace.logProposal(
              attemptId,
              generation,
              phase,
              loc,
              "llm_failed_exception",
              detail,
              "",
              "",
              "",
              "",
              false);
        }
      }
      return new LlmProposeResult(out, attempts);
    } catch (Throwable e) {
      int attemptId = LlmVerboseTrace.nextAttemptId();
      String detail = e.getClass().getSimpleName() + ": " + e.getMessage();
      LlmAttemptRecord rec =
          new LlmAttemptRecord(
              generation, phase, LlmAttemptOutcome.LLM_FAILED_EXCEPTION, "", detail);
      attempts.add(rec);
      System.err.println(rec.toLogLine());
      LlmVerboseTrace.logProposal(
          attemptId, generation, phase, "", "llm_failed_exception", detail, "", "", "", "", false);
      return new LlmProposeResult(out, attempts);
    }
  }

  /**
   * Prefer Ochiai-ranked methods with score-weighted sampling. Falls back to preferred-class
   * filtering then uniform shuffle when ranking is absent.
   */
  private List<CtMethod<?>> selectTargetMethods(CtModel model, Random rng, int limit) {
    List<CtMethod<?>> pool = candidateMethods(model);
    if (pool.isEmpty()) {
      return List.of();
    }
    int n = Math.min(Math.max(limit, 1), Math.min(3, pool.size()));
    if (rankedMethods.isEmpty()) {
      Collections.shuffle(pool, rng);
      return new ArrayList<>(pool.subList(0, n));
    }
    double topScore = rankedMethods.get(0).suspiciousness();
    double[] mass = massSchedule(topScore);
    System.out.printf(
        "[hapr-llm] method_targeting rankedHints=%d topScore=%.4f mass=[%.2f,%.2f,%.2f,%.2f] pool=%d%n",
        rankedMethods.size(), topScore, mass[0], mass[1], mass[2], mass[3], pool.size());
    List<CtMethod<?>> remaining = new ArrayList<>(pool);
    List<CtMethod<?>> picked = new ArrayList<>();
    while (picked.size() < n && !remaining.isEmpty()) {
      double[] weights = new double[remaining.size()];
      double sum = 0;
      for (int i = 0; i < remaining.size(); i++) {
        CtMethod<?> m = remaining.get(i);
        int rank = ochiaiRank(m);
        double w;
        if (rank == 1) w = mass[0];
        else if (rank == 2) w = mass[1];
        else if (rank == 3) w = mass[2];
        else if (rank > 0 && rank <= 10) w = mass[3] / Math.max(1, rank);
        else w = 0; // filled below — share a single diversity bucket
        weights[i] = w;
        sum += w;
      }
      int unranked = 0;
      for (int i = 0; i < remaining.size(); i++) {
        if (ochiaiRank(remaining.get(i)) <= 0) unranked++;
      }
      if (unranked > 0 && mass[3] > 0) {
        double each = mass[3] / unranked; // all unranked together share the tail mass
        for (int i = 0; i < remaining.size(); i++) {
          if (ochiaiRank(remaining.get(i)) <= 0) {
            weights[i] = each;
            sum += each;
          }
        }
      }
      if (sum <= 0) {
        // fallback uniform
        for (int i = 0; i < remaining.size(); i++) {
          weights[i] = 1;
          sum += 1;
        }
      }
      double r = rng.nextDouble() * sum;
      int choice = remaining.size() - 1;
      double acc = 0;
      for (int i = 0; i < remaining.size(); i++) {
        acc += weights[i];
        if (r <= acc) {
          choice = i;
          break;
        }
      }
      CtMethod<?> chosen = remaining.remove(choice);
      picked.add(chosen);
      System.out.printf(
          "[hapr-llm] target_pick rank=%d %s#%s%n",
          ochiaiRank(chosen), MethodPatch.typeName(chosen), MethodPatch.signature(chosen));
    }
    return picked;
  }

  private int ochiaiRank(CtMethod<?> method) {
    String typeQn = MethodPatch.typeName(method);
    String sig = MethodPatch.signature(method);
    for (RankedMethodHint h : rankedMethods) {
      if (h.matches(typeQn, sig)) {
        return h.rank();
      }
    }
    return -1;
  }

  /** Relative masses for ranks 1,2,3, and the remaining tail. */
  static double[] massSchedule(double topScore) {
    if (topScore >= 0.9) {
      return new double[] {0.70, 0.15, 0.10, 0.05};
    }
    if (topScore >= 0.7) {
      return new double[] {0.55, 0.20, 0.15, 0.10};
    }
    if (topScore >= 0.4) {
      return new double[] {0.50, 0.20, 0.15, 0.15};
    }
    return new double[] {0.35, 0.25, 0.20, 0.20};
  }

  private List<CtMethod<?>> candidateMethods(CtModel model) {
    List<CtMethod<?>> all = MethodPatch.concreteMethods(model);
    if (!rankedMethods.isEmpty()) {
      java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>();
      for (RankedMethodHint h : rankedMethods) {
        if (h.typeQualifiedName() != null && !h.typeQualifiedName().isBlank()) {
          types.add(h.typeQualifiedName());
        }
      }
      List<CtMethod<?>> rankedHits = new ArrayList<>();
      List<CtMethod<?>> sameClassOther = new ArrayList<>();
      for (CtMethod<?> m : all) {
        String t = MethodPatch.typeName(m);
        if (!types.contains(t)) {
          continue;
        }
        if (ochiaiRank(m) > 0) {
          rankedHits.add(m);
        } else {
          sameClassOther.add(m);
        }
      }
      // Prefer ranked methods; keep a small same-class diversity pool (≤12) so we don't
      // dilute weight across hundreds of unrelated methods in large classes.
      if (!rankedHits.isEmpty()) {
        List<CtMethod<?>> pool = new ArrayList<>(rankedHits);
        int diversify = Math.min(12, sameClassOther.size());
        for (int i = 0; i < diversify; i++) {
          pool.add(sameClassOther.get(i));
        }
        return pool;
      }
      if (!sameClassOther.isEmpty()) {
        return sameClassOther;
      }
    }
    if (preferRelativeFiles.isEmpty()) {
      return all;
    }
    List<CtMethod<?>> preferred = new ArrayList<>();
    for (CtMethod<?> m : all) {
      String typeQn = MethodPatch.typeName(m);
      String path = typeQn.replace('.', '/') + ".java";
      for (String pref : preferRelativeFiles) {
        String p = pref.replace('\\', '/');
        if (p.equals(path)
            || p.endsWith("/" + path)
            || typeQn.equals(p.replace('/', '.').replace(".java", ""))) {
          preferred.add(m);
          break;
        }
      }
    }
    return preferred.isEmpty() ? all : preferred;
  }
}
