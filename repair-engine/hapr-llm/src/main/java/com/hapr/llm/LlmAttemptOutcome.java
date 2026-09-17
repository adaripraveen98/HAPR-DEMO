package com.hapr.llm;

/** Outcome of one LLM mutation decision / call. */
public enum LlmAttemptOutcome {
  /** Adaptive schedule did not select LLM this child (no HTTP call). */
  SCHEDULE_SKIP,
  /** LLM returned a usable non-empty proposal different from the input. */
  LLM_SUCCESS,
  /** LLM call threw (network, timeout, HTTP error, parse crash, …). */
  LLM_FAILED_EXCEPTION,
  /** LLM returned without throwing, but fixed code was empty/unchanged. */
  LLM_EMPTY_RESPONSE,
  /**
   * Whole-file (or method) proposal was truncated / brace-unbalanced and rejected before fitness —
   * not counted as {@link #LLM_SUCCESS}.
   */
  LLM_TRUNCATED
}
