package com.hapr.defects4j;

import com.hapr.ga.GaConfig;
import com.hapr.llm.LlmAttemptRecord;
import com.hapr.llm.LlmAttemptStats;
import com.hapr.llm.LlmVerboseTrace;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
    name = "hapr-defects4j",
    mixinStandardHelpOptions = true,
    description = "Checkout a Defects4J bug and run HAPR repair (classical + LLM)")
public final class Defects4JCli implements Callable<Integer> {

  @Option(names = "--project", description = "Defects4J project id (e.g. Lang); required unless --bugs-file")
  String project;

  @Option(names = "--bug", description = "Bug id (integer); required unless --bugs-file")
  Integer bugId;

  @Option(names = "--workdir", required = true, description = "Directory for checkout + GA work")
  Path workdir;

  @Option(names = "--population", defaultValue = "20")
  int population;

  @Option(names = "--generations", defaultValue = "5")
  int generations;

  @Option(names = "--seed", defaultValue = "42")
  long seed;

  @Option(
      names = "--llm-probability",
      defaultValue = "-1",
      description = "0=off; >0 fixed; <0 adaptive (default)")
  double llmProbability;

  @Option(names = "--fix-api", defaultValue = "http://localhost:8080")
  String fixApi;

  @Option(names = "--ollama", description = "Ollama base URL (default: env OLLAMA / OLLAMA_HOST / localhost)")
  String ollama;

  @Option(names = "--model", defaultValue = "hapr-repair-model")
  String model;

  @Option(
      names = "--compare-models",
      description =
          "Comma-separated Ollama models to A/B (overrides --model). Runs each bug × each model.")
  String compareModels;

  @Option(
      names = "--results-json",
      description = "Write a JSON summary of all runs (for benchmark aggregation)")
  Path resultsJson;

  @Option(
      names = "--d4j-mode",
      defaultValue = "AUTO",
      description = "AUTO | LOCAL | DOCKER")
  String d4jMode;

  @Option(names = "--d4j-image", defaultValue = "hapr-defects4j:latest")
  String d4jImage;

  @Option(
      names = "--batch",
      description = "Comma-separated extra bugs to run after the primary (same project)")
  String batch;

  @Option(
      names = "--bugs-file",
      description =
          "CSV/lines of project,bugId (comments with #). Overrides --project/--bug/--batch.")
  Path bugsFile;

  @Option(
      names = "--localization",
      defaultValue = "gzoltar",
      description =
          "gzoltar (default, real Ochiai SBFL) | oracle (DEBUG ONLY: classes.modified) | heuristic | off")
  String localization;

  @Option(
      names = "--suite-name",
      description =
          "Logical suite id recorded in results run_config (e.g. medium, fullspec-subset)."
              + " Defaults to bugs-file stem or 'adhoc'.")
  String suiteName;

  @Option(
      names = "--verbose-llm-trace",
      description =
          "Write per-LLM-attempt JSONL (proposal preview + compile/fitness) under each GA workdir"
              + " as llm-trace.jsonl")
  boolean verboseLlmTrace;

  @Override
  public Integer call() throws Exception {
    Path root = workdir.toAbsolutePath().normalize();
    Files.createDirectories(root);
    if (verboseLlmTrace) {
      LlmVerboseTrace.enable(root);
    }

    Defects4JRunner.Mode mode =
        switch (d4jMode.toUpperCase()) {
          case "LOCAL" -> Defects4JRunner.Mode.LOCAL;
          case "DOCKER" -> Defects4JRunner.Mode.DOCKER;
          default -> Defects4JRunner.Mode.AUTO;
        };
    Defects4JRunner runner = new Defects4JRunner(mode, d4jImage);
    System.out.println("[hapr-d4j] mode=" + runner.resolveMode() + " image=" + d4jImage);
    this.ollama = resolveOllamaBase(ollama);
    System.out.println("[hapr-d4j] ollama=" + ollama);

    List<BugRef> jobs = new ArrayList<>();
    if (bugsFile != null) {
      jobs.addAll(loadBugsFile(bugsFile));
    } else {
      if (project == null || project.isBlank() || bugId == null) {
        throw new IllegalArgumentException("Provide --project and --bug, or --bugs-file");
      }
      jobs.add(new BugRef(project, bugId));
      if (batch != null && !batch.isBlank()) {
        Arrays.stream(batch.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .map(Integer::parseInt)
            .forEach(id -> jobs.add(new BugRef(project, id)));
      }
    }

    List<String> models = new ArrayList<>();
    if (compareModels != null && !compareModels.isBlank()) {
      Arrays.stream(compareModels.split(","))
          .map(String::trim)
          .filter(s -> !s.isEmpty())
          .forEach(models::add);
    } else {
      models.add(model);
    }

    Map<String, Object> runConfig = buildRunConfig(models, jobs);
    System.out.println(
        "[hapr-d4j] run_config population="
            + population
            + " generations="
            + generations
            + " llm_probability="
            + llmProbability
            + " suite="
            + runConfig.get("suite")
            + " models="
            + models);

    List<Map<String, Object>> results = new ArrayList<>();
    // Flush config before any bug so unattended runs can be verified immediately.
    if (resultsJson != null) {
      writeResults(resultsJson.toAbsolutePath().normalize(), results, models, jobs, runConfig);
    }
    int failures = 0;
    // Batch by model (outer), then bugs (inner) — not interleaved. On GPUs that cannot
    // hold two large models in VRAM at once, this pays the reload cost once per model
    // switch rather than once per bug.
    for (String m : models) {
      for (BugRef job : jobs) {
        this.project = job.project();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("project", job.project());
        row.put("bug", job.bugId());
        row.put("model", m);
        try {
          RunOutcome outcome = runOne(runner, root, job.bugId(), m);
          row.put("localization_mode", outcome.localizationMode);
          row.put("success", outcome.success);
          row.put("report", outcome.report);
          row.put("started_at", outcome.startedAt);
          row.put("finished_at", outcome.finishedAt);
          row.put("llm_stats", outcome.llmStats);
          row.put("llm_attempts", outcome.llmAttempts);
          if (!outcome.success) {
            failures++;
          }
        } catch (Exception e) {
          failures++;
          String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
          System.err.println(
              "[hapr-d4j] FAILED " + job.project() + "-" + job.bugId() + " model=" + m + " — " + msg);
          e.printStackTrace(System.err);
          row.put("localization_mode", localization == null ? "gzoltar" : localization);
          row.put("success", false);
          row.put("report", "FAILED: " + msg);
          row.put("started_at", Instant.now().toString());
          row.put("finished_at", Instant.now().toString());
          row.put("llm_stats", LlmAttemptStats.summarize(List.of()));
          row.put("llm_attempts", List.of());
        }
        results.add(row);
        // Flush after every bug so a mid-suite crash still leaves partial results on disk.
        if (resultsJson != null) {
          writeResults(
              resultsJson.toAbsolutePath().normalize(), results, models, jobs, runConfig);
        }
      }
    }

    if (resultsJson != null) {
      System.out.println("[hapr-d4j] wrote results " + resultsJson.toAbsolutePath());
    }

    printLlmRollup(results);

    if (models.size() > 1) {
      System.out.println("===== model comparison =====");
      for (String m : models) {
        long ok =
            results.stream()
                .filter(r -> m.equals(r.get("model")) && Boolean.TRUE.equals(r.get("success")))
                .count();
        System.out.println(m + ": " + ok + "/" + jobs.size() + " fixed");
      }
    }

    return failures == 0 ? 0 : 1;
  }

  @SuppressWarnings("unchecked")
  private static void printLlmRollup(List<Map<String, Object>> results) {
    Map<String, Integer> rollup = new LinkedHashMap<>();
    for (String k :
        List.of(
            "llm_attempts",
            "llm_successes",
            "llm_failed_exception",
            "llm_empty_response",
            "llm_truncated",
            "schedule_skips")) {
      rollup.put(k, 0);
    }
    for (Map<String, Object> r : results) {
      Object statsObj = r.get("llm_stats");
      if (!(statsObj instanceof Map<?, ?> stats)) {
        continue;
      }
      for (String k : rollup.keySet()) {
        Object v = stats.get(k);
        if (v instanceof Number n) {
          rollup.merge(k, n.intValue(), Integer::sum);
        }
      }
    }
    System.out.println("===== llm attempt rollup =====");
    System.out.println(
        String.format(
            Locale.ROOT,
            "llm_attempts=%d llm_successes=%d llm_failed_exception=%d llm_empty_response=%d llm_truncated=%d schedule_skips=%d",
            rollup.get("llm_attempts"),
            rollup.get("llm_successes"),
            rollup.get("llm_failed_exception"),
            rollup.get("llm_empty_response"),
            rollup.get("llm_truncated"),
            rollup.get("schedule_skips")));
  }

  private static List<BugRef> loadBugsFile(Path file) throws Exception {
    List<BugRef> out = new ArrayList<>();
    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
      String t = line.trim();
      if (t.isEmpty() || t.startsWith("#")) continue;
      String[] parts = t.split("[,\\s]+");
      if (parts.length < 2) {
        throw new IllegalArgumentException("Bad bugs-file line: " + line);
      }
      out.add(new BugRef(parts[0].trim(), Integer.parseInt(parts[1].trim())));
    }
    if (out.isEmpty()) {
      throw new IllegalArgumentException("bugs-file is empty: " + file);
    }
    return out;
  }

  /** Prefer CLI --ollama, then OLLAMA / OLLAMA_HOST env, then localhost. */
  static String resolveOllamaBase(String cliOrNull) {
    String raw = cliOrNull;
    if (raw == null || raw.isBlank()) {
      raw = System.getenv("OLLAMA");
    }
    if (raw == null || raw.isBlank()) {
      raw = System.getenv("OLLAMA_HOST");
    }
    if (raw == null || raw.isBlank()) {
      raw = "http://localhost:11434";
    }
    raw = raw.trim();
    if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
      raw = "http://" + raw;
    }
    while (raw.endsWith("/")) {
      raw = raw.substring(0, raw.length() - 1);
    }
    return raw;
  }

  private record BugRef(String project, int bugId) {}

  private RunOutcome runOne(Defects4JRunner runner, Path root, int id, String modelName)
      throws Exception {
    String started = Instant.now().toString();
    Path checkout = root.resolve(project + "-" + id + "b");
    Path gaWork = root.resolve(project + "-" + id + "-" + sanitize(modelName) + "-ga");
    if (!Files.isDirectory(checkout)) {
      System.out.println("[hapr-d4j] Checking out " + project + "-" + id + "b → " + checkout);
      runner.checkout(project, id, checkout);
    } else {
      System.out.println("[hapr-d4j] Reusing checkout " + checkout);
    }

    String srcDir = runner.exportProperty(checkout, "dir.src.classes");
    srcDir = srcDir.replace('\\', '/');
    if (srcDir.startsWith("./")) {
      srcDir = srcDir.substring(2);
    }

    String locMode =
        localization == null || localization.isBlank()
            ? "gzoltar"
            : localization.trim().toLowerCase();
    if ("oracle".equals(locMode)) {
      System.out.println(
          "[hapr-d4j] WARNING: localization_mode=oracle uses classes.modified (ground truth)."
              + " Do NOT report fix rates from this mode as real SBFL results.");
    }

    LocalizationSeed loc = resolveLocalization(runner, checkout, gaWork, locMode);

    System.out.println(
        "[hapr-d4j] source root="
            + srcDir
            + " model="
            + modelName
            + " localization_mode="
            + locMode
            + " preferredClasses="
            + loc.classes()
            + " ochiaiEntries="
            + loc.entries().size());

    GaConfig config =
        new GaConfig(
            checkout,
            gaWork,
            gaWork.resolve("m2"),
            population,
            generations,
            3,
            seed,
            llmProbability,
            fixApi,
            ollama,
            modelName,
            GaConfig.SandboxMode.LOCAL,
            srcDir,
            loc.classes(),
            locMode);

    Defects4JGeneticAlgorithm.Result result =
        new Defects4JGeneticAlgorithm(config, runner, loc.classes(), loc.entries()).run();
    System.out.println(
        "===== "
            + project
            + "-"
            + id
            + " model="
            + modelName
            + " localization_mode="
            + locMode
            + " =====");
    System.out.println(result.report());
    Map<String, Integer> llmStats = LlmAttemptStats.summarize(result.llmAttempts());
    List<Map<String, Object>> llmAttemptsJson = toAttemptMaps(result.llmAttempts());
    System.out.println("[hapr-d4j] " + LlmAttemptStats.summarizeLine(result.llmAttempts()));
    return new RunOutcome(
        result.success(),
        result.report(),
        started,
        Instant.now().toString(),
        locMode,
        llmStats,
        llmAttemptsJson);
  }

  private static List<Map<String, Object>> toAttemptMaps(List<LlmAttemptRecord> attempts) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (attempts == null) {
      return out;
    }
    for (LlmAttemptRecord a : attempts) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("generation", a.generation());
      m.put("phase", a.phase());
      m.put("outcome", a.outcome().name().toLowerCase(Locale.ROOT));
      m.put("file", a.file());
      m.put("detail", a.detail());
      out.add(m);
    }
    return out;
  }

  private record LocalizationSeed(
      List<String> classes, List<com.hapr.ga.GzoltarLocalizer.ScoredEntry> entries) {}

  private LocalizationSeed resolveLocalization(
      Defects4JRunner runner, Path checkout, Path gaWork, String locMode) throws Exception {
    return switch (locMode) {
      case "off" -> new LocalizationSeed(List.of(), List.of());
      case "oracle" -> {
        List<String> modified = exportClassesModified(runner, checkout);
        System.out.println("[hapr-d4j] oracle classes.modified=" + modified);
        yield new LocalizationSeed(modified, List.of());
      }
      case "heuristic" -> {
        System.out.println("[hapr-d4j] localization=heuristic (failing-test name hints only)");
        yield new LocalizationSeed(List.of(), List.of());
      }
      default -> {
        // gzoltar (default): real Ochiai SBFL — never seed with classes.modified
        try {
          System.out.println("[hapr-d4j] Running GZoltar Ochiai localization (Defects4J CLI)…");
          // Fetch enough method-level rows so top-K classes still leave ranked methods for targeting.
          Defects4JGzoltarLocalizer.Result fl =
              Defects4JGzoltarLocalizer.localize(
                  checkout, gaWork, runner, gaWork.resolve("m2"), 40);
          System.out.println("[hapr-d4j] GZoltar: " + fl.detail());
          if (fl.rankingFile() != null) {
            System.out.println("[hapr-d4j] Ochiai ranking: " + fl.rankingFile());
          }
          if (!fl.topEntries().isEmpty()) {
            System.out.println("[hapr-d4j] Ochiai top suspiciousness scores:");
            System.out.print(Defects4JGzoltarLocalizer.formatTopScores(fl.topEntries(), 15));
          } else {
            System.err.println(
                "[hapr-d4j] GZoltar produced no scores; falling back to failing-test heuristics");
          }
          yield new LocalizationSeed(fl.classes(), fl.topEntries());
        } catch (Exception e) {
          System.err.println(
              "[hapr-d4j] GZoltar failed (" + e.getMessage() + "); using failing-test heuristics");
          yield new LocalizationSeed(List.of(), List.of());
        }
      }
    };
  }

  private List<String> resolvePreferredClasses(
      Defects4JRunner runner, Path checkout, Path gaWork, String locMode) throws Exception {
    return resolveLocalization(runner, checkout, gaWork, locMode).classes();
  }

  private static List<String> exportClassesModified(Defects4JRunner runner, Path checkout) {
    try {
      String mod = runner.exportProperty(checkout, "classes.modified");
      return Arrays.stream(mod.split("[\\s,]+"))
          .map(String::trim)
          .filter(s -> !s.isEmpty())
          .toList();
    } catch (Exception e) {
      System.err.println("[hapr-d4j] could not export classes.modified: " + e.getMessage());
      return List.of();
    }
  }

  private static String sanitize(String modelName) {
    return modelName.replaceAll("[^a-zA-Z0-9._-]+", "_");
  }

  /**
   * Snapshot of CLI fields actually used for this process (not a separate config file that could
   * drift). Written into results JSON as {@code run_config}.
   */
  Map<String, Object> buildRunConfig(List<String> models, List<BugRef> jobs) {
    String suite = suiteName;
    if (suite == null || suite.isBlank()) {
      if (bugsFile != null) {
        String name = bugsFile.getFileName().toString();
        int dot = name.lastIndexOf('.');
        suite = dot > 0 ? name.substring(0, dot) : name;
      } else {
        suite = "adhoc";
      }
    }
    Map<String, Object> cfg = new LinkedHashMap<>();
    cfg.put("suite", suite);
    cfg.put("population", population);
    cfg.put("generations", generations);
    cfg.put("llm_probability", llmProbability);
    cfg.put("seed", seed);
    cfg.put("models", List.copyOf(models));
    cfg.put("compare_models", compareModels == null ? "" : compareModels);
    cfg.put("model", model);
    cfg.put("localization", localization == null || localization.isBlank() ? "gzoltar" : localization);
    cfg.put("d4j_mode", d4jMode);
    cfg.put("d4j_image", d4jImage);
    cfg.put("ollama", ollama);
    cfg.put("fix_api", fixApi);
    cfg.put(
        "bugs_file",
        bugsFile == null ? "" : bugsFile.toAbsolutePath().normalize().toString());
    cfg.put("workdir", workdir.toAbsolutePath().normalize().toString());
    cfg.put(
        "results_json",
        resultsJson == null ? "" : resultsJson.toAbsolutePath().normalize().toString());
    cfg.put("job_count", jobs.size());
    cfg.put("model_count", models.size());
    cfg.put("planned_runs", jobs.size() * models.size());
    cfg.put("verbose_llm_trace", verboseLlmTrace);
    return cfg;
  }

  private void writeResults(
      Path out,
      List<Map<String, Object>> results,
      List<String> models,
      List<BugRef> jobs,
      Map<String, Object> runConfig)
      throws Exception {
    Map<String, Integer> suiteLlm = new LinkedHashMap<>();
    for (String k :
        List.of(
            "llm_attempts",
            "llm_successes",
            "llm_failed_exception",
            "llm_empty_response",
            "llm_truncated",
            "schedule_skips")) {
      suiteLlm.put(k, 0);
    }
    for (Map<String, Object> r : results) {
      Object statsObj = r.get("llm_stats");
      if (statsObj instanceof Map<?, ?> stats) {
        for (String k : suiteLlm.keySet()) {
          Object v = stats.get(k);
          if (v instanceof Number n) {
            suiteLlm.merge(k, n.intValue(), Integer::sum);
          }
        }
      }
    }

    StringBuilder sb = new StringBuilder();
    sb.append("{\n");
    sb.append("  \"run_config\": ");
    appendJsonValue(sb, runConfig, "  ");
    sb.append(",\n");
    sb.append("  \"jobs\": [");
    for (int i = 0; i < jobs.size(); i++) {
      if (i > 0) sb.append(", ");
      BugRef j = jobs.get(i);
      sb.append("{\"project\":\"")
          .append(escape(j.project()))
          .append("\",\"bug\":")
          .append(j.bugId())
          .append('}');
    }
    sb.append("],\n");
    sb.append("  \"models\": [");
    for (int i = 0; i < models.size(); i++) {
      if (i > 0) sb.append(", ");
      sb.append('"').append(escape(models.get(i))).append('"');
    }
    sb.append("],\n");
    sb.append("  \"llm_stats\": ");
    appendIntMap(sb, suiteLlm);
    sb.append(",\n");
    sb.append("  \"runs\": [\n");
    for (int i = 0; i < results.size(); i++) {
      Map<String, Object> r = results.get(i);
      sb.append("    {\n");
      sb.append("      \"project\": \"").append(escape(String.valueOf(r.get("project")))).append("\",\n");
      sb.append("      \"bug\": ").append(r.get("bug")).append(",\n");
      sb.append("      \"model\": \"").append(escape(String.valueOf(r.get("model")))).append("\",\n");
      sb.append("      \"localization_mode\": \"")
          .append(escape(String.valueOf(r.get("localization_mode"))))
          .append("\",\n");
      sb.append("      \"success\": ").append(r.get("success")).append(",\n");
      sb.append("      \"report\": \"").append(escape(String.valueOf(r.get("report")))).append("\",\n");
      sb.append("      \"started_at\": \"").append(r.get("started_at")).append("\",\n");
      sb.append("      \"finished_at\": \"").append(r.get("finished_at")).append("\",\n");
      sb.append("      \"llm_stats\": ");
      Object stats = r.get("llm_stats");
      if (stats instanceof Map<?, ?> sm) {
        Map<String, Integer> asInts = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : sm.entrySet()) {
          if (e.getValue() instanceof Number n) {
            asInts.put(String.valueOf(e.getKey()), n.intValue());
          }
        }
        appendIntMap(sb, asInts);
      } else {
        appendIntMap(sb, LlmAttemptStats.summarize(List.of()));
      }
      sb.append(",\n");
      sb.append("      \"llm_attempts\": ");
      appendAttempts(sb, r.get("llm_attempts"));
      sb.append('\n');
      sb.append("    }");
      if (i + 1 < results.size()) sb.append(',');
      sb.append('\n');
    }
    sb.append("  ]\n");
    sb.append("}\n");
    Files.createDirectories(out.getParent() == null ? Path.of(".") : out.getParent());
    Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
  }

  private static void appendIntMap(StringBuilder sb, Map<String, Integer> map) {
    sb.append('{');
    boolean first = true;
    for (Map.Entry<String, Integer> e : map.entrySet()) {
      if (!first) sb.append(", ");
      first = false;
      sb.append('"').append(escape(e.getKey())).append("\": ").append(e.getValue());
    }
    sb.append('}');
  }

  @SuppressWarnings("unchecked")
  private static void appendJsonValue(StringBuilder sb, Object value, String indent) {
    if (value == null) {
      sb.append("null");
      return;
    }
    if (value instanceof String s) {
      sb.append('"').append(escape(s)).append('"');
      return;
    }
    if (value instanceof Number || value instanceof Boolean) {
      sb.append(value);
      return;
    }
    if (value instanceof Map<?, ?> map) {
      sb.append("{\n");
      boolean first = true;
      for (Map.Entry<?, ?> e : map.entrySet()) {
        if (!first) sb.append(",\n");
        first = false;
        sb.append(indent).append("  \"").append(escape(String.valueOf(e.getKey()))).append("\": ");
        appendJsonValue(sb, e.getValue(), indent + "  ");
      }
      sb.append('\n').append(indent).append('}');
      return;
    }
    if (value instanceof List<?> list) {
      sb.append('[');
      for (int i = 0; i < list.size(); i++) {
        if (i > 0) sb.append(", ");
        appendJsonValue(sb, list.get(i), indent);
      }
      sb.append(']');
      return;
    }
    sb.append('"').append(escape(String.valueOf(value))).append('"');
  }

  @SuppressWarnings("unchecked")
  private static void appendAttempts(StringBuilder sb, Object attemptsObj) {
    sb.append('[');
    if (attemptsObj instanceof List<?> list) {
      for (int i = 0; i < list.size(); i++) {
        if (i > 0) sb.append(", ");
        Object item = list.get(i);
        if (item instanceof Map<?, ?> m) {
          sb.append('{');
          sb.append("\"generation\": ").append(m.get("generation")).append(", ");
          sb.append("\"phase\": \"").append(escape(String.valueOf(m.get("phase")))).append("\", ");
          sb.append("\"outcome\": \"")
              .append(escape(String.valueOf(m.get("outcome"))))
              .append("\", ");
          sb.append("\"file\": \"").append(escape(String.valueOf(m.get("file")))).append("\", ");
          sb.append("\"detail\": \"").append(escape(String.valueOf(m.get("detail")))).append('"');
          sb.append('}');
        } else if (item instanceof LlmAttemptRecord a) {
          sb.append('{');
          sb.append("\"generation\": ").append(a.generation()).append(", ");
          sb.append("\"phase\": \"").append(escape(a.phase())).append("\", ");
          sb.append("\"outcome\": \"")
              .append(escape(a.outcome().name().toLowerCase(Locale.ROOT)))
              .append("\", ");
          sb.append("\"file\": \"").append(escape(a.file())).append("\", ");
          sb.append("\"detail\": \"").append(escape(a.detail())).append('"');
          sb.append('}');
        }
      }
    }
    sb.append(']');
  }

  private static String escape(String s) {
    if (s == null) return "";
    return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "\\n");
  }

  private record RunOutcome(
      boolean success,
      String report,
      String startedAt,
      String finishedAt,
      String localizationMode,
      Map<String, Integer> llmStats,
      List<Map<String, Object>> llmAttempts) {}

  public static void main(String[] args) {
    int code = new CommandLine(new Defects4JCli()).execute(args);
    System.exit(code);
  }
}
