package com.hapr.fitness;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@FunctionalInterface
public interface CommandRunner {
  record Outcome(int exitCode, String output) {}

  Outcome run(Path workDir, List<String> command) throws Exception;

  default Outcome run(Path workDir, List<String> command, Map<String, String> extraEnv)
      throws Exception {
    return run(workDir, command);
  }
}
