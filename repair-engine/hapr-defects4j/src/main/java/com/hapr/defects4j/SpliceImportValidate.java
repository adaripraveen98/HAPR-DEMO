package com.hapr.defects4j;

import com.hapr.ast.Mutation;
import com.hapr.ast.MutationApplier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Offline splice check: apply REPLACE_METHOD via MutationApplier and confirm imports survive,
 * then defects4j-compile via Docker runner.
 *
 * <pre>
 * java -jar hapr-defects4j-...jar  # normal CLI
 * # or:
 * java -cp hapr-defects4j-...jar com.hapr.defects4j.SpliceImportValidate /path/to/workdir
 * </pre>
 */
public final class SpliceImportValidate {
  public static void main(String[] args) throws Exception {
    Path work = Path.of(args.length > 0 ? args[0] : "d4j-splice-validate").toAbsolutePath();
    Files.createDirectories(work);
    Defects4JRunner runner = new Defects4JRunner(Defects4JRunner.Mode.DOCKER, "hapr-defects4j:latest");
    Path checkout = work.resolve("Cli-8b");
    if (!Files.isDirectory(checkout)) {
      System.out.println("[validate] checking out Cli-8b…");
      runner.checkout("Cli", 8, checkout);
    }
    Path hf =
        checkout.resolve("src/java/org/apache/commons/cli/HelpFormatter.java");
    String orig = Files.readString(hf, StandardCharsets.UTF_8);
    System.out.println(
        "[validate] original lines="
            + orig.split("\n", -1).length
            + " imports="
            + countImports(orig));

    record Case(String name, String type, String sig, String snippet, String expect) {}
    List<Case> cases =
        List.of(
            new Case(
                "attempt85_getDescPadding",
                "org.apache.commons.cli.HelpFormatter",
                "getDescPadding()",
                """
                public int getDescPadding()
                {
                    return this.defaultDescPad;
                }
                """,
                "COMPILE_OK"),
            new Case(
                "attempt7_printWrapped",
                "org.apache.commons.cli.HelpFormatter",
                "printWrapped(java.io.PrintWriter,int,int,java.lang.String)",
                """
                public void printWrapped(PrintWriter pw, int width, int nextLineTabStop, String text)
                {
                    StringBuffer sb = new StringBuffer(text.length());
                    renderWrappedText(sb, width, nextLineTabStop, 0, text);
                    printWrapped(pw, width, sb.toString());
                }
                """,
                "CONTENT"),
            new Case(
                "attempt4_findWrapPos",
                "org.apache.commons.cli.HelpFormatter",
                "findWrapPos(java.lang.String,int,int)",
                """
                protected int findWrapPos(String text, int width, int startPos)
                {
                    int pos = startPos;
                    for (; pos < text.length() && pos - startPos <= width; pos++) {
                        if (text.charAt(pos) == ' ') {
                            return pos;
                        }
                    }
                    return -1;
                }
                """,
                "COMPILE_OK_OR_CONTENT"));

    int failures = 0;
    for (Case c : cases) {
      Path ind = work.resolve(c.name());
      Mutation m =
          Mutation.replaceMethod("llm-fix", c.type(), c.sig(), c.snippet());
      MutationApplier.applyAll(checkout, ind, List.of(m), "src/java");
      Path patched = ind.resolve("src/java/org/apache/commons/cli/HelpFormatter.java");
      String text = Files.readString(patched, StandardCharsets.UTF_8);
      boolean hasPw = text.contains("import java.io.PrintWriter");
      boolean hasAl = text.contains("import java.util.ArrayList");
      boolean hasLicense =
          text.contains("Licensed to the Apache Software Foundation") || text.contains("Apache");
      System.out.println(
          "[validate] "
              + c.name()
              + " lines="
              + text.split("\n", -1).length
              + " imports="
              + countImports(text)
              + " printWriter="
              + hasPw
              + " arrayList="
              + hasAl
              + " license="
              + hasLicense);

      if (!hasPw || !hasAl || !hasLicense) {
        System.out.println("FAIL " + c.name() + " IMPORTS_OR_HEADER_STRIPPED");
        failures++;
        continue;
      }

      Defects4JRunner.Outcome compile = runner.runInCheckout(ind, List.of("compile"));
      Path log = work.resolve(c.name() + "-compile.log");
      Files.writeString(log, compile.output(), StandardCharsets.UTF_8);
      boolean ok = compile.exitCode() == 0;
      boolean arity = compile.output().contains("cannot be applied to given types");
      boolean missingSym = compile.output().contains("cannot find symbol");
      System.out.println(
          "[validate] compile exit="
              + compile.exitCode()
              + " arityErr="
              + arity
              + " missingSymbol="
              + missingSym);
      // show a few error lines
      compile
          .output()
          .lines()
          .filter(l -> l.contains("error:") || l.contains("cannot find symbol") || l.contains("cannot be applied"))
          .limit(12)
          .forEach(l -> System.out.println("  | " + l));

      if ("COMPILE_OK".equals(c.expect()) && !ok) {
        System.out.println("FAIL " + c.name() + " expected compile ok");
        failures++;
      } else if ("CONTENT".equals(c.expect())) {
        if (ok) {
          System.out.println("FAIL " + c.name() + " expected content compile fail");
          failures++;
        } else if (!arity && missingSym && !hasPw) {
          System.out.println("FAIL " + c.name() + " still looks like splice/import failure");
          failures++;
        } else if (arity) {
          System.out.println("PASS " + c.name() + " content-only arity error (imports preserved)");
        } else {
          System.out.println(
              "PASS "
                  + c.name()
                  + " compile failed without import strip (content/other) — imports intact");
        }
      } else if ("COMPILE_OK_OR_CONTENT".equals(c.expect())) {
        if (ok) {
          System.out.println("PASS " + c.name() + " COMPILE_OK");
        } else if (missingSym && countImports(text) == 0) {
          System.out.println("FAIL " + c.name() + " splice still stripping imports");
          failures++;
        } else {
          System.out.println(
              "PASS " + c.name() + " compile failed but imports preserved (content-level)");
        }
      } else if (ok) {
        System.out.println("PASS " + c.name() + " COMPILE_OK");
      }
    }
    if (failures > 0) {
      System.out.println("VALIDATE_FAILED count=" + failures);
      System.exit(1);
    }
    System.out.println("VALIDATE_OK");
  }

  private static int countImports(String src) {
    int n = 0;
    for (String line : src.split("\n")) {
      if (line.trim().startsWith("import ")) n++;
    }
    return n;
  }
}
