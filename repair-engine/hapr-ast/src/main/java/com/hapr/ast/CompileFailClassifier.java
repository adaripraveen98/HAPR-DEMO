package com.hapr.ast;

/** Heuristics to separate splice/writeback compile failures from bad proposal content. */
public final class CompileFailClassifier {
  private CompileFailClassifier() {}

  public enum Category {
    SPLICE,
    CONTENT,
    UNKNOWN
  }

  /**
   * @param originalSource text of the pre-mutation file (may be null)
   * @param mutatedSource text after mutation apply (may be null)
   * @param compileOutput defects4j/javac stdout+stderr
   */
  public static Category classify(String originalSource, String mutatedSource, String compileOutput) {
    String out = compileOutput == null ? "" : compileOutput;
    if (importsStripped(originalSource, mutatedSource)) {
      return Category.SPLICE;
    }
    int missingSymbol = countMatches(out, "cannot find symbol");
    if (missingSymbol >= 8 && looksLikeMissingJdkTypes(out)) {
      return Category.SPLICE;
    }
    // Content-quality / malformed-proposal patterns (incl. former "unknown" clusters).
    if (out.contains("cannot be applied to given types")
        || out.contains("incompatible types")
        || out.contains("is already defined")
        || out.contains("method does not override")
        || out.contains("illegal start of")
        || out.contains("';' expected")
        || out.contains("'(' expected")
        || out.contains("')' expected")
        || out.contains("'<identifier>' expected")
        || out.contains("identifier expected")
        || out.contains("reached end of file while parsing")
        || out.contains("not a statement")
        || out.contains("bad operand types")
        || out.contains("void cannot be converted")
        || out.contains("possible lossy conversion")
        || out.contains("has private access")
        || out.contains("reference is ambiguous")
        || out.contains("cannot return a value from method whose result type is void")
        || out.contains("missing return statement")
        || out.contains("unreported exception")
        || out.contains("incompatible types:")) {
      return Category.CONTENT;
    }
    if (missingSymbol > 0 && missingSymbol < 8) {
      return Category.CONTENT;
    }
    if (missingSymbol >= 8) {
      return Category.SPLICE;
    }
    // Any remaining javac "error:" lines are almost always proposal content, not splice.
    if (out.contains("error:")) {
      return Category.CONTENT;
    }
    return Category.UNKNOWN;
  }

  static boolean importsStripped(String original, String mutated) {
    if (original == null || mutated == null || original.isBlank() || mutated.isBlank()) {
      return false;
    }
    int origImports = countImportLines(original);
    int newImports = countImportLines(mutated);
    if (origImports >= 3 && newImports == 0) {
      return true;
    }
    return origImports >= 5 && newImports <= origImports / 3;
  }

  static int countImportLines(String src) {
    int n = 0;
    for (String line : src.replace("\r\n", "\n").split("\n")) {
      if (line.trim().startsWith("import ")) n++;
    }
    return n;
  }

  static boolean looksLikeMissingJdkTypes(String out) {
    return out.contains("class PrintWriter")
        || out.contains("class List")
        || out.contains("class ArrayList")
        || out.contains("class Iterator")
        || out.contains("class Collection")
        || out.contains("class Comparator")
        || out.contains("class Collections")
        || out.contains("class StringBuffer");
  }

  static int countMatches(String haystack, String needle) {
    if (haystack.isEmpty() || needle.isEmpty()) return 0;
    int n = 0;
    int i = 0;
    while (true) {
      int at = haystack.indexOf(needle, i);
      if (at < 0) break;
      n++;
      i = at + needle.length();
    }
    return n;
  }

  /** Keep a short, useful slice of compiler output for traces. */
  public static String summarizeOutput(String compileOutput, int maxChars) {
    if (compileOutput == null) return "";
    String[] lines = compileOutput.replace("\r\n", "\n").split("\n");
    StringBuilder sb = new StringBuilder();
    int kept = 0;
    for (String line : lines) {
      String t = line.trim();
      if (t.contains("error:")
          || t.contains("cannot find symbol")
          || t.contains("cannot be applied")
          || t.contains("^")
          || t.startsWith("symbol:")
          || t.startsWith("location:")
          || t.contains("';' expected")
          || t.contains("reached end of file")) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(t);
        kept++;
        if (kept >= 25) break;
      }
    }
    String s = sb.length() == 0 ? compileOutput.trim() : sb.toString();
    if (s.length() > maxChars) {
      return s.substring(0, maxChars) + "…";
    }
    return s;
  }
}
