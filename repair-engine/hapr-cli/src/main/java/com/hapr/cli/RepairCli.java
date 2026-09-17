package com.hapr.cli;

import com.hapr.ga.EngineJsonReport;
import com.hapr.ga.GaConfig;
import com.hapr.ga.GeneticAlgorithm;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
    name = "hapr-repair",
    mixinStandardHelpOptions = true,
    description =
        "HAPR repair engine: classical GA + optional LLM mutations + local/Docker sandbox")
public final class RepairCli implements Callable<Integer> {

  @Option(names = "--project", required = true, description = "Path to Maven project to repair")
  Path project;

  @Option(names = "--work", description = "Working directory for candidate copies")
  Path work;

  @Option(names = "--maven-repo", description = "Shared local Maven repo cache")
  Path mavenRepo;

  @Option(names = "--population", defaultValue = "40")
  int population;

  @Option(names = "--generations", defaultValue = "10")
  int generations;

  @Option(names = "--seed", defaultValue = "42")
  long seed;

  @Option(
      names = "--llm-probability",
      defaultValue = "0",
      description =
          "0=classical only; >0=fixed LLM rate; <0=adaptive (25%%→5%%, +15%% on plateau)")
  double llmProbability;

  @Option(
      names = "--fix-api",
      defaultValue = "http://localhost:8080",
      description = "Orchestration API base (POST /api/v1/fix)")
  String fixApi;

  @Option(
      names = "--ollama",
      defaultValue = "http://localhost:11434",
      description = "Ollama base URL (fallback when fix API is down)")
  String ollama;

  @Option(
      names = "--model",
      defaultValue = "hapr-repair-model",
      description = "Ollama / Tier-1 model name")
  String model;

  @Option(
      names = "--sandbox",
      defaultValue = "LOCAL",
      description = "LOCAL or DOCKER")
  String sandbox;

  @Option(
      names = "--source-root",
      defaultValue = "src/main/java",
      description = "Relative Java source root under the project")
  String sourceRoot;

  @Option(
      names = "--json-out",
      description = "Write orchestration-compatible JSON engine report to this path")
  Path jsonOut;

  @Option(names = "--job-id", description = "Optional job UUID embedded in JSON report")
  String jobId;

  @Option(
      names = "--prefer-classes",
      description =
          "Comma-separated FQCN hints for fault localization (merged with failing-test heuristics)")
  String preferClasses;

  @Option(
      names = "--localization",
      defaultValue = "gzoltar",
      description = "gzoltar | oracle (debug) | heuristic | off")
  String localization;

  @Override
  public Integer call() throws Exception {
    Path projectRoot = project.toAbsolutePath().normalize();
    Path workRoot =
        (work != null ? work : projectRoot.resolveSibling(projectRoot.getFileName() + "-work"))
            .toAbsolutePath()
            .normalize();
    Path repo =
        (mavenRepo != null ? mavenRepo : workRoot.resolve("m2"))
            .toAbsolutePath()
            .normalize();

    GaConfig.SandboxMode mode =
        "DOCKER".equalsIgnoreCase(sandbox)
            ? GaConfig.SandboxMode.DOCKER
            : GaConfig.SandboxMode.LOCAL;

    List<String> preferred = List.of();
    if (preferClasses != null && !preferClasses.isBlank()) {
      preferred =
          Arrays.stream(preferClasses.split(","))
              .map(String::trim)
              .filter(s -> !s.isEmpty())
              .toList();
    }

    GaConfig config =
        new GaConfig(
            projectRoot,
            workRoot,
            repo,
            population,
            generations,
            3,
            seed,
            llmProbability,
            fixApi,
            ollama,
            model,
            mode,
            sourceRoot,
            preferred,
            localization);
    System.out.println("[hapr] project=" + projectRoot);
    System.out.println(
        "[hapr] population="
            + population
            + " generations="
            + generations
            + " llmProb="
            + llmProbability
            + " sandbox="
            + mode
            + " model="
            + model);

    GeneticAlgorithm.Result result = new GeneticAlgorithm(config).run();
    System.out.println("=====");
    System.out.println(result.report());

    if (jsonOut != null) {
      UUID id = null;
      if (jobId != null && !jobId.isBlank()) {
        id = UUID.fromString(jobId.trim());
      }
      EngineJsonReport.write(
          jsonOut.toAbsolutePath().normalize(), id, result, result.snapshots(), model);
      System.out.println("[hapr] wrote json report " + jsonOut.toAbsolutePath());
    }
    return result.success() ? 0 : 1;
  }

  public static void main(String[] args) {
    int code = new CommandLine(new RepairCli()).execute(args);
    System.exit(code);
  }
}
