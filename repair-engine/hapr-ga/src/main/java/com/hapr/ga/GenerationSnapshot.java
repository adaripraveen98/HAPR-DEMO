package com.hapr.ga;

import com.hapr.ast.Mutation;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Machine-readable snapshot of the best individual at a generation boundary. */
public record GenerationSnapshot(
    int generation,
    double fitness,
    boolean repair,
    String operator,
    String tier,
    String summary,
    String diff,
    List<String> mutations) {

  public static GenerationSnapshot from(int generation, Individual best) {
    List<Mutation> edits = best.mutations() == null ? List.of() : best.mutations();
    String operator =
        edits.isEmpty()
            ? "identity"
            : edits.stream().map(Mutation::operatorName).collect(Collectors.joining("+"));
    boolean llm = edits.stream().anyMatch(m -> "llm-fix".equals(m.operatorName()));
    String tier = llm ? "local" : "classical";
    String summary =
        best.fitness() == null
            ? "unevaluated"
            : best.fitness().message()
                + " passing="
                + best.fitness().passing()
                + "/"
                + best.fitness().total();
    String diff =
        edits.stream().map(Mutation::toString).collect(Collectors.joining("\n"));
    List<String> mutStrings = new ArrayList<>();
    for (Mutation m : edits) {
      mutStrings.add(m.toString());
    }
    return new GenerationSnapshot(
        generation,
        best.score(),
        best.isRepair(),
        operator,
        tier,
        summary,
        diff.isEmpty() ? "(no edits)" : diff,
        mutStrings);
  }
}
