package com.hapr.ga;

import com.hapr.ast.MutationApplier;
import com.hapr.fitness.CommandRunner;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs GZoltar (Maven plugin) on a project copy and returns top suspicious classes from the Ochiai
 * ranking. For JUnit Jupiter subjects, installs a Jupiter {@code Extension} that drives GZoltar's
 * Collector (stock GZoltar only ships a JUnit4 {@code RunListener}). Falls back to an
 * empty list on failure so callers can keep heuristic {@link FaultLocalizer} hints.
 */
public final class GzoltarLocalizer {
  public static final String GZOLTAR_VERSION = "1.7.2";
  private static final String JUPITER_EXTENSION_FQCN = "com.hapr.gzoltar.GzoltarJupiterExtension";
  private static final String JUPITER_EXTENSION_RESOURCE =
      "com/hapr/ga/gzoltar/GzoltarJupiterExtension.java.txt";

  private GzoltarLocalizer() {}

  public record ScoredEntry(String name, double suspiciousness) {}

  public record Ranking(List<String> classes, Path rankingFile, String detail) {
    public Ranking {
      classes = classes == null ? List.of() : List.copyOf(classes);
    }
  }

  /** Resolves GZoltar agent (runtime) and CLI (jar-with-dependencies) jars from a Maven repo. */
  public static Path resolveAgentJar(Path mavenRepo) throws Exception {
    return resolveArtifact(
        mavenRepo,
        "com/gzoltar/com.gzoltar.agent",
        GZOLTAR_VERSION,
        "com.gzoltar.agent-" + GZOLTAR_VERSION + "-runtime.jar");
  }

  public static Path resolveCliJar(Path mavenRepo) throws Exception {
    return resolveArtifact(
        mavenRepo,
        "com/gzoltar/com.gzoltar.cli",
        GZOLTAR_VERSION,
        "com.gzoltar.cli-" + GZOLTAR_VERSION + "-jar-with-dependencies.jar");
  }

  public static Path resolveCoreJar(Path mavenRepo) throws Exception {
    return resolveArtifact(
        mavenRepo,
        "com/gzoltar/com.gzoltar.core",
        GZOLTAR_VERSION,
        "com.gzoltar.core-" + GZOLTAR_VERSION + ".jar");
  }

  private static Path resolveArtifact(
      Path mavenRepo, String groupPath, String version, String fileName) throws Exception {
    List<Path> roots = new ArrayList<>();
    if (mavenRepo != null) {
      roots.add(mavenRepo.toAbsolutePath().normalize());
    }
    String home = System.getProperty("user.home");
    if (home != null && !home.isBlank()) {
      roots.add(Path.of(home, ".m2", "repository"));
    }
    String env = System.getenv("M2_REPO");
    if (env != null && !env.isBlank()) {
      roots.add(Path.of(env));
    }
    for (Path root : roots) {
      Path candidate = root.resolve(groupPath).resolve(version).resolve(fileName);
      if (Files.isRegularFile(candidate)) {
        return candidate.toAbsolutePath().normalize();
      }
    }
    throw new IllegalStateException(
        "GZoltar jar not found: "
            + fileName
            + " under "
            + roots
            + " (run mvn dependency:resolve -pl hapr-ga)");
  }

  public static Ranking localize(
      Path projectRoot,
      Path workRoot,
      Path mavenRepo,
      CommandRunner runner,
      boolean dockerStyleRepo,
      int topK)
      throws Exception {
    Path work = workRoot.resolve("gzoltar").toAbsolutePath().normalize();
    if (Files.exists(work)) {
      deleteRecursive(work);
    }
    MutationApplier.copyProject(projectRoot, work);
    Path pom = work.resolve("pom.xml");
    boolean jupiter = usesJUnitJupiter(pom);
    if (jupiter) {
      installJupiterBridge(work);
    }
    injectGzoltarProfile(pom, jupiter, mavenRepo.toAbsolutePath().normalize(), dockerStyleRepo);

    String repoPath =
        dockerStyleRepo ? "/maven-repo" : mavenRepo.toAbsolutePath().toString();
    CommandRunner.Outcome outcome = runGzoltar(work, repoPath, runner, dockerStyleRepo, true);
    Path ranking = work.resolve("target/site/gzoltar/sfl/txt/ochiai.ranking.csv");
    Path ser = work.resolve("target/gzoltar.ser");
    if (!Files.isRegularFile(ranking) && Files.isRegularFile(ser) && Files.size(ser) > 0) {
      Exception last = null;
      for (int attempt = 1; attempt <= 2 && !Files.isRegularFile(ranking); attempt++) {
        try {
          generateOchiaiReport(work, ser);
        } catch (Exception e) {
          last = e;
          System.err.println(
              "[hapr] in-process Ochiai report attempt " + attempt + " failed: " + e);
        }
      }
      if (!Files.isRegularFile(ranking) && last != null) {
        outcome =
            new CommandRunner.Outcome(
                outcome.exitCode(),
                outcome.output()
                    + "\n[hapr] in-process Ochiai report failed: "
                    + last.getMessage());
      }
    }
    if (!Files.isRegularFile(ranking)) {
      outcome = runGzoltar(work, repoPath, runner, dockerStyleRepo, true);
      if (!Files.isRegularFile(ranking) && Files.isRegularFile(ser) && Files.size(ser) > 0) {
        try {
          generateOchiaiReport(work, ser);
        } catch (Exception ignored) {
          // fall through to missing ranking
        }
      }
    }

    if (!Files.isRegularFile(ranking)) {
      return new Ranking(
          List.of(),
          ranking,
          "GZoltar ranking missing"
              + (jupiter ? " (Jupiter bridge installed)" : "")
              + ". exit="
              + outcome.exitCode()
              + " tail="
              + tail(outcome.output(), 800));
    }
    List<String> classes = parseOchiaiClasses(ranking, topK);
    String mode = jupiter ? "junit5-bridge" : "junit4-listener";
    return new Ranking(classes, ranking, "ok mode=" + mode + " classes=" + classes.size());
  }

  static boolean usesJUnitJupiter(Path pom) throws Exception {
    if (!Files.isRegularFile(pom)) {
      return false;
    }
    String xml = Files.readString(pom, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    return xml.contains("junit-jupiter")
        || xml.contains("junit.jupiter")
        || xml.contains("artifactid>jupiter");
  }

  static void installJupiterBridge(Path work) throws Exception {
    Path javaFile =
        work.resolve("src/test/java/com/hapr/gzoltar/GzoltarJupiterExtension.java");
    Files.createDirectories(javaFile.getParent());
    try (InputStream in =
        GzoltarLocalizer.class.getClassLoader().getResourceAsStream(JUPITER_EXTENSION_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("Missing resource " + JUPITER_EXTENSION_RESOURCE);
      }
      Files.writeString(javaFile, new String(in.readAllBytes(), StandardCharsets.UTF_8));
    }
    Path svc =
        work.resolve(
            "src/test/resources/META-INF/services/org.junit.jupiter.api.extension.Extension");
    Files.createDirectories(svc.getParent());
    Files.writeString(svc, JUPITER_EXTENSION_FQCN + "\n", StandardCharsets.UTF_8);
    Path props = work.resolve("src/test/resources/junit-platform.properties");
    Files.writeString(
        props,
        "junit.jupiter.extensions.autodetection.enabled=true\n",
        StandardCharsets.UTF_8);
  }

  private static CommandRunner.Outcome runGzoltar(
      Path work,
      String repoPath,
      CommandRunner runner,
      boolean dockerStyleRepo,
      boolean withExplicitPrepare)
      throws Exception {
    Path tmp = work.resolve("target/hapr-tmp").toAbsolutePath().normalize();
    Files.createDirectories(tmp);
    // Keep Surefire temp on the same drive as the Maven repo — otherwise Windows forks drop
    // -javaagent when C: temp and D: dependencies differ ("other has different root").
    Map<String, String> env =
        Map.of(
            "TMP", tmp.toString(),
            "TEMP", tmp.toString(),
            "TMPDIR", tmp.toString());

    List<String> cmd = new ArrayList<>();
    cmd.add(resolveMaven(dockerStyleRepo));
    cmd.add("-q");
    cmd.add("-Phapr-gzoltar");
    if (withExplicitPrepare) {
      cmd.add("com.gzoltar:com.gzoltar.maven:" + GZOLTAR_VERSION + ":prepare-agent");
    }
    cmd.add("-DskipTests=false");
    cmd.add("-Dmaven.test.failure.ignore=true");
    cmd.add("-Dmaven.test.error.ignore=true");
    cmd.add("-Djava.io.tmpdir=" + tmp);
    // Collect spectrum via surefire+agent. Ochiai CSV is written in-process afterwards
    // (Maven fl-report NPEs on JDK17 ClasspathUtils).
    cmd.add("test");
    cmd.add("-Dmaven.repo.local=" + repoPath);
    cmd.add("--batch-mode");
    return runner.run(work, cmd, env);
  }

  /** Builds Ochiai ranking from {@code gzoltar.ser} without the Maven fl-report mojo (JDK17 NPE). */
  public static void generateOchiaiReport(Path work, Path serFile) throws Exception {
    generateOchiaiReport(
        work.resolve("target/classes"),
        work.resolve("target/test-classes"),
        work.resolve("target/site/gzoltar"),
        serFile);
  }

  /**
   * Builds Ochiai ranking for an arbitrary classes directory (Defects4J Ant layout uses {@code
   * dir.bin.classes}, not necessarily {@code target/classes}).
   */
  public static void generateOchiaiReport(
      Path classesDir, Path testClassesDir, Path outputDir, Path serFile) throws Exception {
    Path classes = classesDir.toAbsolutePath().normalize();
    Path out = outputDir.toAbsolutePath().normalize();
    Files.createDirectories(out);
    javassist.ClassPool cp = javassist.ClassPool.getDefault();
    if (Files.isDirectory(classes)) {
      cp.appendClassPath(classes.toString());
    }
    if (testClassesDir != null && Files.isDirectory(testClassesDir)) {
      cp.appendClassPath(testClassesDir.toAbsolutePath().normalize().toString());
    }
    com.gzoltar.core.AgentConfigs configs = new com.gzoltar.core.AgentConfigs();
    configs.setBuildLocation(classes.toString());
    configs.setDestfile(serFile.toAbsolutePath().normalize().toString());
    com.gzoltar.report.fl.FaultLocalizationReportBuilder.build(
        classes.toString(), configs, out.toFile(), serFile.toFile(), null);
  }

  /** Parses Ochiai CSV rows as {@code name;suspiciousness_value} (scores in {@code [0,1]}). */
  public static List<ScoredEntry> parseOchiaiEntries(Path rankingCsv, int topK) throws Exception {
    List<ScoredEntry> out = new ArrayList<>();
    List<String> lines = Files.readAllLines(rankingCsv, StandardCharsets.UTF_8);
    for (String line : lines) {
      if (line == null || line.isBlank()) continue;
      String trimmed = line.trim();
      if (trimmed.toLowerCase(Locale.ROOT).startsWith("name")) continue;
      int sep = Math.max(trimmed.lastIndexOf(';'), trimmed.lastIndexOf(','));
      if (sep <= 0) continue;
      String name = trimmed.substring(0, sep).trim();
      String scoreRaw = trimmed.substring(sep + 1).trim();
      double score;
      try {
        score = Double.parseDouble(scoreRaw);
      } catch (NumberFormatException e) {
        continue;
      }
      if (!name.isBlank()) {
        out.add(new ScoredEntry(name, score));
      }
      if (out.size() >= Math.max(1, topK)) {
        break;
      }
    }
    return List.copyOf(out);
  }

  public static List<String> parseOchiaiClasses(Path rankingCsv, int topK) throws Exception {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    for (ScoredEntry e : parseOchiaiEntries(rankingCsv, Math.max(topK * 8, 64))) {
      String name = e.name();
      // GZoltar txt often emits pkg$Class#method:line (and pkg.Outer$Inner#...).
      int hash = name.indexOf('#');
      int colon = name.indexOf(':');
      int cut = name.length();
      if (hash >= 0) cut = Math.min(cut, hash);
      if (colon >= 0) cut = Math.min(cut, colon);
      String fqcn = name.substring(0, cut).replace('$', '.');
      while (fqcn.endsWith(".")) {
        fqcn = fqcn.substring(0, fqcn.length() - 1);
      }
      if (!fqcn.isBlank()) {
        out.add(fqcn);
      }
      if (out.size() >= Math.max(1, topK)) {
        break;
      }
    }
    return List.copyOf(out);
  }

  /** Prefer {@link #injectGzoltarProfile(Path, boolean, Path, boolean)}. */
  @Deprecated
  static void injectGzoltarProfile(Path pom) throws Exception {
    injectGzoltarProfile(pom, usesJUnitJupiter(pom), Path.of("."), false);
  }

  static void injectGzoltarProfile(Path pom, boolean jupiter) throws Exception {
    injectGzoltarProfile(pom, jupiter, Path.of("."), false);
  }

  static void injectGzoltarProfile(
      Path pom, boolean jupiter, Path mavenRepo, boolean dockerStyleRepo) throws Exception {
    if (!Files.isRegularFile(pom)) {
      throw new IllegalStateException("pom.xml not found: " + pom);
    }
    String xml = Files.readString(pom, StandardCharsets.UTF_8);
    if (xml.contains("hapr-gzoltar")) {
      return;
    }
    String surefireListener =
        jupiter
            ? """
                                  <!-- JUnit5: GzoltarJupiterExtension via ServiceLoader autodetection -->
                      """
            : """
                                  <properties>
                                    <property>
                                      <name>listener</name>
                                      <value>com.gzoltar.core.listeners.JUnitListener</value>
                                    </property>
                                  </properties>
                      """;
    String deps =
        jupiter
            ? """
                  <dependencies>
                    <dependency>
                      <groupId>com.gzoltar</groupId>
                      <artifactId>com.gzoltar.agent</artifactId>
                      <version>%s</version>
                      <classifier>runtime</classifier>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>
              """
                .formatted(GZOLTAR_VERSION)
            : """
                  <dependencies>
                    <dependency>
                      <groupId>com.gzoltar</groupId>
                      <artifactId>com.gzoltar.core</artifactId>
                      <version>%s</version>
                      <scope>test</scope>
                    </dependency>
                    <dependency>
                      <groupId>com.gzoltar</groupId>
                      <artifactId>com.gzoltar.agent</artifactId>
                      <version>%s</version>
                      <classifier>runtime</classifier>
                      <scope>test</scope>
                    </dependency>
                  </dependencies>
              """
                .formatted(GZOLTAR_VERSION, GZOLTAR_VERSION);

    String repoRoot =
        dockerStyleRepo ? "/maven-repo" : mavenRepo.toAbsolutePath().toString().replace('\\', '/');
    String agentJar =
        repoRoot
            + "/com/gzoltar/com.gzoltar.agent/"
            + GZOLTAR_VERSION
            + "/com.gzoltar.agent-"
            + GZOLTAR_VERSION
            + "-runtime.jar";
    // Resolve dest/build paths with forward slashes. Backslash+\t in "...\target\..." becomes a
    // TAB inside -javaagent options on Windows and silently breaks the agent.
    Path projectDir = pom.getParent() == null ? Path.of(".") : pom.getParent();
    Path classesDir = projectDir.resolve("target/classes").toAbsolutePath().normalize();
    // SourceLocationMatcher uses codeSource.getLocation().getPath().startsWith(buildLocation).
    // On Windows that path looks like "/D:/..." — File.getCanonicalPath() does NOT match.
    String buildLoc = classesDir.toUri().getPath().replace(" ", "%20");
    String destFile =
        projectDir.resolve("target/gzoltar.ser").toAbsolutePath().normalize().toString()
            .replace('\\', '/');
    String tmpDir =
        projectDir.resolve("target/hapr-tmp").toAbsolutePath().normalize().toString()
            .replace('\\', '/');
    String agentArg =
        "-javaagent:"
            + agentJar
            + "=destfile="
            + destFile
            + ",buildlocation="
            + buildLoc
            // Windows: SourceLocationMatcher compares File canonical paths to URL getPath()
            // (/D:/...), which never matches. inclnolocationclasses=true skips that check;
            // includes= keeps instrumentation scoped; excludes= drops the Jupiter bridge.
            + ",includes=com.hapr.*,excludes=com.hapr.gzoltar.*:*Test*:*Tests*,inclnolocationclasses=true,output=FILE";

    String profile =
        """
            <profiles>
              <profile>
                <id>hapr-gzoltar</id>
                %s
                <build>
                  <plugins>
                    <plugin>
                      <groupId>com.gzoltar</groupId>
                      <artifactId>com.gzoltar.maven</artifactId>
                      <version>%s</version>
                      <executions>
                        <execution>
                          <id>hapr-gzoltar-prepare</id>
                          <goals><goal>prepare-agent</goal></goals>
                        </execution>
                      </executions>
                      <configuration>
                        <granularity>line</granularity>
                        <includePublicMethods>true</includePublicMethods>
                        <includeStaticConstructors>true</includeStaticConstructors>
                        <includeDeprecatedMethods>true</includeDeprecatedMethods>
                      </configuration>
                    </plugin>
                    <plugin>
                      <groupId>org.apache.maven.plugins</groupId>
                      <artifactId>maven-surefire-plugin</artifactId>
                      <version>3.2.5</version>
                      <configuration>
                        <testFailureIgnore>true</testFailureIgnore>
                        <argLine>-Djdk.net.URLClassPath.disableClassPathURLCheck=true -Djava.io.tmpdir=%s %s</argLine>
                        <systemPropertyVariables>
                          <junit.jupiter.extensions.autodetection.enabled>true</junit.jupiter.extensions.autodetection.enabled>
                        </systemPropertyVariables>
                        %s
                      </configuration>
                    </plugin>
                  </plugins>
                </build>
              </profile>
            </profiles>
            """
            .formatted(deps, GZOLTAR_VERSION, tmpDir, agentArg, surefireListener);

    String updated;
    String insertion = profile + "\n</project>";
    int idx = xml.lastIndexOf("</project>");
    if (idx >= 0) {
      updated = xml.substring(0, idx) + insertion;
    } else {
      updated = xml + "\n" + profile;
    }
    Files.writeString(pom, updated, StandardCharsets.UTF_8);
  }

  private static String resolveMaven(boolean dockerStyleRepo) {
    if (dockerStyleRepo) {
      return "mvn";
    }
    String override = System.getenv("HAPR_MVN");
    if (override != null && !override.isBlank()) {
      return override;
    }
    return "mvn";
  }

  private static String tail(String s, int n) {
    if (s == null) return "";
    return s.length() <= n ? s : s.substring(s.length() - n);
  }

  private static void deleteRecursive(Path root) throws Exception {
    if (!Files.exists(root)) return;
    try (var walk = Files.walk(root)) {
      walk.sorted((a, b) -> b.compareTo(a))
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (Exception ignored) {
                  // best-effort cleanup
                }
              });
    }
  }
}
