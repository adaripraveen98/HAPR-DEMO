package com.hapr.ga;

import com.hapr.ast.AstModelLoader;
import com.hapr.ast.ClassicalOperators;
import com.hapr.ast.Mutation;
import com.hapr.ast.MutationOperator;
import com.hapr.fitness.BaselineTestProfile;
import com.hapr.fitness.CommandRunner;
import com.hapr.fitness.FitnessResult;
import com.hapr.fitness.LocalCommandRunner;
import com.hapr.fitness.MavenTestFitnessEvaluator;
import com.hapr.llm.HttpFixClient;
import com.hapr.llm.LlmMutationOperator;
import com.hapr.llm.RankedMethodHint;
import com.hapr.sandbox.DockerCommandRunner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import spoon.reflect.CtModel;

public final class GeneticAlgorithm {
  public record Result(
      boolean success,
      Individual best,
      String report,
      List<String> generationLog,
      List<GenerationSnapshot> snapshots) {}

  private final GaConfig config;
  private final List<MutationOperator> classicalOperators;
  private final AdaptiveSchedule schedule = new AdaptiveSchedule();
  private List<OchiaiTarget> ochiaiTargets = List.of();

  public GeneticAlgorithm(GaConfig config) {
    this.config = config;
    this.classicalOperators = ClassicalOperators.all();
  }

  public Result run() throws Exception {
    Files.createDirectories(config.workRoot());
    Files.createDirectories(config.mavenRepo());

    CommandRunner runner;
    boolean dockerStyle;
    if (config.sandboxMode() == GaConfig.SandboxMode.DOCKER) {
      runner = new DockerCommandRunner("maven:3.9.9-eclipse-temurin-17", config.mavenRepo());
      dockerStyle = true;
      System.out.println("[hapr] sandbox=DOCKER (ephemeral containers, shared m2 mount)");
    } else {
      runner = new LocalCommandRunner();
      dockerStyle = false;
      System.out.println("[hapr] sandbox=LOCAL");
    }

    System.out.println("[hapr] Capturing baseline test profile...");
    BaselineTestProfile baseline =
        MavenTestFitnessEvaluator.captureBaseline(
            config.projectRoot(),
            config.workRoot(),
            config.mavenRepo(),
            runner,
            dockerStyle,
            config.sourceRoot());
    System.out.println("[hapr] " + baseline + " failing=" + baseline.failing());

    MavenTestFitnessEvaluator evaluator =
        new MavenTestFitnessEvaluator(
            config.projectRoot(),
            config.workRoot(),
            config.mavenRepo(),
            baseline,
            runner,
            dockerStyle,
            config.sourceRoot());

    CtModel model = AstModelLoader.load(config.projectRoot(), config.sourceRoot());
    Random rng = new Random(config.seed());

    List<String> preferred =
        FaultLocalizer.merge(
            config.preferredClasses(), FaultLocalizer.fromFailingTests(baseline.failing()));
    List<OchiaiTarget> resolvedTargets = List.of();
    if (!"off".equals(config.localizationMode())
        && !"heuristic".equals(config.localizationMode())) {
      try {
        System.out.println("[hapr] Running GZoltar Ochiai localization…");
        GzoltarLocalizer.Ranking ranking =
            GzoltarLocalizer.localize(
                config.projectRoot(),
                config.workRoot(),
                config.mavenRepo(),
                runner,
                dockerStyle,
                40);
        System.out.println("[hapr] GZoltar: " + ranking.detail());
        preferred = FaultLocalizer.merge(ranking.classes(), preferred);
        if (ranking.rankingFile() != null && Files.isRegularFile(ranking.rankingFile())) {
          resolvedTargets =
              OchiaiTarget.fromScoredEntries(
                  GzoltarLocalizer.parseOchiaiEntries(ranking.rankingFile(), 160));
        }
      } catch (Exception e) {
        System.err.println("[hapr] GZoltar failed, using heuristics: " + e.getMessage());
      }
    }
    this.ochiaiTargets = resolvedTargets;
    if (!preferred.isEmpty()) {
      System.out.println("[hapr] fault localization preferredClasses=" + preferred);
    }
    if (!ochiaiTargets.isEmpty()) {
      System.out.println(
          "[hapr] Ochiai method targets top=" + ochiaiTargets.get(0) + " n=" + ochiaiTargets.size());
    }

    List<String> llmPreferred =
        !ochiaiTargets.isEmpty()
            ? ochiaiTargets.stream()
                .map(OchiaiTarget::typeQualifiedName)
                .distinct()
                .toList()
            : preferred;

    LlmMutationOperator llmOp = null;
    if (config.enableLlm()) {
      List<RankedMethodHint> hints =
          ochiaiTargets.stream()
              .map(
                  t ->
                      new RankedMethodHint(
                          t.typeQualifiedName(), t.methodName(), t.suspiciousness(), t.rank()))
              .toList();
      llmOp =
          new LlmMutationOperator(
              new HttpFixClient(config.fixApiBase(), config.ollamaBase(), config.llmModel()),
              config.projectRoot(),
              config.sourceRoot(),
              String.join(", ", baseline.failing()),
              llmPreferred.stream().map(c -> c.replace('.', '/') + ".java").toList(),
              hints);
      System.out.println(
          "[hapr] LLM enabled model="
              + config.llmModel()
              + " fixApi="
              + config.fixApiBase()
              + " ollama="
              + config.ollamaBase()
              + " rankedMethodHints="
              + hints.size());
    }

    List<Individual> population = initPopulation(model, rng, preferred);
    evaluateAll(population, evaluator, "init");

    Individual best = bestOf(population);
    double bestScore = best.score();
    List<String> log = new ArrayList<>();
    List<GenerationSnapshot> snapshots = new ArrayList<>();
    snapshots.add(GenerationSnapshot.from(0, best));
    log.add("gen=0 best=" + best.score() + " repair=" + best.isRepair() + " " + summarize(best));

    if (best.isRepair()) {
      return success(best, log, snapshots);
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
          mutateLlm(child, model, rng, llmOp);
        } else {
          mutateClassical(child, model, rng);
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
      snapshots.add(GenerationSnapshot.from(gen, best));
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
              + summarize(best);
      log.add(line);
      System.out.println("[hapr] " + line);

      if (best.isRepair()) {
        return success(best, log, snapshots);
      }
    }

    String report =
        "repair failed\n"
            + "best non-repair candidate score="
            + String.format("%.4f", best.score())
            + " msg="
            + (best.fitness() == null ? "?" : best.fitness().message())
            + "\n"
            + summarize(best);
    return new Result(false, best, report, log, snapshots);
  }

  private Result success(Individual best, List<String> log, List<GenerationSnapshot> snapshots) {
    String report =
        "REPAIR FOUND\n"
            + summarize(best)
            + "\nmutations:\n"
            + best.mutations().stream().map(m -> "  " + m).collect(Collectors.joining("\n"));
    return new Result(true, best, report, log, snapshots);
  }

  private List<Individual> initPopulation(
      CtModel model, Random rng, List<String> preferred) {
    List<Individual> pop = new ArrayList<>();
    pop.add(new Individual(List.of()));
    List<Mutation> pool = new ArrayList<>();
    for (MutationOperator op : classicalOperators) {
      pool.addAll(op.propose(model, rng, 40));
    }
    pool = FaultLocalizer.prioritize(pool, preferred, rng);
    for (int i = 0; i < config.populationSize() - 1 && i < pool.size(); i++) {
      pop.add(new Individual(List.of(pool.get(i))));
    }
    while (pop.size() < config.populationSize()) {
      if (pool.isEmpty()) {
        pop.add(new Individual(List.of()));
      } else {
        pop.add(new Individual(List.of(pool.get(rng.nextInt(pool.size())))));
      }
    }
    return pop;
  }

  private void mutateClassical(Individual child, CtModel model, Random rng) {
    MutationOperator op = classicalOperators.get(rng.nextInt(classicalOperators.size()));
    List<Mutation> proposals = op.propose(model, rng, 8);
    if (proposals.isEmpty()) return;
    Mutation m = proposals.get(rng.nextInt(proposals.size()));
    child.mutations().clear();
    child.mutations().add(m);
  }

  private void mutateLlm(
      Individual child, CtModel model, Random rng, LlmMutationOperator llmOp) {
    // Maven GA path: tracked outcomes live in Defects4JGeneticAlgorithm for suite runs.
    List<Mutation> proposals = llmOp.propose(model, rng, 1);
    if (proposals.isEmpty()) {
      mutateClassical(child, model, rng);
      return;
    }
    child.mutations().clear();
    child.mutations().add(proposals.get(0));
  }

  private void evaluateAll(List<Individual> pop, MavenTestFitnessEvaluator evaluator, String tag)
      throws Exception {
    int i = 0;
    for (Individual ind : pop) {
      FitnessResult fr = evaluator.evaluate(ind.mutations(), tag + "-" + (i++));
      ind.setFitness(fr);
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
}
