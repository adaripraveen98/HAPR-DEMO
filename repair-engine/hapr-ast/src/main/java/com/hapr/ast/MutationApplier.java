package com.hapr.ast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import spoon.Launcher;
import spoon.reflect.CtModel;
import spoon.reflect.code.CtCodeSnippetStatement;
import spoon.reflect.code.CtExpression;
import spoon.reflect.code.CtReturn;
import spoon.reflect.code.CtStatement;
import spoon.reflect.code.CtUnaryOperator;
import spoon.reflect.code.UnaryOperatorKind;
import spoon.reflect.declaration.CtCompilationUnit;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtType;
import spoon.reflect.factory.Factory;
import spoon.reflect.visitor.filter.TypeFilter;
import spoon.support.compiler.FileSystemFolder;

/**
 * Applies a list of mutations to a project copy and returns a unified-diff-like textual summary.
 *
 * <p>{@link Mutation.Kind#REPLACE_METHOD} uses a <b>text-span splice</b> (preserve license / package
 * / imports). Classical AST edits still go through Spoon, but write-back restores the original file
 * preamble (imports + header) so pretty-printing cannot strip them.
 */
public final class MutationApplier {
  private MutationApplier() {}

  public static String applyAll(Path originalProject, Path workDir, List<Mutation> mutations)
      throws IOException {
    return applyAll(originalProject, workDir, mutations, "src/main/java");
  }

  public static String applyAll(
      Path originalProject, Path workDir, List<Mutation> mutations, String sourceRootRelative)
      throws IOException {
    copyProject(originalProject, workDir);
    if (mutations == null || mutations.isEmpty()) {
      return "";
    }

    StringBuilder summary = new StringBuilder();
    List<Mutation> replaceMethods = new ArrayList<>();
    List<Mutation> astMutations = new ArrayList<>();
    Path sources = workDir.resolve(sourceRootRelative);
    for (Mutation mutation : mutations) {
      summary.append(mutation).append('\n');
      if (mutation.kind() == Mutation.Kind.REPLACE_FILE) {
        Path file = sources.resolve(mutation.relativeSourcePath());
        Files.createDirectories(file.getParent());
        Files.writeString(file, mutation.replacementSnippet(), StandardCharsets.UTF_8);
      } else if (mutation.kind() == Mutation.Kind.REPLACE_METHOD) {
        replaceMethods.add(mutation);
      } else {
        astMutations.add(mutation);
      }
    }

    if (!replaceMethods.isEmpty()) {
      applyReplaceMethodsByText(sources, replaceMethods);
    }

    if (astMutations.isEmpty()) {
      return summary.toString();
    }

    Launcher launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.getEnvironment().setAutoImports(true);
    launcher.getEnvironment().setCommentEnabled(false);
    launcher.addInputResource(new FileSystemFolder(sources.toFile()));
    launcher.setSourceOutputDirectory(sources.toFile());
    launcher.buildModel();
    CtModel model = launcher.getModel();
    Factory factory = launcher.getFactory();

    for (Mutation mutation : astMutations) {
      applyOne(model, factory, mutation);
    }

    // Only rewrite compilation units that were actually touched — Spoon pretty-printing
    // the entire project breaks many real codebases (Defects4J).
    java.util.Set<String> touchedTypes = new java.util.LinkedHashSet<>();
    for (Mutation mutation : astMutations) {
      touchedTypes.add(mutation.typeQualifiedName());
    }

    for (CtType<?> type : model.getAllTypes()) {
      if (!touchedTypes.contains(type.getQualifiedName())) {
        continue;
      }
      CtCompilationUnit cu = type.getPosition().getCompilationUnit();
      Path file;
      if (cu != null && cu.getFile() != null) {
        file = cu.getFile().toPath();
      } else {
        file = sources.resolve(type.getQualifiedName().replace('.', '/') + ".java");
      }
      Files.createDirectories(file.getParent());
      String original = Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
      String preamble = extractSourcePreamble(original);
      String printed = type.toString();
      StringBuilder out = new StringBuilder();
      if (!preamble.isBlank()) {
        out.append(preamble);
        if (!preamble.endsWith("\n")) {
          out.append('\n');
        }
        if (!preamble.endsWith("\n\n")) {
          out.append('\n');
        }
      } else {
        String pkg = type.getPackage() != null ? type.getPackage().getQualifiedName() : "";
        if (!pkg.isEmpty() && !"unnamed package".equals(pkg)) {
          out.append("package ").append(pkg).append(";\n\n");
        }
      }
      out.append(printed).append('\n');
      Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
    }
    return summary.toString();
  }

  /**
   * Locate each target method via Spoon positions, then splice replacement text into the original
   * file bytes — never pretty-print the enclosing type.
   */
  private static void applyReplaceMethodsByText(Path sources, List<Mutation> replaceMethods)
      throws IOException {
    Launcher launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.getEnvironment().setAutoImports(false);
    launcher.getEnvironment().setCommentEnabled(true);
    launcher.addInputResource(new FileSystemFolder(sources.toFile()));
    launcher.buildModel();
    CtModel model = launcher.getModel();

    // Apply in reverse source order so earlier offsets stay valid when multiple methods in one file.
    List<Mutation> ordered = new ArrayList<>(replaceMethods);
    ordered.sort(
        (a, b) -> {
          try {
            CtMethod<?> ma = MethodBodies.findMethod(model, a.typeQualifiedName(), a.methodSignature());
            CtMethod<?> mb = MethodBodies.findMethod(model, b.typeQualifiedName(), b.methodSignature());
            return Integer.compare(
                mb.getPosition().getSourceStart(), ma.getPosition().getSourceStart());
          } catch (Exception e) {
            return 0;
          }
        });

    for (Mutation mutation : ordered) {
      CtMethod<?> method =
          MethodBodies.findMethod(model, mutation.typeQualifiedName(), mutation.methodSignature());
      Path file;
      if (method.getPosition() != null && method.getPosition().getFile() != null) {
        file = method.getPosition().getFile().toPath();
      } else {
        file = sources.resolve(mutation.typeQualifiedName().replace('.', '/') + ".java");
      }
      try {
        MethodPatch.textReplaceMethod(file, method, mutation.replacementSnippet());
      } catch (Exception e) {
        throw new IOException(
            "REPLACE_METHOD text splice failed for "
                + mutation.typeQualifiedName()
                + "#"
                + mutation.methodSignature()
                + ": "
                + e.getMessage(),
            e);
      }
    }
  }

  /**
   * Everything before the primary type declaration (license, package, imports). Used when Spoon
   * pretty-prints a type so imports are not dropped.
   */
  static String extractSourcePreamble(String source) {
    if (source == null || source.isBlank()) {
      return "";
    }
    String[] lines = source.replace("\r\n", "\n").split("\n", -1);
    int cut = -1;
    for (int i = 0; i < lines.length; i++) {
      String t = lines[i].trim();
      if (t.startsWith("public class ")
          || t.startsWith("public interface ")
          || t.startsWith("public enum ")
          || t.startsWith("class ")
          || t.startsWith("interface ")
          || t.startsWith("enum ")
          || t.startsWith("public final class ")
          || t.startsWith("public abstract class ")) {
        cut = i;
        break;
      }
    }
    if (cut <= 0) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < cut; i++) {
      if (i > 0) sb.append('\n');
      sb.append(lines[i]);
    }
    return sb.toString();
  }

  static void applyOne(CtModel model, Factory factory, Mutation mutation) {
    CtMethod<?> method =
        MethodBodies.findMethod(
            model, mutation.typeQualifiedName(), mutation.methodSignature());
    switch (mutation.kind()) {
      case DELETE_STATEMENT -> {
        List<CtStatement> stmts = MethodBodies.topLevelStatements(method);
        int idx = mutation.statementIndex();
        if (idx >= 0 && idx < stmts.size()) {
          stmts.get(idx).delete();
        }
      }
      case INSERT_STATEMENT -> {
        List<CtStatement> stmts = MethodBodies.topLevelStatements(method);
        CtCodeSnippetStatement snip =
            factory.Code().createCodeSnippetStatement(mutation.replacementSnippet());
        int after = mutation.insertAfterIndex();
        if (after < 0) {
          // Insert at method start (used by null-check-guard).
          if (stmts.isEmpty()) {
            method.getBody().addStatement(snip);
          } else {
            stmts.get(0).insertBefore(snip);
          }
        } else if (after < stmts.size()) {
          stmts.get(after).insertAfter(snip);
        }
      }
      case REPLACE_STATEMENT -> {
        if (mutation.statementIndex() == -2
            && mutation.replacementSnippet().startsWith("NEGATE_NESTED_RETURN:")) {
          // legacy path unused
          return;
        }
        List<CtStatement> stmts = MethodBodies.topLevelStatements(method);
        int idx = mutation.statementIndex();
        if (idx >= 0 && idx < stmts.size()) {
          CtCodeSnippetStatement snip =
              factory.Code().createCodeSnippetStatement(mutation.replacementSnippet());
          stmts.get(idx).replace(snip);
        }
      }
      case NEGATE_RETURN -> {
        List<CtReturn<?>> returns =
            method.getBody().getElements(new TypeFilter<>(CtReturn.class));
        int idx = mutation.statementIndex();
        if (idx < 0 || idx >= returns.size()) return;
        CtReturn<?> ret = returns.get(idx);
        CtExpression<?> expr = ret.getReturnedExpression();
        if (expr == null) return;
        if (expr instanceof CtUnaryOperator<?> u && u.getKind() == UnaryOperatorKind.NEG) {
          return;
        }
        @SuppressWarnings({"rawtypes", "unchecked"})
        CtReturn rawReturn = ret;
        CtUnaryOperator neg = factory.Core().createUnaryOperator();
        neg.setKind(UnaryOperatorKind.NEG);
        neg.setOperand(expr.clone());
        rawReturn.setReturnedExpression(neg);
      }
      case REPLACE_METHOD ->
          throw new IllegalStateException("REPLACE_METHOD must use text splice path");
      case REPLACE_FILE ->
          throw new IllegalStateException("REPLACE_FILE must be applied before AST pass");
      default -> throw new IllegalStateException("Unknown kind " + mutation.kind());
    }
  }

  public static void copyProject(Path from, Path to) throws IOException {
    if (Files.exists(to)) {
      try (var walk = Files.walk(to)) {
        walk.sorted(Comparator.reverseOrder()).forEach(p -> {
          try {
            Files.deleteIfExists(p);
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
      }
    }
    Files.createDirectories(to);
    try (var walk = Files.walk(from)) {
      walk.forEach(src -> {
        try {
          Path rel = from.relativize(src);
          // Skip build outputs and VCS
          String relStr = rel.toString().replace('\\', '/');
          if (relStr.equals("target")
              || relStr.startsWith("target/")
              || relStr.equals(".git")
              || relStr.startsWith(".git/")
              || relStr.equals("build")
              || relStr.startsWith("build/")
              || relStr.equals(".m2")
              || relStr.startsWith(".m2/")) {
            return;
          }
          Path dst = to.resolve(rel);
          if (Files.isDirectory(src)) {
            Files.createDirectories(dst);
          } else {
            Files.createDirectories(dst.getParent());
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
          }
        } catch (IOException e) {
          throw new RuntimeException(e);
        }
      });
    }
  }
}
