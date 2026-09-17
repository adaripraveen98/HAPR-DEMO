package com.hapr.llm;

import com.hapr.ast.MethodPatch;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import spoon.reflect.CtModel;
import spoon.reflect.code.CtInvocation;
import spoon.reflect.declaration.CtField;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtType;
import spoon.reflect.declaration.CtTypedElement;
import spoon.reflect.reference.CtExecutableReference;
import spoon.reflect.reference.CtTypeReference;
import spoon.reflect.visitor.filter.TypeFilter;

/**
 * Bounded local signals for method-level LLM prompts — callees' signatures, class fields, and
 * failing-test assertion snippets. Strict line budgets; never whole-file/project context.
 */
public final class LlmLocalContext {
  /** Soft cap on extra context characters appended to the prompt. */
  public static final int MAX_CONTEXT_CHARS = 1800;

  private static final int MAX_CALLEES = 12;
  private static final int MAX_FIELDS = 20;
  private static final int MAX_ASSERT_LINES = 12;
  private static final int MAX_ASSERT_CHARS = 600;

  private LlmLocalContext() {}

  public static String build(
      CtModel model, CtMethod<?> target, Path projectRoot, String failingTestHint) {
    StringBuilder sb = new StringBuilder();
    appendCalleeSignatures(sb, model, target);
    appendFields(sb, target);
    appendFailingAssertions(sb, projectRoot, failingTestHint);
    String out = sb.toString().trim();
    if (out.length() > MAX_CONTEXT_CHARS) {
      out = out.substring(0, MAX_CONTEXT_CHARS) + "\n/* … context truncated to budget … */";
    }
    return out;
  }

  static void appendCalleeSignatures(StringBuilder sb, CtModel model, CtMethod<?> target) {
    if (target == null || target.getBody() == null) {
      return;
    }
    Set<String> lines = new LinkedHashSet<>();
    List<CtInvocation<?>> invocations =
        target.getBody().getElements(new TypeFilter<>(CtInvocation.class));
    for (CtInvocation<?> inv : invocations) {
      if (lines.size() >= MAX_CALLEES) {
        break;
      }
      String sig = resolveCalleeSignature(model, target, inv);
      if (sig != null && !sig.isBlank()) {
        lines.add(sig);
      }
    }
    if (lines.isEmpty()) {
      return;
    }
    sb.append("Callee signatures (do not invent different arities):\n");
    for (String line : lines) {
      sb.append("- ").append(line).append('\n');
    }
    sb.append('\n');
  }

  static String resolveCalleeSignature(CtModel model, CtMethod<?> target, CtInvocation<?> inv) {
    CtExecutableReference<?> exec = inv.getExecutable();
    if (exec == null) {
      return null;
    }
    String simple = exec.getSimpleName();
    if (simple == null || simple.isBlank()) {
      return null;
    }
    // Prefer declaring type of the executable; fall back to target's type for this-calls.
    CtTypeReference<?> decl = exec.getDeclaringType();
    String typeName =
        decl != null && decl.getQualifiedName() != null
            ? decl.getQualifiedName()
            : MethodPatch.typeName(target);

    // Try to find the concrete method in the model for an accurate signature string.
    if (model != null && typeName != null) {
      for (CtType<?> type : model.getAllTypes()) {
        if (!typeName.equals(type.getQualifiedName())
            && !typeName.equals(type.getSimpleName())) {
          continue;
        }
        for (CtMethod<?> m : type.getMethods()) {
          if (!simple.equals(m.getSimpleName())) {
            continue;
          }
          if (paramCount(m) == inv.getArguments().size() || inv.getArguments().isEmpty()) {
            return shortSignature(m);
          }
        }
        // Name match only if arity unknown
        for (CtMethod<?> m : type.getMethods()) {
          if (simple.equals(m.getSimpleName())) {
            return shortSignature(m);
          }
        }
      }
    }

    // Fallback from the reference itself.
    StringBuilder fb = new StringBuilder();
    if (exec.getType() != null) {
      fb.append(simpleType(exec.getType())).append(' ');
    }
    fb.append(simple).append('(');
    List<CtTypeReference<?>> params = exec.getParameters();
    if (params != null) {
      for (int i = 0; i < params.size(); i++) {
        if (i > 0) fb.append(", ");
        fb.append(simpleType(params.get(i)));
      }
    } else {
      // Arity from invocation arguments only
      for (int i = 0; i < inv.getArguments().size(); i++) {
        if (i > 0) fb.append(", ");
        fb.append('?');
      }
    }
    fb.append(')');
    return fb.toString();
  }

  static void appendFields(StringBuilder sb, CtMethod<?> target) {
    CtType<?> type = target.getDeclaringType();
    if (type == null) {
      return;
    }
    List<String> lines = new ArrayList<>();
    for (CtField<?> field : type.getFields()) {
      if (lines.size() >= MAX_FIELDS) {
        break;
      }
      String mod =
          field.getVisibility() != null ? field.getVisibility().toString().toLowerCase(Locale.ROOT) : "";
      String ty = field.getType() != null ? simpleType(field.getType()) : "?";
      String name = field.getSimpleName();
      String line = (mod.isBlank() ? "" : mod + " ") + ty + " " + name + ";";
      lines.add(line.trim());
    }
    if (lines.isEmpty()) {
      return;
    }
    sb.append("Fields of ").append(type.getSimpleName()).append(":\n");
    for (String line : lines) {
      sb.append("- ").append(line).append('\n');
    }
    sb.append('\n');
  }

  static void appendFailingAssertions(StringBuilder sb, Path projectRoot, String failingTestHint) {
    if (projectRoot == null || failingTestHint == null || failingTestHint.isBlank()) {
      return;
    }
    List<String> assertLines = new ArrayList<>();
    for (String token : failingTestHint.split("[,\\s]+")) {
      if (assertLines.size() >= MAX_ASSERT_LINES) {
        break;
      }
      String t = token.trim();
      if (t.isEmpty() || "Failing".equals(t) || "tests:".equalsIgnoreCase(t)) {
        continue;
      }
      // Forms: pkg.Class::method, pkg.Class.method, --- pkg.Class::method
      t = t.replace("---", "").trim();
      String className;
      String methodName = null;
      if (t.contains("::")) {
        String[] p = t.split("::", 2);
        className = p[0].trim();
        methodName = p[1].trim();
      } else {
        int lastDot = t.lastIndexOf('.');
        if (lastDot <= 0) {
          continue;
        }
        // Heuristic: if last segment starts with lowercase, treat as method
        String last = t.substring(lastDot + 1);
        if (!last.isEmpty() && Character.isLowerCase(last.charAt(0))) {
          className = t.substring(0, lastDot);
          methodName = last;
        } else {
          className = t;
        }
      }
      Path testFile = findTestFile(projectRoot, className);
      if (testFile == null) {
        continue;
      }
      try {
        String src = Files.readString(testFile, StandardCharsets.UTF_8);
        List<String> extracted = extractAssertions(src, methodName);
        for (String line : extracted) {
          if (assertLines.size() >= MAX_ASSERT_LINES) {
            break;
          }
          assertLines.add(line);
        }
      } catch (Exception ignored) {
        // skip unreadable tests
      }
    }
    if (assertLines.isEmpty()) {
      return;
    }
    sb.append("Failing test assertions (expected behavior):\n");
    int chars = 0;
    for (String line : assertLines) {
      if (chars + line.length() > MAX_ASSERT_CHARS) {
        break;
      }
      sb.append("- ").append(line).append('\n');
      chars += line.length();
    }
    sb.append('\n');
  }

  static Path findTestFile(Path projectRoot, String className) {
    if (className == null || className.isBlank()) {
      return null;
    }
    String rel = className.replace('.', '/') + ".java";
    List<Path> candidates =
        List.of(
            projectRoot.resolve("src/test/java").resolve(rel),
            projectRoot.resolve("src/test").resolve(rel),
            projectRoot.resolve("tests").resolve(rel),
            projectRoot.resolve(rel));
    for (Path p : candidates) {
      if (Files.isRegularFile(p)) {
        return p;
      }
    }
    // Defects4J sometimes uses src/java for tests under a separate tree — walk shallow tests/
    try {
      Path testRoot = projectRoot.resolve("src");
      if (Files.isDirectory(testRoot)) {
        try (var walk = Files.walk(testRoot, 6)) {
          String simple = className.substring(className.lastIndexOf('.') + 1) + ".java";
          return walk.filter(p -> p.getFileName().toString().equals(simple))
              .filter(p -> p.toString().replace('\\', '/').contains("/test"))
              .findFirst()
              .orElse(null);
        }
      }
    } catch (Exception ignored) {
      // ignore
    }
    return null;
  }

  static List<String> extractAssertions(String src, String methodName) {
    List<String> out = new ArrayList<>();
    String body = src;
    if (methodName != null && !methodName.isBlank()) {
      Pattern meth =
          Pattern.compile(
              "(public|protected|private|static|final|void|\\s)+\\s+"
                  + Pattern.quote(methodName)
                  + "\\s*\\([^)]*\\)\\s*\\{",
              Pattern.MULTILINE);
      Matcher m = meth.matcher(src);
      if (m.find()) {
        int start = m.end() - 1;
        int bal = 0;
        int end = start;
        for (int i = start; i < src.length(); i++) {
          char c = src.charAt(i);
          if (c == '{') bal++;
          else if (c == '}') {
            bal--;
            if (bal == 0) {
              end = i;
              break;
            }
          }
        }
        if (end > start) {
          body = src.substring(start, end + 1);
        }
      }
    }
    Pattern assertPat =
        Pattern.compile(
            "^\\s*((?:Assert\\.)?assert\\w*\\s*\\(.*)$", Pattern.MULTILINE);
    Matcher am = assertPat.matcher(body);
    while (am.find() && out.size() < MAX_ASSERT_LINES) {
      String line = am.group(1).trim();
      if (line.length() > 200) {
        line = line.substring(0, 200) + "…";
      }
      out.add(line);
    }
    // Also catch fail("...") / expected exception messages
    if (out.isEmpty()) {
      Pattern failPat = Pattern.compile("^\\s*(fail\\s*\\(.*)$", Pattern.MULTILINE);
      Matcher fm = failPat.matcher(body);
      while (fm.find() && out.size() < 4) {
        out.add(fm.group(1).trim());
      }
    }
    return out;
  }

  static String shortSignature(CtMethod<?> m) {
    StringBuilder sb = new StringBuilder();
    if (m.getType() != null) {
      sb.append(simpleType(m.getType())).append(' ');
    }
    sb.append(m.getSimpleName()).append('(');
    var params = m.getParameters();
    for (int i = 0; i < params.size(); i++) {
      if (i > 0) sb.append(", ");
      sb.append(simpleType(params.get(i).getType()));
    }
    sb.append(')');
    return sb.toString();
  }

  static int paramCount(CtMethod<?> m) {
    return m.getParameters() == null ? 0 : m.getParameters().size();
  }

  static String simpleType(CtTypeReference<?> ref) {
    if (ref == null) {
      return "?";
    }
    String q = ref.getQualifiedName();
    if (q == null) {
      return ref.toString();
    }
    int dot = q.lastIndexOf('.');
    return dot >= 0 ? q.substring(dot + 1) : q;
  }

  static String simpleType(CtTypedElement<?> el) {
    return el == null ? "?" : simpleType(el.getType());
  }
}
