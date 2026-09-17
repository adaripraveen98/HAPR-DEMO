package com.hapr.fitness;

import com.hapr.ast.Mutation;
import com.hapr.ast.MutationApplier;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class MavenTestFitnessEvaluator {
  private final Path originalProject;
  private final Path workRoot;
  private final Path mavenRepo;
  private final BaselineTestProfile baseline;
  private final CommandRunner runner;
  private final boolean dockerStyleRepo;
  private final String sourceRoot;

  public MavenTestFitnessEvaluator(
      Path originalProject,
      Path workRoot,
      Path mavenRepo,
      BaselineTestProfile baseline,
      CommandRunner runner,
      boolean dockerStyleRepo,
      String sourceRoot) {
    this.originalProject = originalProject.toAbsolutePath().normalize();
    this.workRoot = workRoot.toAbsolutePath().normalize();
    this.mavenRepo = mavenRepo.toAbsolutePath().normalize();
    this.baseline = baseline;
    this.runner = runner == null ? new LocalCommandRunner() : runner;
    this.dockerStyleRepo = dockerStyleRepo;
    this.sourceRoot =
        sourceRoot == null || sourceRoot.isBlank() ? "src/main/java" : sourceRoot.replace('\\', '/');
  }

  public MavenTestFitnessEvaluator(
      Path originalProject,
      Path workRoot,
      Path mavenRepo,
      BaselineTestProfile baseline,
      CommandRunner runner,
      boolean dockerStyleRepo) {
    this(originalProject, workRoot, mavenRepo, baseline, runner, dockerStyleRepo, "src/main/java");
  }

  public MavenTestFitnessEvaluator(
      Path originalProject, Path workRoot, Path mavenRepo, BaselineTestProfile baseline) {
    this(originalProject, workRoot, mavenRepo, baseline, new LocalCommandRunner(), false);
  }

  public BaselineTestProfile baseline() {
    return baseline;
  }

  public static BaselineTestProfile captureBaseline(
      Path project,
      Path workRoot,
      Path mavenRepo,
      CommandRunner runner,
      boolean dockerStyleRepo,
      String sourceRoot)
      throws Exception {
    Path work = workRoot.resolve("baseline");
    MutationApplier.copyProject(project, work);
    MavenTestFitnessEvaluator tmp =
        new MavenTestFitnessEvaluator(
            project,
            workRoot,
            mavenRepo,
            new BaselineTestProfile(Set.of(), Set.of()),
            runner,
            dockerStyleRepo,
            sourceRoot);
    CommandRunner.Outcome compile = tmp.runMaven(work, List.of("-q", "-DskipTests", "compile"));
    if (compile.exitCode() != 0) {
      throw new IllegalStateException("Baseline project does not compile:\n" + compile.output());
    }
    CommandRunner.Outcome test = tmp.runMaven(work, List.of("-q", "test"));
    SurefireReportParser.SuiteResult suite = SurefireReportParser.parse(work);
    if (suite.total() == 0) {
      throw new IllegalStateException(
          "No Surefire results for baseline. Maven output:\n" + test.output());
    }
    return new BaselineTestProfile(suite.failing, suite.passing);
  }

  public static BaselineTestProfile captureBaseline(
      Path project, Path workRoot, Path mavenRepo, CommandRunner runner, boolean dockerStyleRepo)
      throws Exception {
    return captureBaseline(project, workRoot, mavenRepo, runner, dockerStyleRepo, "src/main/java");
  }

  public static BaselineTestProfile captureBaseline(Path project, Path workRoot, Path mavenRepo)
      throws Exception {
    return captureBaseline(project, workRoot, mavenRepo, new LocalCommandRunner(), false);
  }

  public FitnessResult evaluate(List<Mutation> mutations, String workName) throws Exception {
    Path work = workRoot.resolve(workName);
    MutationApplier.applyAll(originalProject, work, mutations, sourceRoot);

    CommandRunner.Outcome compile = runMaven(work, List.of("-q", "-DskipTests", "compile"));
    if (compile.exitCode() != 0) {
      return FitnessResult.compileFail("COMPILE_FAIL");
    }

    runMaven(work, List.of("-q", "test"));
    SurefireReportParser.SuiteResult suite = SurefireReportParser.parse(work);
    if (suite.total() == 0) {
      return FitnessResult.compileFail("NO_TEST_RESULTS");
    }

    Set<String> stillFailing = new LinkedHashSet<>();
    for (String f0 : baseline.failing()) {
      if (suite.failing.contains(f0)) {
        stillFailing.add(f0);
      }
    }

    Set<String> regressions = new LinkedHashSet<>();
    for (String wasPassing : baseline.passing()) {
      if (suite.failing.contains(wasPassing)) {
        regressions.add(wasPassing);
      }
    }

    boolean fixedAllOriginal = stillFailing.isEmpty();
    boolean noRegressions = regressions.isEmpty();
    boolean allPass = suite.failing.isEmpty();
    boolean isRepair = fixedAllOriginal && noRegressions && allPass;

    double score = suite.total() == 0 ? 0.0 : (double) suite.passing.size() / suite.total();
    String msg =
        isRepair
            ? "REPAIR"
            : (!noRegressions
                ? "REGRESSION"
                : (!fixedAllOriginal ? "ORIGINAL_STILL_FAILING" : "PARTIAL"));

    return new FitnessResult(
        score,
        true,
        isRepair,
        suite.passing.size(),
        suite.total(),
        suite.failing,
        regressions,
        msg);
  }

  private CommandRunner.Outcome runMaven(Path projectDir, List<String> goals) throws Exception {
    List<String> cmd = new ArrayList<>();
    if (dockerStyleRepo) {
      cmd.add("mvn");
    } else {
      cmd.add(resolveMavenCommand());
    }
    cmd.addAll(goals);
    String repoPath =
        dockerStyleRepo ? "/maven-repo" : mavenRepo.toAbsolutePath().toString();
    cmd.add("-Dmaven.repo.local=" + repoPath);
    cmd.add("--batch-mode");
    return runner.run(projectDir, cmd);
  }

  private static String resolveMavenCommand() {
    String override = System.getenv("HAPR_MVN");
    if (override != null && !override.isBlank()) {
      return override;
    }
    String mavenHome = System.getenv("MAVEN_HOME");
    if (mavenHome == null || mavenHome.isBlank()) {
      mavenHome = System.getenv("M2_HOME");
    }
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    boolean win = os.contains("win");
    String exe = win ? "mvn.cmd" : "mvn";
    if (mavenHome != null && !mavenHome.isBlank()) {
      Path candidate = Path.of(mavenHome, "bin", exe);
      if (Files.isRegularFile(candidate)) {
        return candidate.toAbsolutePath().toString();
      }
    }
    String path = System.getenv("PATH");
    if (path != null) {
      for (String dir : path.split(Pattern.quote(File.pathSeparator))) {
        Path candidate = Path.of(dir, exe);
        if (Files.isRegularFile(candidate)) {
          return candidate.toAbsolutePath().toString();
        }
      }
    }
    Path local =
        Path.of("D:/drive/project-buddy-docs-main/tools/apache-maven-3.9.6/bin").resolve(exe);
    if (Files.isRegularFile(local)) {
      return local.toAbsolutePath().toString();
    }
    return exe;
  }
}
