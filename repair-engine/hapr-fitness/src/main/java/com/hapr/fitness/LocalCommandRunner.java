package com.hapr.fitness;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class LocalCommandRunner implements CommandRunner {
  private final long timeoutMinutes;

  public LocalCommandRunner(long timeoutMinutes) {
    this.timeoutMinutes = timeoutMinutes;
  }

  public LocalCommandRunner() {
    this(5);
  }

  @Override
  public Outcome run(Path workDir, List<String> command) throws Exception {
    return run(workDir, command, Map.of());
  }

  @Override
  public Outcome run(Path workDir, List<String> command, Map<String, String> extraEnv)
      throws Exception {
    ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command));
    pb.directory(workDir.toFile());
    pb.redirectErrorStream(true);
    if (extraEnv != null && !extraEnv.isEmpty()) {
      pb.environment().putAll(extraEnv);
    }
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
}
