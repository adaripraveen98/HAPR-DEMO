package com.hapr.llm;

import com.hapr.ast.Mutation;
import java.util.List;

/** Mutations plus per-call outcome tags from {@link LlmMutationOperator#proposeTracked}. */
public record LlmProposeResult(List<Mutation> mutations, List<LlmAttemptRecord> attempts) {
  public LlmProposeResult {
    mutations = mutations == null ? List.of() : List.copyOf(mutations);
    attempts = attempts == null ? List.of() : List.copyOf(attempts);
  }
}
