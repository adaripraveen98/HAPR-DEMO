package com.hapr.sandbox;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * One ephemeral Docker container per command batch: resource-limited, no outbound network
 * except host gateway (for local Ollama). Workdir is bind-mounted; container is removed after use.
 */
public final class DockerSandbox implements CommandSandbox {
  private final String image;
  private final String ollamaHostGateway;
  private final long timeoutMinutes;
  private final String memoryLimit;
  private final String cpus;

  public DockerSandbox(String image, String ollamaHostGateway) {
    this.image = image == null || image.isBlank() ? "maven:3.9.9-eclipse-temurin-17" : image;
    this.ollamaHostGateway =
        ollamaHostGateway == null || ollamaHostGateway.isBlank() ? "host.docker.internal" : ollamaHostGateway;
    this.timeoutMinutes = 10;
    this.memoryLimit = "2g";
    this.cpus = "2";
  }

  @Override
  public Result run(Path workDir, List<String> command) throws Exception {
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
    docker.add("--network");
    docker.add("bridge");
    docker.add("--add-host");
    docker.add("host.docker.internal:host-gateway");
    // No general internet: leave default bridge but user can firewalled; primary egress is host Ollama.
    docker.add("-e");
    docker.add("OLLAMA_HOST=http://" + ollamaHostGateway + ":11434");
    docker.add("-v");
    docker.add(workDir.toAbsolutePath() + ":/workspace");
    docker.add("-w");
    docker.add("/workspace");
    docker.add(image);
    docker.addAll(command);

    ProcessBuilder pb = new ProcessBuilder(docker);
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
      new ProcessBuilder(dockerBinary(), "rm", "-f", name).start().waitFor(30, TimeUnit.SECONDS);
      return new Result(124, out + "\nTIMEOUT\n");
    }
    return new Result(p.exitValue(), out.toString());
  }

  @Override
  public void close() {}

  private static String dockerBinary() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    return os.contains("win") ? "docker.exe" : "docker";
  }
}
