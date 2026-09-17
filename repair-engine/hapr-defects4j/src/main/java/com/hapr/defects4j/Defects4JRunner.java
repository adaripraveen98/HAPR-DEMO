package com.hapr.defects4j;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Invokes the Defects4J CLI either on the host PATH or via a Docker image.
 */
public final class Defects4JRunner {
  public enum Mode {
    AUTO,
    LOCAL,
    DOCKER
  }

  private final Mode mode;
  private final String dockerImage;
  private final long timeoutMinutes;

  public Defects4JRunner(Mode mode, String dockerImage) {
    this.mode = mode == null ? Mode.AUTO : mode;
    this.dockerImage =
        dockerImage == null || dockerImage.isBlank() ? "hapr-defects4j:latest" : dockerImage;
    this.timeoutMinutes = 30;
  }

  public Defects4JRunner() {
    this(Mode.AUTO, "hapr-defects4j:latest");
  }

  public record Outcome(int exitCode, String output) {}

  public Outcome run(Path workDir, List<String> defects4jArgs) throws Exception {
    Mode resolved = resolveMode();
    if (resolved == Mode.DOCKER) {
      return runDocker(workDir, defects4jArgs);
    }
    return runLocal(workDir, defects4jArgs);
  }

  public Mode resolveMode() {
    if (mode == Mode.LOCAL) return Mode.LOCAL;
    if (mode == Mode.DOCKER) return Mode.DOCKER;
    if (localBinary() != null) return Mode.LOCAL;
    return Mode.DOCKER;
  }

  private Outcome runLocal(Path workDir, List<String> args) throws Exception {
    String bin = localBinary();
    if (bin == null) {
      throw new IllegalStateException(
          "defects4j not found on PATH; install Defects4J or use --d4j-mode DOCKER");
    }
    List<String> cmd = new ArrayList<>();
    cmd.add(bin);
    cmd.addAll(args);
    return exec(workDir, cmd);
  }

  private Outcome runDocker(Path workDir, List<String> args) throws Exception {
    Files.createDirectories(workDir);
    List<String> cmd = new ArrayList<>();
    cmd.add(dockerBinary());
    cmd.add("run");
    cmd.add("--rm");
    cmd.addAll(dockerUserArgs());
    cmd.add("-v");
    cmd.add(workDir.toAbsolutePath() + ":/workspace");
    cmd.add("-w");
    cmd.add("/workspace");
    cmd.add(dockerImage);
    cmd.add("defects4j");
    cmd.addAll(args);
    return exec(workDir.getParent() == null ? workDir : workDir.getParent(), cmd);
  }

  /**
   * Checkout a buggy version into {@code dest}. Dest must not exist (Defects4J creates it).
   * Uses host path for LOCAL; for DOCKER mounts parent and checks out to a named subdir.
   */
  public Path checkout(String project, int bugId, Path dest) throws Exception {
    if (Files.exists(dest)) {
      throw new IllegalStateException("Checkout destination already exists: " + dest);
    }
    Files.createDirectories(dest.getParent());
    Mode resolved = resolveMode();
    String version = bugId + "b";
    if (resolved == Mode.LOCAL) {
      Outcome o =
          runLocal(
              dest.getParent(),
              List.of(
                  "checkout",
                  "-p",
                  project,
                  "-v",
                  version,
                  "-w",
                  dest.toAbsolutePath().toString()));
      if (o.exitCode() != 0) {
        throw new IllegalStateException("defects4j checkout failed:\n" + o.output());
      }
      return dest;
    }

    // Docker: mount parent, checkout into /workspace/<name>
    Path parent = dest.getParent();
    String name = dest.getFileName().toString();
    Files.createDirectories(parent);
    List<String> cmd = new ArrayList<>();
    cmd.add(dockerBinary());
    cmd.add("run");
    cmd.add("--rm");
    cmd.addAll(dockerUserArgs());
    cmd.add("-v");
    cmd.add(parent.toAbsolutePath() + ":/workspace");
    cmd.add("-w");
    cmd.add("/workspace");
    cmd.add(dockerImage);
    cmd.add("defects4j");
    cmd.add("checkout");
    cmd.add("-p");
    cmd.add(project);
    cmd.add("-v");
    cmd.add(version);
    cmd.add("-w");
    cmd.add("/workspace/" + name);
    Outcome o = exec(parent, cmd);
    if (o.exitCode() != 0) {
      throw new IllegalStateException("defects4j docker checkout failed:\n" + o.output());
    }
    if (!Files.isDirectory(dest)) {
      throw new IllegalStateException("Checkout did not create " + dest + "\n" + o.output());
    }
    return dest;
  }

  public String exportProperty(Path checkout, String property) throws Exception {
    Path outFile = checkout.resolve(".hapr-export-" + property.replace('.', '_'));
    Outcome o =
        runInCheckout(
            checkout,
            List.of("export", "-p", property, "-o", outFile.getFileName().toString()));
    if (o.exitCode() != 0) {
      throw new IllegalStateException("export " + property + " failed:\n" + o.output());
    }
    if (!Files.isRegularFile(outFile)) {
      // Some Docker layouts may write relative to /workspace; try absolute hint in output.
      throw new IllegalStateException(
          "export " + property + " did not create " + outFile + "\n" + o.output());
    }
    String value = Files.readString(outFile).trim();
    Files.deleteIfExists(outFile);
    return value;
  }

  public Outcome runInCheckout(Path checkout, List<String> args) throws Exception {
    Mode resolved = resolveMode();
    if (resolved == Mode.LOCAL) {
      return runLocal(checkout, args);
    }
    List<String> cmd = new ArrayList<>();
    cmd.add(dockerBinary());
    cmd.add("run");
    cmd.add("--rm");
    cmd.addAll(dockerUserArgs());
    cmd.add("-v");
    cmd.add(checkout.toAbsolutePath() + ":/workspace");
    cmd.add("-w");
    cmd.add("/workspace");
    cmd.add(dockerImage);
    cmd.add("defects4j");
    cmd.addAll(args);
    return exec(checkout, cmd);
  }

  /**
   * Run an arbitrary command with cwd = checkout. In DOCKER mode the command runs inside the
   * Defects4J image with {@code checkout} mounted at {@code /workspace}. Optional extra mounts map
   * container path → host path (e.g. GZoltar jars).
   */
  public Outcome execInCheckout(
      Path checkout, List<String> argv, Map<String, Path> extraMounts) throws Exception {
    Mode resolved = resolveMode();
    if (resolved == Mode.LOCAL) {
      return exec(checkout, argv);
    }
    List<String> cmd = new ArrayList<>();
    cmd.add(dockerBinary());
    cmd.add("run");
    cmd.add("--rm");
    cmd.addAll(dockerUserArgs());
    cmd.add("-v");
    cmd.add(checkout.toAbsolutePath().normalize() + ":/workspace");
    if (extraMounts != null) {
      for (Map.Entry<String, Path> e : extraMounts.entrySet()) {
        cmd.add("-v");
        cmd.add(e.getValue().toAbsolutePath().normalize() + ":" + e.getKey());
      }
    }
    cmd.add("-w");
    cmd.add("/workspace");
    cmd.add(dockerImage);
    cmd.addAll(argv);
    return exec(checkout, cmd);
  }

  public Outcome execInCheckout(Path checkout, List<String> argv) throws Exception {
    return execInCheckout(checkout, argv, Map.of());
  }

  private Outcome exec(Path cwd, List<String> cmd) throws Exception {
    ProcessBuilder pb = new ProcessBuilder(cmd);
    if (cwd != null) {
      pb.directory(cwd.toFile());
    }
    pb.redirectErrorStream(true);
    Process p = pb.start();
    StringBuilder out = new StringBuilder();
    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
      String line;
      while ((line = r.readLine()) != null) {
        out.append(line).append('\n');
      }
    }
    boolean finished = p.waitFor(timeoutMinutes, TimeUnit.MINUTES);
    if (!finished) {
      p.destroyForcibly();
      return new Outcome(124, out + "\nTIMEOUT\n");
    }
    return new Outcome(p.exitValue(), out.toString());
  }

  private static String localBinary() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    boolean win = os.contains("win");
    String exe = win ? "defects4j.bat" : "defects4j";
    String path = System.getenv("PATH");
    if (path == null) return null;
    for (String dir : path.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
      Path candidate = Path.of(dir, exe);
      if (Files.isRegularFile(candidate)) {
        return candidate.toAbsolutePath().toString();
      }
      Path unix = Path.of(dir, "defects4j");
      if (Files.isRegularFile(unix) || Files.isExecutable(unix)) {
        return unix.toAbsolutePath().toString();
      }
    }
    String home = System.getenv("DEFECTS4J_HOME");
    if (home != null && !home.isBlank()) {
      Path c = Path.of(home, "framework", "bin", "defects4j");
      if (Files.isRegularFile(c)) return c.toAbsolutePath().toString();
    }
    return null;
  }

  private static String dockerBinary() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    return os.contains("win") ? "docker.exe" : "docker";
  }

  /**
   * On Linux hosts, run Defects4J containers as the invoking user so checkout/export files are
   * host-writable. Skip on Windows (Docker Desktop). Override with {@code HAPR_DOCKER_USER}
   * ({@code uid:gid}, or {@code none}/{@code root} to disable).
   */
  static List<String> dockerUserArgs() {
    String override = System.getenv("HAPR_DOCKER_USER");
    if (override != null) {
      String v = override.trim();
      if (v.isEmpty() || "none".equalsIgnoreCase(v) || "root".equalsIgnoreCase(v)) {
        return List.of();
      }
      return List.of("--user", v);
    }
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    if (os.contains("win")) {
      return List.of();
    }
    try {
      String uid = readCmdOutput("id", "-u").trim();
      String gid = readCmdOutput("id", "-g").trim();
      if (!uid.isEmpty() && !gid.isEmpty()) {
        return List.of("--user", uid + ":" + gid);
      }
    } catch (Exception ignored) {
      // fall through
    }
    return List.of();
  }

  private static String readCmdOutput(String... cmd) throws Exception {
    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
    String out;
    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
      out = r.readLine();
    }
    p.waitFor(5, TimeUnit.SECONDS);
    return out == null ? "" : out;
  }
}
