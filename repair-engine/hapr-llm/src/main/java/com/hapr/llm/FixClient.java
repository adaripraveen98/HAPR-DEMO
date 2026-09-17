package com.hapr.llm;

/**
 * Client for Tier-1 mutation proposals.
 * Prefers orchestration {@code POST /api/v1/fix}; falls back to local Ollama.
 */
public interface FixClient {
  enum Scope {
    /** Whole compilation unit (legacy; truncation-prone). */
    WHOLE_FILE,
    /** Single method declaration (preferred; matches fine-tune shape). */
    METHOD
  }

  FixResponse fix(String code, String language, String errorMessage, String intent) throws Exception;

  default FixResponse fix(
      String code, String language, String errorMessage, String intent, Scope scope)
      throws Exception {
    return fix(code, language, errorMessage, intent);
  }
}
