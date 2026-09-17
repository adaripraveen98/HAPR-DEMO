package com.hapr.llm;

/**
 * Method-level SBFL hint for LLM target selection (type + simple method name + Ochiai score/rank).
 */
public record RankedMethodHint(
    String typeQualifiedName, String methodName, double suspiciousness, int rank) {

  public boolean matches(String typeQn, String methodSignatureOrName) {
    if (typeQualifiedName == null || !typeQualifiedName.equals(typeQn)) {
      return false;
    }
    if (methodName == null || methodName.isBlank()) {
      return true;
    }
    if (methodSignatureOrName == null || methodSignatureOrName.isBlank()) {
      return false;
    }
    String sig = methodSignatureOrName.trim();
    if (sig.equals(methodName) || sig.startsWith(methodName + "(")) {
      return true;
    }
    int paren = sig.indexOf('(');
    String simple = paren > 0 ? sig.substring(0, paren) : sig;
    return methodName.equals(simple);
  }
}
