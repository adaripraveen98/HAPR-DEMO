package com.hapr.llm;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Aggregate counters for LLM attempt tags. */
public final class LlmAttemptStats {
  private LlmAttemptStats() {}

  public static Map<String, Integer> summarize(List<LlmAttemptRecord> attempts) {
    EnumMap<LlmAttemptOutcome, Integer> counts = new EnumMap<>(LlmAttemptOutcome.class);
    for (LlmAttemptOutcome o : LlmAttemptOutcome.values()) {
      counts.put(o, 0);
    }
    if (attempts != null) {
      for (LlmAttemptRecord a : attempts) {
        counts.merge(a.outcome(), 1, Integer::sum);
      }
    }
    int successes = counts.get(LlmAttemptOutcome.LLM_SUCCESS);
    int failedEx = counts.get(LlmAttemptOutcome.LLM_FAILED_EXCEPTION);
    int empty = counts.get(LlmAttemptOutcome.LLM_EMPTY_RESPONSE);
    int truncated = counts.get(LlmAttemptOutcome.LLM_TRUNCATED);
    int skips = counts.get(LlmAttemptOutcome.SCHEDULE_SKIP);
    int attemptsTotal = successes + failedEx + empty + truncated; // excludes schedule_skip

    Map<String, Integer> out = new LinkedHashMap<>();
    out.put("llm_attempts", attemptsTotal);
    out.put("llm_successes", successes);
    out.put("llm_failed_exception", failedEx);
    out.put("llm_empty_response", empty);
    out.put("llm_truncated", truncated);
    out.put("schedule_skips", skips);
    return out;
  }

  public static String summarizeLine(List<LlmAttemptRecord> attempts) {
    Map<String, Integer> s = summarize(attempts);
    return String.format(
        Locale.ROOT,
        "llm_attempts=%d llm_successes=%d llm_failed_exception=%d llm_empty_response=%d llm_truncated=%d schedule_skips=%d",
        s.get("llm_attempts"),
        s.get("llm_successes"),
        s.get("llm_failed_exception"),
        s.get("llm_empty_response"),
        s.get("llm_truncated"),
        s.get("schedule_skips"));
  }
}
