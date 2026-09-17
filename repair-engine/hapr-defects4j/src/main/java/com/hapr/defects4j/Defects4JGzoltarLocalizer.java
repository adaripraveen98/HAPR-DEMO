package com.hapr.defects4j;

import com.hapr.ga.GzoltarLocalizer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Spectrum-based fault localization for Defects4J checkouts via the GZoltar CLI + agent.
 *
 * <p>Defects4J subjects are Ant-built; the Maven GZoltar plugin path used by {@link
 * GzoltarLocalizer} does not apply. Instead we follow the documented Defects4J workflow: compile
 * with {@code defects4j}, list/run tests under the GZoltar agent, then build an Ochiai ranking
 * (in-process, same as the Maven path, to avoid JDK17 fl-report NPEs).
 *
 * <p>When Defects4J runs in Docker, GZoltar collection also runs inside that container so {@code
 * cp.test} paths resolve correctly.
 */
public final class Defects4JGzoltarLocalizer {
  private Defects4JGzoltarLocalizer() {}

  public record Result(
      List<String> classes,
      List<GzoltarLocalizer.ScoredEntry> topEntries,
      Path rankingFile,
      String detail) {}

  public static Result localize(
      Path checkout, Path workRoot, Defects4JRunner runner, Path mavenRepo, int topK)
      throws Exception {
    Path flWork = workRoot.resolve("gzoltar-d4j").toAbsolutePath().normalize();
    Files.createDirectories(flWork);

    System.out.println("[hapr-d4j] GZoltar: defects4j compile…");
    Defects4JRunner.Outcome compile = runner.runInCheckout(checkout, List.of("compile"));
    if (compile.exitCode() != 0) {
      return empty("compile failed: " + tail(compile.output(), 400));
    }

    String binClassesRel = unix(runner.exportProperty(checkout, "dir.bin.classes").trim());
    String binTestsRel = unix(runner.exportProperty(checkout, "dir.bin.tests").trim());
    String cpTest = runner.exportProperty(checkout, "cp.test").trim();

    List<String> relevant = List.of();
    try {
      String raw = runner.exportProperty(checkout, "classes.relevant");
      relevant =
          Arrays.stream(raw.split("[,\\s]+"))
              .map(String::trim)
              .filter(s -> !s.isEmpty())
              .toList();
    } catch (Exception e) {
      System.err.println(
          "[hapr-d4j] classes.relevant unavailable, instrumenting broadly: " + e.getMessage());
    }

    Path agentJar = GzoltarLocalizer.resolveAgentJar(mavenRepo);
    Path cliJar = GzoltarLocalizer.resolveCliJar(mavenRepo);
    Path coreJar = GzoltarLocalizer.resolveCoreJar(mavenRepo);
    Path junitJar = resolveJunitJar(mavenRepo);

    Path hostUnitTests = flWork.resolve("unit_tests.txt");
    Path hostSer = flWork.resolve("gzoltar.ser");
    Path hostDriverSrc = flWork.resolve("GzoltarJUnitDriver.java");
    Files.deleteIfExists(hostUnitTests);
    Files.deleteIfExists(hostSer);
    installDriverSource(hostDriverSrc);

    String includes = toIncludes(relevant);
    boolean docker = runner.resolveMode() == Defects4JRunner.Mode.DOCKER;
    Map<String, Path> mounts = gzoltarMounts(agentJar, cliJar, coreJar, junitJar, flWork, docker);

    if (!writeRelevantTests(runner, checkout, hostUnitTests)) {
      System.out.println("[hapr-d4j] GZoltar: listTestMethods (no tests.relevant/trigger)…");
      Defects4JRunner.Outcome list =
          runner.execInCheckout(
              checkout,
              buildListTestMethodsCmd(binTestsRel, cpTest, hostUnitTests, cliJar, docker),
              mounts);
      if (!Files.isRegularFile(hostUnitTests) || Files.size(hostUnitTests) == 0) {
        return empty(
            "unit_tests.txt empty/missing after listTestMethods. exit="
                + list.exitCode()
                + " "
                + tail(list.output(), 600));
      }
    } else {
      System.out.println(
          "[hapr-d4j] GZoltar: using Defects4J relevant/trigger tests ("
              + Files.readAllLines(hostUnitTests).size()
              + " methods)");
    }

    System.out.println(
        "[hapr-d4j] GZoltar: compile+run JUnitDriver + agent (image JDK)…");
    Defects4JRunner.Outcome run =
        runner.execInCheckout(
            checkout,
            buildCollectCoverageCmd(
                binClassesRel,
                binTestsRel,
                cpTest,
                hostUnitTests,
                hostSer,
                hostDriverSrc,
                agentJar,
                coreJar,
                cliJar,
                junitJar,
                includes,
                docker),
            mounts);
    if (!Files.isRegularFile(hostSer) || Files.size(hostSer) == 0) {
      return empty(
          "gzoltar.ser missing after JUnitDriver. exit="
              + run.exitCode()
              + " tail="
              + tail(run.output(), 800));
    }
    System.out.println(
        "[hapr-d4j] GZoltar: collected gzoltar.ser bytes=" + Files.size(hostSer));

    Path reportDir = flWork.resolve("site").toAbsolutePath().normalize();
    Files.createDirectories(reportDir);
    System.out.println("[hapr-d4j] GZoltar: faultLocalizationReport (Ochiai)…");
    Defects4JRunner.Outcome report =
        runner.execInCheckout(
            checkout,
            buildFlReportCmd(
                binClassesRel, binTestsRel, hostSer, reportDir, agentJar, cliJar, docker),
            mounts);
    Path ranking = findRankingCsv(reportDir, flWork);
    if (ranking == null) {
      // Fallback: in-process builder (may NPE / javassist on some agent spectra).
      try {
        Path hostClasses = checkout.resolve(binClassesRel).toAbsolutePath().normalize();
        Path hostTests = checkout.resolve(binTestsRel).toAbsolutePath().normalize();
        GzoltarLocalizer.generateOchiaiReport(hostClasses, hostTests, reportDir, hostSer);
        ranking = findRankingCsv(reportDir, flWork);
      } catch (Exception e) {
        return empty(
            "Ochiai report failed. cliExit="
                + report.exitCode()
                + " cliTail="
                + tail(report.output(), 400)
                + " inProcess="
                + e.getMessage());
      }
    }
    if (ranking == null) {
      return empty(
          "ochiai.ranking.csv missing. cliExit="
              + report.exitCode()
              + " tail="
              + tail(report.output(), 600));
    }

    List<GzoltarLocalizer.ScoredEntry> entries =
        GzoltarLocalizer.parseOchiaiEntries(ranking, Math.max(topK * 4, 40));
    List<String> classes = GzoltarLocalizer.parseOchiaiClasses(ranking, topK);
    String detail =
        "ok mode=d4j-cli entries="
            + entries.size()
            + " preferredClasses="
            + classes.size()
            + " includes="
            + (relevant.isEmpty() ? "*" : relevant.size() + " relevant");
    return new Result(classes, entries, ranking, detail);
  }

  private static Path findRankingCsv(Path reportDir, Path flWork) throws Exception {
    Path[] candidates =
        new Path[] {
          reportDir.resolve("sfl/txt/ochiai.ranking.csv"),
          flWork.resolve("sfl/txt/ochiai.ranking.csv"),
          reportDir.resolve("ochiai.ranking.csv")
        };
    for (Path p : candidates) {
      if (Files.isRegularFile(p)) {
        return p;
      }
    }
    if (Files.isDirectory(reportDir)) {
      try (var walk = Files.walk(reportDir, 6)) {
        return walk.filter(p -> p.getFileName().toString().equals("ochiai.ranking.csv"))
            .findFirst()
            .orElse(null);
      }
    }
    return null;
  }

  /**
   * Prefer Defects4J {@code tests.relevant} (falling back to {@code tests.trigger}) — fair SBFL
   * scope and much faster than listing every test method.
   */
  private static boolean writeRelevantTests(
      Defects4JRunner runner, Path checkout, Path hostUnitTests) throws Exception {
    String raw = null;
    for (String prop : List.of("tests.relevant", "tests.trigger")) {
      try {
        String v = runner.exportProperty(checkout, prop);
        if (v != null && !v.isBlank()) {
          raw = v;
          break;
        }
      } catch (Exception ignored) {
        // try next
      }
    }
    if (raw == null || raw.isBlank()) {
      return false;
    }
    List<String> lines = new ArrayList<>();
    for (String part : raw.split("[,\\s]+")) {
      String t = part.trim();
      if (t.isEmpty()) continue;
      // D4J uses Class::method; GZoltar / our driver use Class#method
      t = t.replace("::", "#");
      lines.add(t);
    }
    if (lines.isEmpty()) {
      return false;
    }
    Files.write(hostUnitTests, lines);
    return true;
  }

  private static Result empty(String detail) {
    return new Result(List.of(), List.of(), null, detail);
  }

  private static Map<String, Path> gzoltarMounts(
      Path agentJar, Path cliJar, Path coreJar, Path junitJar, Path flWork, boolean docker) {
    if (!docker) {
      return Map.of();
    }
    Map<String, Path> m = new LinkedHashMap<>();
    m.put("/opt/hapr/gzoltar-agent.jar", agentJar);
    m.put("/opt/hapr/gzoltar-cli.jar", cliJar);
    m.put("/opt/hapr/gzoltar-core.jar", coreJar);
    m.put("/opt/hapr/junit.jar", junitJar);
    m.put("/hapr-fl", flWork);
    return m;
  }

  static Path resolveJunitJar(Path mavenRepo) throws Exception {
    List<Path> roots = new ArrayList<>();
    if (mavenRepo != null) {
      roots.add(mavenRepo.toAbsolutePath().normalize());
    }
    String home = System.getProperty("user.home");
    if (home != null && !home.isBlank()) {
      roots.add(Path.of(home, ".m2", "repository"));
    }
    String[] candidates = {
      "junit/junit/4.13.2/junit-4.13.2.jar",
      "junit/junit/4.12/junit-4.12.jar",
      "junit/junit/4.11/junit-4.11.jar"
    };
    for (Path root : roots) {
      for (String rel : candidates) {
        Path c = root.resolve(rel);
        if (Files.isRegularFile(c)) {
          return c.toAbsolutePath().normalize();
        }
      }
    }
    throw new IllegalStateException("junit jar not found under " + roots);
  }

  private static void installDriverSource(Path dest) throws Exception {
    try (var in =
        Defects4JGzoltarLocalizer.class
            .getClassLoader()
            .getResourceAsStream("com/hapr/defects4j/GzoltarJUnitDriver.java.txt")) {
      if (in == null) {
        throw new IllegalStateException("Missing resource GzoltarJUnitDriver.java.txt");
      }
      Files.createDirectories(dest.getParent());
      Files.write(dest, in.readAllBytes());
    }
  }

  private static List<String> buildListTestMethodsCmd(
      String binTestsRel, String cpTest, Path unitTests, Path cliJar, boolean docker) {
    String outFile = docker ? "/hapr-fl/unit_tests.txt" : absUnix(unitTests);
    String cli = docker ? "/opt/hapr/gzoltar-cli.jar" : absUnix(cliJar);
    String testsArg = docker ? "/workspace/" + binTestsRel : binTestsRel;
    String cp =
        joinCp(
            docker,
            List.of(
                docker ? "/workspace/" + binTestsRel : binTestsRel,
                cpTest,
                junitJar(docker),
                cli));
    List<String> cmd = new ArrayList<>();
    cmd.add("java");
    cmd.add("-cp");
    cmd.add(cp);
    cmd.add("com.gzoltar.cli.Main");
    cmd.add("listTestMethods");
    cmd.add(testsArg);
    cmd.add("--outputFile");
    cmd.add(outFile);
    cmd.add("--includes");
    cmd.add("*");
    return cmd;
  }

  /**
   * Compile {@link GzoltarJUnitDriver} with the container/host JDK (avoids Java 17 bytecode on a
   * Java 11 Defects4J image), then run tests under the GZoltar agent.
   */
  private static List<String> buildCollectCoverageCmd(
      String binClassesRel,
      String binTestsRel,
      String cpTest,
      Path unitTestsHost,
      Path serHost,
      Path driverSrcHost,
      Path agentJar,
      Path coreJar,
      Path cliJar,
      Path junitJarHost,
      String includes,
      boolean docker) {
    String ser = docker ? "/hapr-fl/gzoltar.ser" : absUnix(serHost);
    String testsFile = docker ? "/hapr-fl/unit_tests.txt" : absUnix(unitTestsHost);
    String agent = docker ? "/opt/hapr/gzoltar-agent.jar" : absUnix(agentJar);
    String core = docker ? "/opt/hapr/gzoltar-core.jar" : absUnix(coreJar);
    String cli = docker ? "/opt/hapr/gzoltar-cli.jar" : absUnix(cliJar);
    String junit = docker ? junitJar(true) : absUnix(junitJarHost);
    String driverSrc = docker ? "/hapr-fl/GzoltarJUnitDriver.java" : absUnix(driverSrcHost);
    String driverOut =
        docker ? "/hapr-fl/driver-classes" : absUnix(serHost.getParent().resolve("driver-classes"));
    String buildLoc = docker ? "/workspace/" + binClassesRel : binClassesRel;
    String classes = docker ? "/workspace/" + binClassesRel : binClassesRel;
    String tests = docker ? "/workspace/" + binTestsRel : binTestsRel;
    // Agent runtime jar provides the internal JUnitListener used under -javaagent.
    String compileCp = joinCp(docker, List.of(junit, agent));
    String runCp = joinCp(docker, List.of(classes, tests, cpTest, junit, agent, driverOut));
    // Broader includes if relevant-list parsing yields nothing useful at runtime.
    if (includes == null || includes.isBlank()) {
      includes = "*";
    }
    // Avoid empty excludes= token (breaks agent option parsing).
    String agentArgs =
        "destfile="
            + ser
            + ",buildlocation="
            + buildLoc
            + ",includes="
            + includes
            + ",excludes=*Test*:*Tests*"
            + ",inclnolocationclasses=true,output=FILE";

    String script =
        "set -e; "
            + "rm -rf '"
            + driverOut
            + "'; mkdir -p '"
            + driverOut
            + "/com/hapr/defects4j'; "
            + "cp '"
            + driverSrc
            + "' '"
            + driverOut
            + "/com/hapr/defects4j/GzoltarJUnitDriver.java'; "
            + "javac -cp '"
            + compileCp
            + "' -d '"
            + driverOut
            + "' '"
            + driverOut
            + "/com/hapr/defects4j/GzoltarJUnitDriver.java'; "
            + "java -javaagent:'"
            + agent
            + "="
            + agentArgs
            + "' -cp '"
            + runCp
            + "' com.hapr.defects4j.GzoltarJUnitDriver '"
            + testsFile
            + "'";

    List<String> cmd = new ArrayList<>();
    cmd.add("bash");
    cmd.add("-lc");
    cmd.add(script);
    return cmd;
  }

  private static List<String> buildFlReportCmd(
      String binClassesRel,
      String binTestsRel,
      Path serHost,
      Path reportDirHost,
      Path agentJar,
      Path cliJar,
      boolean docker) {
    String buildLoc = docker ? "/workspace/" + binClassesRel : binClassesRel;
    String ser = docker ? "/hapr-fl/gzoltar.ser" : absUnix(serHost);
    String out = docker ? "/hapr-fl/site" : absUnix(reportDirHost);
    String cli = docker ? "/opt/hapr/gzoltar-cli.jar" : absUnix(cliJar);
    String agent = docker ? "/opt/hapr/gzoltar-agent.jar" : absUnix(agentJar);
    String cp =
        joinCp(
            docker,
            List.of(
                docker ? "/workspace/" + binClassesRel : binClassesRel,
                docker ? "/workspace/" + binTestsRel : binTestsRel,
                agent,
                cli));
    List<String> cmd = new ArrayList<>();
    cmd.add("java");
    cmd.add("-cp");
    cmd.add(cp);
    cmd.add("com.gzoltar.cli.Main");
    cmd.add("faultLocalizationReport");
    cmd.add("--buildLocation");
    cmd.add(buildLoc);
    cmd.add("--granularity");
    cmd.add("line");
    cmd.add("--inclPublicMethods");
    cmd.add("--inclStaticConstructors");
    cmd.add("--inclDeprecatedMethods");
    cmd.add("--dataFile");
    cmd.add(ser);
    cmd.add("--outputDirectory");
    cmd.add(out);
    cmd.add("--family");
    cmd.add("sfl");
    cmd.add("--formula");
    cmd.add("ochiai");
    cmd.add("--metric");
    cmd.add("entropy");
    cmd.add("--formatter");
    cmd.add("txt");
    return cmd;
  }

  private static String junitJar(boolean docker) {
    if (docker) {
      // Bundled fat junit+hamcrest in current Defects4J images (path José's script used is gone).
      return "/opt/defects4j/framework/projects/lib/junit-4.12-hamcrest-1.3.jar";
    }
    try {
      return absUnix(resolveJunitJar(null));
    } catch (Exception e) {
      return "";
    }
  }

  private static String toIncludes(List<String> relevant) {
    if (relevant == null || relevant.isEmpty()) {
      return "*";
    }
    StringBuilder sb = new StringBuilder();
    for (String c : relevant) {
      if (c == null || c.isBlank()) continue;
      String fq = c.trim();
      // Skip obvious test types if they ever appear in relevant lists.
      if (fq.endsWith("Test") || fq.endsWith("Tests")) continue;
      sb.append(fq).append(':').append(fq).append("$*:");
    }
    return sb.isEmpty() ? "*" : sb.toString();
  }

  private static String joinCp(boolean docker, List<String> parts) {
    // In Docker, defects4j export uses ':'. On a Windows host LOCAL install, export uses ';'.
    String sep = docker || !isWindows() ? ":" : ";";
    return parts.stream()
        .filter(s -> s != null && !s.isBlank())
        .collect(Collectors.joining(sep));
  }

  private static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
  }

  private static String unix(String rel) {
    return rel.replace('\\', '/').replaceFirst("^\\./", "");
  }

  private static String absUnix(Path p) {
    return p.toAbsolutePath().normalize().toString().replace('\\', '/');
  }

  private static String tail(String s, int n) {
    if (s == null) return "";
    return s.length() <= n ? s : s.substring(s.length() - n);
  }

  /** Formats top Ochiai rows for canary evidence logs. */
  public static String formatTopScores(List<GzoltarLocalizer.ScoredEntry> entries, int n) {
    if (entries == null || entries.isEmpty()) {
      return "(no Ochiai entries)";
    }
    StringBuilder sb = new StringBuilder();
    int i = 0;
    for (GzoltarLocalizer.ScoredEntry e : entries) {
      if (i >= n) break;
      sb.append(String.format(Locale.ROOT, "  %.6f  %s%n", e.suspiciousness(), e.name()));
      i++;
    }
    return sb.toString();
  }
}
