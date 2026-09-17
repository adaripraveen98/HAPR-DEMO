package com.hapr.ast;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import spoon.Launcher;
import spoon.reflect.CtModel;
import spoon.reflect.code.CtBlock;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtType;
import spoon.reflect.factory.Factory;
import spoon.support.compiler.VirtualFile;

/** Helpers for method-level LLM patches (extract source + splice via Spoon). */
public final class MethodPatch {
  private MethodPatch() {}

  public static List<CtMethod<?>> concreteMethods(CtModel model) {
    List<CtMethod<?>> methods = new ArrayList<>();
    for (CtType<?> type : model.getAllTypes()) {
      for (CtMethod<?> method : type.getMethods()) {
        if (method.getBody() != null && !method.isAbstract()) {
          methods.add(method);
        }
      }
    }
    return methods;
  }

  public static String signature(CtMethod<?> method) {
    return method.getSignature();
  }

  public static String typeName(CtMethod<?> method) {
    CtType<?> t = method.getDeclaringType();
    return t == null ? "" : t.getQualifiedName();
  }

  /** Best-effort original method text from the source file; falls back to Spoon print. */
  public static String extractSource(CtMethod<?> method) {
    try {
      if (method.getPosition() != null
          && method.getPosition().isValidPosition()
          && method.getPosition().getFile() != null) {
        byte[] all = Files.readAllBytes(method.getPosition().getFile().toPath());
        String src = new String(all, StandardCharsets.UTF_8);
        int start = method.getPosition().getSourceStart();
        int end = method.getPosition().getSourceEnd();
        if (start >= 0 && end >= start && end < src.length()) {
          return src.substring(start, end + 1);
        }
      }
    } catch (Exception ignored) {
      // fall through
    }
    return method.toString();
  }

  /**
   * Replace {@code target}'s body with the body parsed from {@code methodOrBodySource} (full method
   * declaration or body-only block). Prefer {@link #textReplaceMethod} for on-disk writes so Spoon
   * pretty-printing cannot strip imports.
   */
  @SuppressWarnings({"rawtypes", "unchecked"})
  public static void applyReplaceMethod(Factory factory, CtMethod<?> target, String methodOrBodySource) {
    if (target == null || methodOrBodySource == null || methodOrBodySource.isBlank()) {
      throw new IllegalArgumentException("empty REPLACE_METHOD snippet");
    }
    String cleaned = stripFence(methodOrBodySource.trim());
    CtMethod<?> donor = parseMethodDonor(cleaned, target);
    if (donor.getBody() == null) {
      throw new IllegalStateException("parsed method has no body");
    }
    CtBlock<?> body = donor.getBody().clone();
    target.setBody(body);
  }

  /**
   * Surgically replace one method's source span in {@code sourceFile}, preserving license, package,
   * imports, and every other member. {@code newMethodSource} may be a full method declaration or a
   * body-only block.
   */
  public static void textReplaceMethod(
      java.nio.file.Path sourceFile, CtMethod<?> target, String newMethodSource) throws Exception {
    if (target == null
        || target.getPosition() == null
        || !target.getPosition().isValidPosition()) {
      throw new IllegalStateException("REPLACE_METHOD target has no source position");
    }
    String src = Files.readString(sourceFile, StandardCharsets.UTF_8);
    int start = target.getPosition().getSourceStart();
    int end = target.getPosition().getSourceEnd();
    if (start < 0 || end < start || end >= src.length()) {
      throw new IllegalStateException(
          "bad method source span start=" + start + " end=" + end + " fileLen=" + src.length());
    }
    String cleaned = stripFence(newMethodSource == null ? "" : newMethodSource.trim());
    if (!isBalancedJavaSnippet(cleaned)) {
      throw new IllegalStateException("unbalanced REPLACE_METHOD snippet");
    }
    String replacement = toMethodDeclarationText(cleaned, target);
    String indent = leadingIndent(src, start);
    replacement = applyIndent(replacement, indent);
    String out = src.substring(0, start) + replacement + src.substring(end + 1);
    Files.writeString(sourceFile, out, StandardCharsets.UTF_8);
  }

  /** Normalize LLM output to a full method declaration matching {@code target}'s signature shell. */
  static String toMethodDeclarationText(String cleaned, CtMethod<?> target) {
    if (looksLikeMethodDeclaration(cleaned)) {
      return cleaned.trim();
    }
    // Body-only: keep original signature text from the model when possible.
    String orig = extractSource(target).trim();
    int brace = orig.indexOf('{');
    if (brace > 0) {
      String header = orig.substring(0, brace).trim();
      String body = cleaned.startsWith("{") ? cleaned : "{\n" + cleaned + "\n}";
      return header + " " + body;
    }
    return "public void __haprDonor() "
        + (cleaned.startsWith("{") ? cleaned : "{\n" + cleaned + "\n}");
  }

  static String leadingIndent(String src, int start) {
    int lineStart = start;
    while (lineStart > 0 && src.charAt(lineStart - 1) != '\n') {
      lineStart--;
    }
    StringBuilder ind = new StringBuilder();
    for (int i = lineStart; i < start; i++) {
      char c = src.charAt(i);
      if (c == ' ' || c == '\t') ind.append(c);
      else break;
    }
    return ind.toString();
  }

  static String applyIndent(String methodText, String indent) {
    if (indent == null || indent.isEmpty()) {
      return methodText;
    }
    String[] lines = methodText.replace("\r\n", "\n").split("\n", -1);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < lines.length; i++) {
      if (i > 0) sb.append('\n');
      if (!lines[i].isEmpty()) {
        // First line already sits at the method's start index (indent is outside the span).
        if (i == 0) sb.append(lines[i]);
        else sb.append(indent).append(lines[i]);
      }
    }
    return sb.toString();
  }

  private static CtMethod<?> parseMethodDonor(String cleaned, CtMethod<?> target) {
    String methodSrc = cleaned;
    if (!looksLikeMethodDeclaration(cleaned)) {
      methodSrc =
          "public void __haprDonor() "
              + (cleaned.startsWith("{") ? cleaned : "{\n" + cleaned + "\n}");
    }
    String wrap =
        "package hapr.tmp;\n"
            + "public class __HaprMethodDonor__ {\n"
            + methodSrc
            + "\n}\n";
    Launcher launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.getEnvironment().setAutoImports(true);
    launcher.getEnvironment().setCommentEnabled(false);
    launcher.addInputResource(new VirtualFile(wrap, "__HaprMethodDonor__.java"));
    launcher.buildModel();
    CtModel model = launcher.getModel();
    for (CtType<?> type : model.getAllTypes()) {
      if (!"__HaprMethodDonor__".equals(type.getSimpleName())) {
        continue;
      }
      for (CtMethod<?> m : type.getMethods()) {
        if (m.getBody() != null) {
          return m;
        }
      }
    }
    throw new IllegalStateException("could not parse method snippet via Spoon");
  }

  static boolean looksLikeMethodDeclaration(String src) {
    String s = src.trim();
    if (!s.contains("(") || !s.contains("{")) {
      return false;
    }
    // Heuristic: starts with modifier/type/name rather than a bare block.
    if (s.startsWith("{")) {
      return false;
    }
    return s.contains(")") && braceBalance(s) == 0;
  }

  /** True if braces are balanced and the snippet is non-empty. */
  public static boolean isBalancedJavaSnippet(String src) {
    return src != null && !src.isBlank() && braceBalance(src) == 0 && src.contains("{");
  }

  public static boolean looksLikeCompleteCompilationUnit(String src) {
    if (!isBalancedJavaSnippet(src)) {
      return false;
    }
    String s = src;
    return s.contains("class ") || s.contains("interface ") || s.contains("enum ");
  }

  static int braceBalance(String src) {
    int bal = 0;
    boolean inLine = false;
    boolean inBlock = false;
    boolean inChar = false;
    boolean inString = false;
    for (int i = 0; i < src.length(); i++) {
      char c = src.charAt(i);
      char n = i + 1 < src.length() ? src.charAt(i + 1) : '\0';
      if (inLine) {
        if (c == '\n') inLine = false;
        continue;
      }
      if (inBlock) {
        if (c == '*' && n == '/') {
          inBlock = false;
          i++;
        }
        continue;
      }
      if (inString) {
        if (c == '\\') {
          i++;
          continue;
        }
        if (c == '"') inString = false;
        continue;
      }
      if (inChar) {
        if (c == '\\') {
          i++;
          continue;
        }
        if (c == '\'') inChar = false;
        continue;
      }
      if (c == '/' && n == '/') {
        inLine = true;
        i++;
        continue;
      }
      if (c == '/' && n == '*') {
        inBlock = true;
        i++;
        continue;
      }
      if (c == '"') {
        inString = true;
        continue;
      }
      if (c == '\'') {
        inChar = true;
        continue;
      }
      if (c == '{') bal++;
      else if (c == '}') bal--;
      if (bal < 0) return bal;
    }
    return bal;
  }

  private static String stripFence(String s) {
    String t = s.trim();
    if (t.startsWith("```")) {
      int nl = t.indexOf('\n');
      if (nl > 0) t = t.substring(nl + 1);
      int end = t.lastIndexOf("```");
      if (end >= 0) t = t.substring(0, end);
    }
    return t.trim();
  }
}
