package com.hapr.sandbox;

import java.nio.file.Path;
import java.util.List;

/** Execution sandbox for compile/test commands. */
public interface CommandSandbox {
  record Result(int exitCode, String output) {}

  Result run(Path workDir, List<String> command) throws Exception;

  void close() throws Exception;
}
