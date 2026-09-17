package com.hapr.llm;

import java.util.List;

/** Result of a Tier-1 fix call (/api/v1/fix or Ollama). */
public record FixResponse(
    String summary,
    String rootCause,
    String fixedCode,
    List<String> changes,
    String confidence,
    List<String> warnings,
    /** How fixedCode was obtained: json_fixedCode | java_extract | freeform | fallback_input */
    String extractionPath) {

  public FixResponse(
      String summary,
      String rootCause,
      String fixedCode,
      List<String> changes,
      String confidence,
      List<String> warnings) {
    this(summary, rootCause, fixedCode, changes, confidence, warnings, "unknown");
  }
}
