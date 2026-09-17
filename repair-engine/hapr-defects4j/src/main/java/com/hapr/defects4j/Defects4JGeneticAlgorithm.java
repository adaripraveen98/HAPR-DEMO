package com.hapr.defects4j;

import com.hapr.ast.AstModelLoader;
import com.hapr.ast.ClassicalOperators;
import com.hapr.ast.Mutation;
import com.hapr.ast.MutationOperator;
import com.hapr.ast.NullCheckGuardOperator;
import com.hapr.fitness.BaselineTestProfile;
import com.hapr.fitness.FitnessResult;
import com.hapr.ga.AdaptiveSchedule;
import com.hapr.ga.Crossover;
import com.hapr.ga.FaultLocalizer;
import com.hapr.ga.GaConfig;
import com.hapr.ga.GzoltarLocalizer;
import com.hapr.ga.Individual;
import com.hapr.ga.OchiaiTarget;
import com.hapr.llm.HttpFixClient;
import com.hapr.llm.LlmAttemptRecord;
import com.hapr.llm.LlmAttemptStats;
import com.hapr.llm.LlmMutationOperator;
import com.hapr.llm.LlmProposeResult;
import com.hapr.llm.LlmVerboseTrace;
import com.hapr.llm.RankedMethodHint;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import spoon.reflect.CtModel;

/** GA loop specialized for a Defects4J checkout (Ant / defects4j compile+test). */
public final class Defects4JGeneticAlgorithm {
  public record Result(
      boolean success,
      Individual best,
      String report,
      List<String> generationLog,
      List<LlmAttemptRecord> llmAttempts) {}

  private final GaConfig config;
  private final Defects4JRunner d4j;
  /** Ochiai-ranked (or oracle/heuristic) preferred production classes — not always modified. */
  private final List<String> preferredClasses;
  private final List<OchiaiTarget> ochiaiTargets;
  private final List<MutationOperator> classicalOperators = ClassicalOperators.all();
  private final AdaptiveSchedule schedule = new AdaptiveSchedule();
  private final List<LlmAttemptRecord> llmAttempts = new ArrayList<>();

  public Defects4JGeneticAlgorithm(
      GaConfig config, Defects4JRunner d4j, List<String> preferredClasses) {
    this(config, d4j, preferredClasses, List.of());
  }

  public Defects4JGeneticAlgorithm(
      GaConfig config,
      Defects4JRunner d4j,
      List<String> preferredClasses,
      List<GzoltarLocalizer.ScoredEntry> ochiaiEntries) {
    this.config = config;
    this.d4j = d4j;
    this.preferredClasses = preferredClasses == null ? List.of() : List.copyOf(preferredClasses);
    this.ochiaiTargets =
        OchiaiTarget.fromScoredEntries(ochiaiEntries == null ? List.of() : ochiaiEntries);
  }

  public Result run() throws Exception {
    Files.createDirectories(config.workRoot());
    System.out.println("[hapr-d4j] Capturing baseline (defects4j test)...");
    BaselineTestProfile baseline =
        Defects4JFitnessEvaluator.captureBaseline(config.projectRoot(), d4j);
    System.out.println("[hapr-d4j] baseline failing=" + baseline.failing());

    List<String> preferred =
        FaultLocalizer.merge(
            preferredClasses, FaultLocalizer.fromFailingTests(baseline.failing()));
    if (!preferred.isEmpty()) {
      System.out.println(
          "[hapr-d4j] fault localization preferredClasses="
              + preferred
              + " localization_mode="
              + config.localizationMode());
    }
    if (!ochiaiTargets.isEmpty()) {
      System.out.println(
          "[hapr-d4j] Ochiai method targets (deduped) topScore="
              + String.format("%.4f", OchiaiTarget.topScore(ochiaiTargets))
              + " count="
              + ochiaiTargets.size());
      int show = Math.min(10, ochiaiTargets.size());
      for (int i = 0; i < show; i++) {
        System.out.println("[hapr-d4j]   " + ochiaiTargets.get(i));
      }
    }

    Defects4JFitnessEvaluator evaluator =
        new Defects4JFitnessEvaluator(
            config.projectRoot(),
            config.workRoot(),
            baseline,
            d4j,
            config.sourceRoot());

    CtModel model = AstModelLoader.load(config.projectRoot(), config.sourceRoot());
    Random rng = new Random(config.seed());

    // LLM class filter: Ochiai classes only when we have method scores (avoid failing-test dilution).
    List<String> llmPreferredClasses =
        !ochiaiTargets.isEmpty() ? classesFromOchiai(ochiaiTargets) : preferred;

    LlmMutationOperator llmOp = null;
    if (config.enableLlm()) {
      llmOp =
          new LlmMutationOperator(
              new HttpFixClient(config.fixApiBase(), config.ollamaBase(), config.llmModel()),
              config.projectRoot(),
              config.sourceRoot(),
              String.join(", ", baseline.failing()),
              toSourcePaths(llmPreferredClasses),
              toRankedHints(ochiaiTargets));
      System.out.println(
          "[hapr-d4j] LLM enabled model="
              + config.llmModel()
              + " rankedMethodHints="
              + ochiaiTargets.size());
    }

    List<Individual> population = initPopulation(model, rng, llmOp, preferred);
    if (LlmVerboseTrace.enabled()) {
      int llmInInit = 0;
      for (int i = 0; i < population.size(); i++) {
        Individual ind = population.get(i);
        for (Mutation m : ind.mutations()) {
          if (m.kind() == Mutation.Kind.REPLACE_FILE && "llm-fix".equals(m.operatorName())) {
            llmInInit++;
            LlmVerboseTrace.logNote("init_pop_slot i=" + i + " file=" + m.relativeSourcePath());
          } else if (m.kind() == Mutation.Kind.REPLACE_METHOD
              && "llm-fix".equals(m.operatorName())) {
            llmInInit++;
            LlmVerboseTrace.logNote(
                "init_pop_slot i="
                    + i
                    + " method="
                    + m.typeQualifiedName()
                    + "#"
                    + m.methodSignature()
                    + " ochiaiRank="
                    + OchiaiTarget.rankOf(
                        ochiaiTargets, m.typeQualifiedName(), m.methodSignature()));
          }
        }
      }
      LlmVerboseTrace.logNote(
          "init_population llm_mutation_count="
              + llmInInit
              + " / "
              + population.size()
              + " (REPLACE_METHOD preferred; null-check guards still prepended in pool)");
    }
    evaluateAll(population, evaluator, "init");
    Individual best = bestOf(population);
    double bestScore = best.score();
    List<String> log = new ArrayList<>();
    log.add(
        "gen=0 best="
            + best.score()
            + " repair="
            + best.isRepair()
            + " "
            + LlmAttemptStats.summarizeLine(llmAttempts)
            + " "
            + summarize(best));
    if (best.isRepair()) {
      return success(best, log);
    }

    for (int gen = 1; gen <= config.maxGenerations(); gen++) {
      double llmProb =
          schedule.llmProbability(gen, config.maxGenerations(), config.llmProbabilityOverride());
      List<Individual> next = new ArrayList<>();
      next.add(best.copy());
      while (next.size() < config.populationSize()) {
        Individual p1 = tournament(population, rng);
        Individual p2 = tournament(population, rng);
        Individual child = Crossover.crossover(p1, p2, rng);
        if (llmOp != null && llmProb > 0 && rng.nextDouble() < llmProb) {
          mutateLlm(child, model, rng, llmOp, preferred, gen);
        } else {
          if (llmOp != null && llmProb > 0) {
            LlmAttemptRecord skip = LlmAttemptRecord.scheduleSkip(gen, "mutate");
            llmAttempts.add(skip);
            System.out.println(skip.toLogLine());
          }
          mutateClassical(child, model, rng, preferred);
        }
        next.add(child);
      }
      evaluateAll(next, evaluator, "g" + gen);
      population = next;
      Individual genBest = bestOf(population);
      boolean improved =
          genBest.score() > bestScore + 1e-9 || (genBest.isRepair() && !best.isRepair());
      if (improved || (genBest.isRepair() && genBest.score() >= best.score())) {
        best = genBest.copy();
        bestScore = best.score();
      }
      schedule.record(improved);
      String line =
          "gen="
              + gen
              + " best="
              + String.format("%.4f", best.score())
              + " repair="
              + best.isRepair()
              + " plateau="
              + schedule.onPlateau()
              + " llmProb="
              + String.format("%.2f", llmProb)
              + " "
              + LlmAttemptStats.summarizeLine(llmAttempts)
              + " "
              + summarize(best);
      log.add(line);
      System.out.println("[hapr-d4j] " + line);
      if (best.isRepair()) {
        return success(best, log);
      }
    }

    return new Result(
        false,
        best,
        "repair failed\nbest=" + summarize(best) + "\n" + targetingSummary(),
        log,
        List.copyOf(llmAttempts));
  }

  /** Fraction of LLM attempts whose target matched Ochiai rank-1 (diagnostic for targeting). */
  private String targetingSummary() {
    if (ochiaiTargets.isEmpty() || llmAttempts.isEmpty()) {
      return "targeting=n/a";
    }
    OchiaiTarget top = ochiaiTargets.get(0);
    int considered = 0;
    int hits = 0;
    for (LlmAttemptRecord a : llmAttempts) {
      if (a.outcome() == com.hapr.llm.LlmAttemptOutcome.SCHEDULE_SKIP) {
        continue;
      }
      String loc = a.file() == null ? "" : a.file();
      if (loc.isBlank()) {
        continue;
      }
      considered++;
      int hash = loc.indexOf('#');
      String type = hash >= 0 ? loc.substring(0, hash) : loc;
      String meth = hash >= 0 ? loc.substring(hash + 1) : "";
      if (top.matchesMethod(type, meth)) {
        hits++;
      }
    }
    return String.format(
        java.util.Locale.ROOT,
        "gold_method_hits=%d/%d (%.1f%%) top=%s",
        hits,
        considered,
        considered == 0 ? 0.0 : (100.0 * hits / considered),
        top);
  }

  private Result success(Individual best, List<String> log) {
    String report =
        "REPAIR FOUND localization_mode="
            + config.localizationMode()
            + "\n"
            + summarize(best)
            + "\n"
            + LlmAttemptStats.summarizeLine(llmAttempts)
            + "\n"
            + targetingSummary()
            + "\nmutations:\n"
            + best.mutations().stream().map(m -> "  " + m).collect(Collectors.joining("\n"));
    return new Result(true, best, report, log, List.copyOf(llmAttempts));
  }

  private List<Individual> initPopulation(
      CtModel model, Random rng, LlmMutationOperator llmOp, List<String> preferred) {
    List<Individual> pop = new ArrayList<>();
    pop.add(new Individual(List.of()));
    List<Mutation> pool = new ArrayList<>();
    if (llmOp != null) {
      System.out.println("[hapr-d4j] Seeding init population with LLM proposals...");
      // Independent weighted draws (limit=1 each) so top Ochiai methods dominate init slots.
      int llmSeed = Math.min(16, Math.max(4, config.populationSize() / 2));
      for (int s = 0; s < llmSeed; s++) {
        LlmProposeResult seeded = llmOp.proposeTracked(model, rng, 1, 0, "init-seed");
        llmAttempts.addAll(seeded.attempts());
        pool.addAll(seeded.mutations());
      }
    }
    // Prefer null-check guards on FL-ranked methods/classes — common NPE fixes (e.g. Cli-5).
    NullCheckGuardOperator ncg = new NullCheckGuardOperator();
    List<Mutation> rawGuards = new ArrayList<>();
    for (Mutation m : ncg.propose(model, rng, 500)) {
      if (preferred.isEmpty()
          || preferred.stream().anyMatch(c -> m.typeQualifiedName().equals(c))) {
        rawGuards.add(m);
      }
    }
    List<Mutation> guards =
        !ochiaiTargets.isEmpty()
            ? concentrateGuards(rawGuards, ochiaiTargets, preferred, rng)
            : diversifyByPreferred(rawGuards, preferred, 3);
    System.out.println(
        "[hapr-d4j] null-check seeds for preferred classes="
            + guards.size()
            + " (from "
            + rawGuards.size()
            + " raw; ochiaiMethodBias="
            + !ochiaiTargets.isEmpty()
            + ")");
    pool.addAll(0, guards);
    for (MutationOperator op : classicalOperators) {
      if (op instanceof NullCheckGuardOperator) {
        continue; // already seeded above
      }
      pool.addAll(op.propose(model, rng, 40));
    }
    if (!ochiaiTargets.isEmpty()) {
      pool = FaultLocalizer.prioritizeByOchiai(pool, ochiaiTargets, rng);
      System.out.println(
          "[hapr-d4j] localized mutations prioritized by Ochiai methods top="
              + ochiaiTargets.get(0));
    } else if (!preferred.isEmpty()) {
      pool = FaultLocalizer.prioritize(pool, preferred, rng);
      System.out.println("[hapr-d4j] localized mutations prioritized for " + preferred);
    } else {
      Collections.shuffle(pool, rng);
    }
    for (int i = 0; i < config.populationSize() - 1 && i < pool.size(); i++) {
      pop.add(new Individual(List.of(pool.get(i))));
    }
    while (pop.size() < config.populationSize()) {
      if (pool.isEmpty()) pop.add(new Individual(List.of()));
      else pop.add(new Individual(List.of(pool.get(rng.nextInt(pool.size())))));
    }
    return pop;
  }

  private void mutateClassical(
      Individual child, CtModel model, Random rng, List<String> preferred) {
    MutationOperator op = classicalOperators.get(rng.nextInt(classicalOperators.size()));
    List<Mutation> proposals = op.propose(model, rng, 8);
    if (proposals.isEmpty()) return;
    if (!ochiaiTargets.isEmpty()) {
      proposals = FaultLocalizer.prioritizeByOchiai(proposals, ochiaiTargets, rng);
    } else {
      proposals = FaultLocalizer.prioritize(proposals, preferred, rng);
    }
    child.mutations().clear();
    child.mutations().add(proposals.get(0));
  }

  private void mutateLlm(
      Individual child,
      CtModel model,
      Random rng,
      LlmMutationOperator llmOp,
      List<String> preferred,
      int generation) {
    // Each LLM mutate re-samples a target from the weighted Ochiai distribution (not from the
    // parent's prior method). Concentration must therefore live in the sampler, not inheritance.
    LlmProposeResult pr = llmOp.proposeTracked(model, rng, 1, generation, "mutate");
    llmAttempts.addAll(pr.attempts());
    if (pr.mutations().isEmpty()) {
      mutateClassical(child, model, rng, preferred);
      return;
    }
    child.mutations().clear();
    child.mutations().add(pr.mutations().get(0));
  }

  private void evaluateAll(
      List<Individual> pop, Defects4JFitnessEvaluator evaluator, String tag) throws Exception {
    int i = 0;
    for (Individual ind : pop) {
      String workTag = tag + "-" + (i++);
      FitnessResult fr = evaluator.evaluate(ind.mutations(), workTag);
      ind.setFitness(fr);
      if (LlmVerboseTrace.enabled()) {
        for (Mutation m : ind.mutations()) {
          if (m.kind() == Mutation.Kind.REPLACE_FILE && "llm-fix".equals(m.operatorName())) {
            LlmVerboseTrace.logFitness(m, fr, workTag);
          } else if (m.kind() == Mutation.Kind.REPLACE_METHOD
              && "llm-fix".equals(m.operatorName())) {
            LlmVerboseTrace.logFitness(m, fr, workTag);
          }
        }
      }
    }
  }

  private Individual tournament(List<Individual> pop, Random rng) {
    Individual best = null;
    for (int i = 0; i < config.tournamentSize(); i++) {
      Individual cand = pop.get(rng.nextInt(pop.size()));
      if (best == null
          || cand.isRepair() && !best.isRepair()
          || cand.score() > best.score()) {
        best = cand;
      }
    }
    return best;
  }

  private static Individual bestOf(List<Individual> pop) {
    return pop.stream()
        .max(
            Comparator.comparing((Individual i) -> i.isRepair())
                .thenComparingDouble(Individual::score))
        .orElseThrow();
  }

  private static String summarize(Individual ind) {
    if (ind.fitness() == null) return "(unevaluated)";
    return ind.fitness().toString() + " edits=" + ind.mutations().size();
  }

  private static List<String> toSourcePaths(List<String> classNames) {
    if (classNames == null || classNames.isEmpty()) return List.of();
    return classNames.stream()
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .map(c -> c.replace('.', '/') + ".java")
        .collect(Collectors.toList());
  }

  private static List<String> classesFromOchiai(List<OchiaiTarget> targets) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    for (OchiaiTarget t : targets) {
      out.add(t.typeQualifiedName());
    }
    return List.copyOf(out);
  }

  private static List<RankedMethodHint> toRankedHints(List<OchiaiTarget> targets) {
    if (targets == null || targets.isEmpty()) {
      return List.of();
    }
    List<RankedMethodHint> out = new ArrayList<>();
    for (OchiaiTarget t : targets) {
      out.add(
          new RankedMethodHint(
              t.typeQualifiedName(), t.methodName(), t.suspiciousness(), t.rank()));
    }
    return List.copyOf(out);
  }

  /**
   * Concentrate null-check init seeds on top Ochiai methods (~70% of slots when topScore high),
   * with a small round-robin diversity tail across preferred classes.
   */
  private static List<Mutation> concentrateGuards(
      List<Mutation> guards, List<OchiaiTarget> targets, List<String> preferred, Random rng) {
    if (guards == null || guards.isEmpty()) {
      return List.of();
    }
    List<Mutation> ordered = FaultLocalizer.prioritizeByOchiai(guards, targets, rng);
    // Keep diversity: append a few class-diversified leftovers not already taken
    List<Mutation> diversify = diversifyByPreferred(guards, preferred, 1);
    LinkedHashSet<Mutation> out = new LinkedHashSet<>();
    int concentrate = Math.min(ordered.size(), Math.max(8, (int) (ordered.size() * 0.7)));
    for (int i = 0; i < concentrate; i++) {
      out.add(ordered.get(i));
    }
    for (Mutation m : diversify) {
      out.add(m);
      if (out.size() >= ordered.size()) {
        break;
      }
    }
    return new ArrayList<>(out);
  }

  /**
   * Round-robin up to {@code perClass} null-check mutations per preferred class, walking classes
   * in Ochiai order so every top-ranked type gets init slots.
   */
  private static List<Mutation> diversifyByPreferred(
      List<Mutation> guards, List<String> preferred, int perClass) {
    if (guards == null || guards.isEmpty()) {
      return List.of();
    }
    if (preferred == null || preferred.isEmpty() || perClass <= 0) {
      return List.copyOf(guards);
    }
    java.util.Map<String, List<Mutation>> byClass = new java.util.LinkedHashMap<>();
    for (String c : preferred) {
      byClass.put(c, new ArrayList<>());
    }
    List<Mutation> other = new ArrayList<>();
    for (Mutation m : guards) {
      String qn = m.typeQualifiedName();
      if (byClass.containsKey(qn)) {
        byClass.get(qn).add(m);
      } else {
        other.add(m);
      }
    }
    List<Mutation> out = new ArrayList<>();
    boolean added;
    do {
      added = false;
      for (String c : preferred) {
        List<Mutation> bucket = byClass.get(c);
        int taken = 0;
        for (Mutation m : out) {
          if (c.equals(m.typeQualifiedName())) taken++;
        }
        if (taken >= perClass || bucket.isEmpty()) {
          continue;
        }
        out.add(bucket.remove(0));
        added = true;
      }
    } while (added);
    out.addAll(other);
    return out;
  }
}
