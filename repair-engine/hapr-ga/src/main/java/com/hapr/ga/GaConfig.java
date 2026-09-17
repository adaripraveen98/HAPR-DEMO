package com.hapr.ga;

import java.nio.file.Path;
import java.util.List;

public final class GaConfig {
  public enum SandboxMode {
    LOCAL,
    DOCKER
  }

  private final Path projectRoot;
  private final Path workRoot;
  private final Path mavenRepo;
  private final int populationSize;
  private final int maxGenerations;
  private final int tournamentSize;
  private final long seed;
  /** 0=off, &gt;0=fixed, &lt;0=adaptive */
  private final double llmProbabilityOverride;
  private final String fixApiBase;
  private final String ollamaBase;
  private final String llmModel;
  private final SandboxMode sandboxMode;
  private final boolean enableLlm;
  private final String sourceRoot;
  private final List<String> preferredClasses;
  /** gzoltar | oracle (debug) | heuristic | off */
  private final String localizationMode;

  public GaConfig(
      Path projectRoot,
      Path workRoot,
      Path mavenRepo,
      int populationSize,
      int maxGenerations,
      int tournamentSize,
      long seed,
      double llmProbabilityOverride,
      String fixApiBase,
      String ollamaBase,
      String llmModel,
      SandboxMode sandboxMode,
      String sourceRoot,
      List<String> preferredClasses,
      String localizationMode) {
    this.projectRoot = projectRoot;
    this.workRoot = workRoot;
    this.mavenRepo = mavenRepo;
    this.populationSize = populationSize;
    this.maxGenerations = maxGenerations;
    this.tournamentSize = tournamentSize;
    this.seed = seed;
    this.llmProbabilityOverride = llmProbabilityOverride;
    this.fixApiBase = fixApiBase == null ? "http://localhost:8080" : fixApiBase;
    this.ollamaBase = ollamaBase == null ? "http://localhost:11434" : ollamaBase;
    this.llmModel = llmModel == null ? "hapr-repair-model" : llmModel;
    this.sandboxMode = sandboxMode == null ? SandboxMode.LOCAL : sandboxMode;
    this.enableLlm = Double.compare(llmProbabilityOverride, 0.0) != 0;
    this.sourceRoot =
        sourceRoot == null || sourceRoot.isBlank() ? "src/main/java" : sourceRoot.replace('\\', '/');
    this.preferredClasses =
        preferredClasses == null ? List.of() : List.copyOf(preferredClasses);
    this.localizationMode =
        localizationMode == null || localizationMode.isBlank()
            ? "gzoltar"
            : localizationMode.trim().toLowerCase();
  }

  public GaConfig(
      Path projectRoot,
      Path workRoot,
      Path mavenRepo,
      int populationSize,
      int maxGenerations,
      int tournamentSize,
      long seed,
      double llmProbabilityOverride,
      String fixApiBase,
      String ollamaBase,
      String llmModel,
      SandboxMode sandboxMode,
      String sourceRoot,
      List<String> preferredClasses) {
    this(
        projectRoot,
        workRoot,
        mavenRepo,
        populationSize,
        maxGenerations,
        tournamentSize,
        seed,
        llmProbabilityOverride,
        fixApiBase,
        ollamaBase,
        llmModel,
        sandboxMode,
        sourceRoot,
        preferredClasses,
        "gzoltar");
  }

  public GaConfig(
      Path projectRoot,
      Path workRoot,
      Path mavenRepo,
      int populationSize,
      int maxGenerations,
      int tournamentSize,
      long seed,
      double llmProbabilityOverride,
      String fixApiBase,
      String ollamaBase,
      String llmModel,
      SandboxMode sandboxMode,
      String sourceRoot) {
    this(
        projectRoot,
        workRoot,
        mavenRepo,
        populationSize,
        maxGenerations,
        tournamentSize,
        seed,
        llmProbabilityOverride,
        fixApiBase,
        ollamaBase,
        llmModel,
        sandboxMode,
        sourceRoot,
        List.of());
  }

  public GaConfig(
      Path projectRoot,
      Path workRoot,
      Path mavenRepo,
      int populationSize,
      int maxGenerations,
      int tournamentSize,
      long seed,
      double llmProbabilityOverride,
      String fixApiBase,
      String ollamaBase,
      String llmModel,
      SandboxMode sandboxMode) {
    this(
        projectRoot,
        workRoot,
        mavenRepo,
        populationSize,
        maxGenerations,
        tournamentSize,
        seed,
        llmProbabilityOverride,
        fixApiBase,
        ollamaBase,
        llmModel,
        sandboxMode,
        "src/main/java",
        List.of());
  }

  public static GaConfig defaults(Path projectRoot, Path workRoot, Path mavenRepo) {
    return new GaConfig(
        projectRoot,
        workRoot,
        mavenRepo,
        40,
        10,
        3,
        42L,
        0.0,
        "http://localhost:8080",
        "http://localhost:11434",
        "hapr-repair-model",
        SandboxMode.LOCAL,
        "src/main/java",
        List.of());
  }

  public GaConfig withPreferredClasses(List<String> classes) {
    return new GaConfig(
        projectRoot,
        workRoot,
        mavenRepo,
        populationSize,
        maxGenerations,
        tournamentSize,
        seed,
        llmProbabilityOverride,
        fixApiBase,
        ollamaBase,
        llmModel,
        sandboxMode,
        sourceRoot,
        classes,
        localizationMode);
  }

  public GaConfig withLocalizationMode(String mode) {
    return new GaConfig(
        projectRoot,
        workRoot,
        mavenRepo,
        populationSize,
        maxGenerations,
        tournamentSize,
        seed,
        llmProbabilityOverride,
        fixApiBase,
        ollamaBase,
        llmModel,
        sandboxMode,
        sourceRoot,
        preferredClasses,
        mode);
  }

  public Path projectRoot() {
    return projectRoot;
  }

  public Path workRoot() {
    return workRoot;
  }

  public Path mavenRepo() {
    return mavenRepo;
  }

  public int populationSize() {
    return populationSize;
  }

  public int maxGenerations() {
    return maxGenerations;
  }

  public int tournamentSize() {
    return tournamentSize;
  }

  public long seed() {
    return seed;
  }

  public double llmProbabilityOverride() {
    return llmProbabilityOverride;
  }

  public String fixApiBase() {
    return fixApiBase;
  }

  public String ollamaBase() {
    return ollamaBase;
  }

  public String llmModel() {
    return llmModel;
  }

  public SandboxMode sandboxMode() {
    return sandboxMode;
  }

  public boolean enableLlm() {
    return enableLlm;
  }

  public String sourceRoot() {
    return sourceRoot;
  }

  public List<String> preferredClasses() {
    return preferredClasses;
  }

  public String localizationMode() {
    return localizationMode;
  }
}
