package com.hapr.sandbox;

import com.hapr.fitness.CommandRunner;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Runs a command in an ephemeral Docker container with the workdir bind-mounted.
 * Optionally mounts a shared Maven repo for dependency caching across candidates.
 */
public final class DockerCommandRunner implements CommandRunner {
  private final String image;
  private final Path sharedMavenRepo;
  private final long timeoutMinutes;
  private final String memoryLimit;
  private final String cpus;

  public DockerCommandRunner(String image, Path sharedMavenRepo) {
    this.image = image == null || image.isBlank() ? "maven:3.9.9-eclipse-temurin-17" : image;
    this.sharedMavenRepo = sharedMavenRepo;
    this.timeoutMinutes = 10;
    this.memoryLimit = "2g";
    this.cpus = "2";
  }

  public DockerCommandRunner(DockerSandbox sandbox) {
    this("maven:3.9.9-eclipse-temurin-17", null);
  }

  public DockerCommandRunner() {
    this("maven:3.9.9-eclipse-temurin-17", null);
  }

  public DockerCommandRunner withMavenRepo(Path repo) {
    return new DockerCommandRunner(image, repo);
  }

  @Override
  public Outcome run(Path workDir, List<String> command) throws Exception {
    String name = "hapr-sandbox-" + UUID.randomUUID().toString().substring(0, 8);
    List<String> docker = new ArrayList<>();
    docker.add(dockerBinary());
    docker.add("run");
    docker.add("--rm");
    docker.add("--name");
    docker.add(name);
    docker.add("--memory");
    docker.add(memoryLimit);
    docker.add("--cpus");
    docker.add(cpus);
    // Bridge + host-gateway: Maven Central for deps; host.docker.internal for Ollama.
    docker.add("--add-host");
    docker.add("host.docker.internal:host-gateway");
    docker.add("-e");
    docker.add("OLLAMA_HOST=http://host.docker.internal:11434");
    docker.add("-v");
    docker.add(workDir.toAbsolutePath() + ":/workspace");
    if (sharedMavenRepo != null) {
      docker.add("-v");
      docker.add(sharedMavenRepo.toAbsolutePath() + ":/maven-repo");
    }
    docker.add("-w");
    docker.add("/workspace");
    docker.add(image);
    docker.addAll(command);

    ProcessBuilder pb = new ProcessBuilder(docker);
    pb.redirectErrorStream(true);
    Process p = pb.start();
    StringBuilder out = new StringBuilder();
    try (var r =
        new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
      String line;
      while ((line = r.readLine()) != null) {
        out.append(line).append('\n');
      }
    }
    boolean finished = p.waitFor(timeoutMinutes, TimeUnit.MINUTES);
    if (!finished) {
      new ProcessBuilder(dockerBinary(), "rm", "-f", name).start().waitFor(30, TimeUnit.SECONDS);
      return new Outcome(124, out + "\nTIMEOUT\n");
    }
    return new Outcome(p.exitValue(), out.toString());
  }

  private static String dockerBinary() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    return os.contains("win") ? "docker.exe" : "docker";
  }
}
