package com.hapr.defects4j;

import com.gzoltar.core.listeners.JUnitListener;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.runner.JUnitCore;
import org.junit.runner.Request;
import org.junit.runner.Result;
import org.junit.runner.notification.RunListener;

/**
 * JDK9+-safe replacement for {@code com.gzoltar.cli.Main runTestMethods}, which casts the system
 * classloader to {@code URLClassLoader} and crashes on Temurin 11+.
 *
 * <p>Runs listed JUnit4/3 methods under GZoltar's {@link JUnitListener} while the process is
 * started with {@code -javaagent:com.gzoltar.agent...}.
 */
public final class GzoltarJUnitDriver {
  public static void main(String[] args) throws Exception {
    if (args.length < 1) {
      System.err.println("Usage: GzoltarJUnitDriver <unit_tests.txt>");
      System.exit(2);
    }
    Path testsFile = Path.of(args[0]);
    List<String> lines = Files.readAllLines(testsFile, StandardCharsets.UTF_8);
    Map<String, List<String>> methodsByClass = new LinkedHashMap<>();
    Set<String> classOnly = new LinkedHashSet<>();
    for (String raw : lines) {
      if (raw == null) continue;
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#")) continue;
      int hash = line.indexOf('#');
      if (hash < 0) {
        classOnly.add(line);
        continue;
      }
      String cls = line.substring(0, hash).trim();
      String method = line.substring(hash + 1).trim();
      // GZoltar sometimes emits Class#method(desc) — JUnit wants the bare method name.
      int paren = method.indexOf('(');
      if (paren > 0) {
        method = method.substring(0, paren);
      }
      if (cls.isEmpty() || method.isEmpty()) continue;
      methodsByClass.computeIfAbsent(cls, k -> new ArrayList<>()).add(method);
    }

    JUnitCore core = new JUnitCore();
    core.addListener(new JUnitListener());
    core.addListener(
        new RunListener() {
          @Override
          public void testFailure(org.junit.runner.notification.Failure failure) {
            // Expected on buggy subjects — keep going so spectrum is complete.
            System.err.println("[hapr-gzoltar] failure: " + failure.getTestHeader());
          }
        });

    int ran = 0;
    for (String cls : classOnly) {
      ran += runClass(core, cls);
    }
    for (Map.Entry<String, List<String>> e : methodsByClass.entrySet()) {
      Class<?> type;
      try {
        type = Class.forName(e.getKey());
      } catch (ClassNotFoundException ex) {
        System.err.println("[hapr-gzoltar] missing class " + e.getKey());
        continue;
      }
      for (String method : e.getValue()) {
        try {
          Result r = core.run(Request.method(type, method));
          ran++;
          System.out.println(
              "[hapr-gzoltar] "
                  + e.getKey()
                  + "#"
                  + method
                  + " runCount="
                  + r.getRunCount()
                  + " failures="
                  + r.getFailureCount());
        } catch (Exception ex) {
          System.err.println(
              "[hapr-gzoltar] skip " + e.getKey() + "#" + method + ": " + ex.getMessage());
        }
      }
    }
    System.out.println("[hapr-gzoltar] finished methods=" + ran);
    // Always exit 0 — buggy Defects4J subjects fail tests by design.
    System.exit(0);
  }

  private static int runClass(JUnitCore core, String cls) {
    try {
      Class<?> type = Class.forName(cls);
      Result r = core.run(type);
      System.out.println(
          "[hapr-gzoltar] "
              + cls
              + " runCount="
              + r.getRunCount()
              + " failures="
              + r.getFailureCount());
      return 1;
    } catch (Throwable t) {
      System.err.println("[hapr-gzoltar] skip class " + cls + ": " + t.getMessage());
      return 0;
    }
  }

  private GzoltarJUnitDriver() {}
}
