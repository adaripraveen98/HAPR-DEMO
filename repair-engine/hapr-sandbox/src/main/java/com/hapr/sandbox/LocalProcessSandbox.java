package com.hapr.sandbox;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs commands on the host process (current Steps 1–3 behavior). */
public final class LocalProcessSandbox implements CommandSandbox {
  private final long timeoutMinutes;

  public LocalProcessSandbox(long timeoutMinutes) {
    this.timeoutMinutes = timeoutMinutes;
  }

  public LocalProcessSandbox() {
    this(5);
  }

  @Override
  public Result run(Path workDir, List<String> command) throws Exception {
    ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command));
    pb.directory(workDir.toFile());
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
      return new Result(124, out + "\nTIMEOUT\n");
    }
    return new Result(p.exitValue(), out.toString());
  }

  @Override
  public void close() {}
}
