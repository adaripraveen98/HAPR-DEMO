package com.hapr.ast;

import java.util.Objects;

/**
 * A single classical AST edit that can be applied to a Spoon model / source tree.
 */
public final class Mutation {
  public enum Kind {
    DELETE_STATEMENT,
    INSERT_STATEMENT,
    REPLACE_STATEMENT,
    NEGATE_RETURN,
    /** Full-file replacement from LLM (relative path in typeQualifiedName). */
    REPLACE_FILE,
    /**
     * Replace one method's body by splicing LLM-produced method source (signature+body or body
     * only) via Spoon — preferred LLM path.
     */
    REPLACE_METHOD
  }

  private final String operatorName;
  private final Kind kind;
  private final String typeQualifiedName;
  private final String methodSignature;
  private final int statementIndex;
  private final int insertAfterIndex;
  private final String replacementSnippet;

  private Mutation(
      String operatorName,
      Kind kind,
      String typeQualifiedName,
      String methodSignature,
      int statementIndex,
      int insertAfterIndex,
      String replacementSnippet) {
    this.operatorName = Objects.requireNonNull(operatorName);
    this.kind = Objects.requireNonNull(kind);
    this.typeQualifiedName = Objects.requireNonNull(typeQualifiedName);
    this.methodSignature = Objects.requireNonNull(methodSignature);
    this.statementIndex = statementIndex;
    this.insertAfterIndex = insertAfterIndex;
    this.replacementSnippet = replacementSnippet == null ? "" : replacementSnippet;
  }

  public static Mutation delete(
      String operatorName, String type, String method, int statementIndex) {
    return new Mutation(operatorName, Kind.DELETE_STATEMENT, type, method, statementIndex, -1, "");
  }

  public static Mutation insert(
      String operatorName, String type, String method, int afterIndex, String snippet) {
    return new Mutation(
        operatorName, Kind.INSERT_STATEMENT, type, method, -1, afterIndex, snippet);
  }

  public static Mutation replace(
      String operatorName, String type, String method, int statementIndex, String snippet) {
    return new Mutation(
        operatorName, Kind.REPLACE_STATEMENT, type, method, statementIndex, -1, snippet);
  }

  public static Mutation negateReturn(
      String operatorName, String type, String method, int statementIndex) {
    return new Mutation(operatorName, Kind.NEGATE_RETURN, type, method, statementIndex, -1, "");
  }

  public static Mutation replaceFile(
      String operatorName, String relativeSourcePath, String newFileContents) {
    return new Mutation(
        operatorName, Kind.REPLACE_FILE, relativeSourcePath, "", -1, -1, newFileContents);
  }

  /** LLM/method-level: {@code replacementSnippet} is the corrected method source (or body). */
  public static Mutation replaceMethod(
      String operatorName, String typeQualifiedName, String methodSignature, String methodSource) {
    return new Mutation(
        operatorName, Kind.REPLACE_METHOD, typeQualifiedName, methodSignature, -1, -1, methodSource);
  }

  /** Relative path under src/main/java for REPLACE_FILE mutations. */
  public String relativeSourcePath() {
    return typeQualifiedName;
  }

  public String operatorName() {
    return operatorName;
  }

  public Kind kind() {
    return kind;
  }

  public String typeQualifiedName() {
    return typeQualifiedName;
  }

  public String methodSignature() {
    return methodSignature;
  }

  public int statementIndex() {
    return statementIndex;
  }

  public int insertAfterIndex() {
    return insertAfterIndex;
  }

  public String replacementSnippet() {
    return replacementSnippet;
  }

  /** Location key used to detect conflicting edits during crossover. */
  public String locationKey() {
    return typeQualifiedName + "#" + methodSignature + "#" + statementIndex + "#" + insertAfterIndex;
  }

  @Override
  public String toString() {
    return operatorName
        + "["
        + kind
        + " "
        + typeQualifiedName
        + "#"
        + methodSignature
        + " @"
        + statementIndex
        + (replacementSnippet.isEmpty() ? "" : " -> " + replacementSnippet)
        + "]";
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof Mutation m)) return false;
    return statementIndex == m.statementIndex
        && insertAfterIndex == m.insertAfterIndex
        && kind == m.kind
        && operatorName.equals(m.operatorName)
        && typeQualifiedName.equals(m.typeQualifiedName)
        && methodSignature.equals(m.methodSignature)
        && replacementSnippet.equals(m.replacementSnippet);
  }

  @Override
  public int hashCode() {
    return Objects.hash(
        operatorName,
        kind,
        typeQualifiedName,
        methodSignature,
        statementIndex,
        insertAfterIndex,
        replacementSnippet);
  }
}
