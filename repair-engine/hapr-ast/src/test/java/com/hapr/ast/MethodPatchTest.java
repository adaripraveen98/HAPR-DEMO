package com.hapr.ast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import spoon.Launcher;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtType;
import spoon.support.compiler.VirtualFile;

class MethodPatchTest {
  @Test
  void balancedMethodAccepted() {
    assertTrue(
        MethodPatch.isBalancedJavaSnippet(
            "static String strip(String str) {\n  if (str == null) return null;\n  return str;\n}\n"));
  }

  @Test
  void truncatedRejected() {
    assertFalse(MethodPatch.isBalancedJavaSnippet("/**\n * Licensed\n * (the "));
    assertFalse(
        MethodPatch.looksLikeCompleteCompilationUnit(
            "package x;\nimport java.util.ArrayList;\nimport "));
  }

  @Test
  void preambleKeepsImports() {
    String src =
        "/* license */\npackage org.example;\n\nimport java.io.PrintWriter;\nimport java.util.List;\n\npublic class Foo {\n  void a() {}\n}\n";
    String preamble = MutationApplier.extractSourcePreamble(src);
    assertTrue(preamble.contains("import java.io.PrintWriter;"));
    assertTrue(preamble.contains("import java.util.List;"));
    assertFalse(preamble.contains("public class Foo"));
  }

  @Test
  void textReplacePreservesImports(@TempDir Path dir) throws Exception {
    String original =
        "/* header */\n"
            + "package org.example;\n\n"
            + "import java.io.PrintWriter;\n"
            + "import java.util.List;\n\n"
            + "public class Foo {\n"
            + "    public int getX() {\n"
            + "        return 1;\n"
            + "    }\n"
            + "}\n";
    Path file = dir.resolve("Foo.java");
    Files.writeString(file, original, StandardCharsets.UTF_8);

    Launcher launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.addInputResource(new VirtualFile(original, "Foo.java"));
    launcher.buildModel();
    CtMethod<?> method = null;
    for (CtType<?> type : launcher.getModel().getAllTypes()) {
      for (CtMethod<?> m : type.getMethods()) {
        if ("getX".equals(m.getSimpleName())) {
          method = m;
        }
      }
    }
    // Positions from VirtualFile may be unset — write real file model instead.
    launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.addInputResource(file.toString());
    launcher.buildModel();
    method = null;
    for (CtType<?> type : launcher.getModel().getAllTypes()) {
      for (CtMethod<?> m : type.getMethods()) {
        if ("getX".equals(m.getSimpleName())) {
          method = m;
        }
      }
    }
    MethodPatch.textReplaceMethod(
        file, method, "public int getX() {\n        return 2;\n    }");
    String out = Files.readString(file, StandardCharsets.UTF_8);
    assertTrue(out.contains("/* header */"));
    assertTrue(out.contains("import java.io.PrintWriter;"));
    assertTrue(out.contains("import java.util.List;"));
    assertTrue(out.contains("return 2;"));
    assertFalse(out.contains("return 1;"));
  }

  @Test
  void classifierDetectsStrippedImports() {
    String orig = "package x;\nimport java.util.List;\nimport java.io.PrintWriter;\nimport java.util.ArrayList;\npublic class A {}\n";
    String mut = "package x;\npublic class A {}\n";
    assertEquals(
        CompileFailClassifier.Category.SPLICE,
        CompileFailClassifier.classify(orig, mut, "error: cannot find symbol\n"));
  }
}
