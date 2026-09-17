package com.hapr.llm;

import java.util.Locale;

/** One recorded LLM schedule/call attempt during a GA run. */
public record LlmAttemptRecord(
    int generation,
    String phase,
    LlmAttemptOutcome outcome,
    String file,
    String detail) {

  public LlmAttemptRecord {
    phase = phase == null ? "" : phase;
    file = file == null ? "" : file;
    detail = detail == null ? "" : detail;
  }

  public static LlmAttemptRecord scheduleSkip(int generation, String phase) {
    return new LlmAttemptRecord(generation, phase, LlmAttemptOutcome.SCHEDULE_SKIP, "", "");
  }

  public String toLogLine() {
    return String.format(
        Locale.ROOT,
        "[hapr-llm] attempt gen=%d phase=%s outcome=%s file=%s detail=%s",
        generation,
        phase,
        outcome.name().toLowerCase(Locale.ROOT),
        file.isEmpty() ? "-" : file,
        detail.isEmpty() ? "-" : detail.replace('\n', ' '));
  }
}
