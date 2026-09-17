package com.hapr.ga;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Writes an orchestration-compatible JSON engine report. */
public final class EngineJsonReport {
  private EngineJsonReport() {}

  public static void write(
      Path out,
      UUID jobId,
      GeneticAlgorithm.Result result,
      List<GenerationSnapshot> snapshots,
      String llmModel)
      throws IOException {
    String model = llmModel == null || llmModel.isBlank() ? "hapr-repair-model" : llmModel;
    StringBuilder sb = new StringBuilder();
    sb.append("{\n");
    sb.append("  \"job_id\": \"").append(jobId == null ? "" : jobId).append("\",\n");
    sb.append("  \"success\": ").append(result.success()).append(",\n");
    sb.append("  \"plausible\": ").append(result.success()).append(",\n");
    sb.append("  \"needs_review\": ").append(!result.success()).append(",\n");
    sb.append("  \"final_summary\": ").append(jsonString(result.report())).append(",\n");
    GenerationSnapshot last =
        snapshots.isEmpty() ? null : snapshots.get(snapshots.size() - 1);
    sb.append("  \"final_diff\": ")
        .append(jsonString(last == null ? "" : last.diff()))
        .append(",\n");
    sb.append("  \"total_cost_usd\": 0.0,\n");
    sb.append("  \"total_tokens\": 0,\n");
    sb.append("  \"generations\": [\n");
    for (int i = 0; i < snapshots.size(); i++) {
      GenerationSnapshot g = snapshots.get(i);
      sb.append("    {\n");
      sb.append("      \"generation\": ").append(g.generation()).append(",\n");
      sb.append("      \"fitness\": ").append(String.format("%.6f", g.fitness())).append(",\n");
      sb.append("      \"operator\": ").append(jsonString(g.operator())).append(",\n");
      sb.append("      \"tier\": ").append(jsonString(g.tier())).append(",\n");
      sb.append("      \"cost_usd\": 0.0,\n");
      sb.append("      \"diff\": ").append(jsonString(g.diff())).append(",\n");
      sb.append("      \"summary\": ").append(jsonString(g.summary())).append(",\n");
      sb.append("      \"plausible\": ").append(g.repair()).append(",\n");
      sb.append("      \"needs_review\": ").append(!g.repair()).append(",\n");
      sb.append("      \"llm_provider\": \"ollama\",\n");
      sb.append("      \"llm_model\": ").append(jsonString(model)).append(",\n");
      sb.append("      \"prompt_tokens\": 0,\n");
      sb.append("      \"completion_tokens\": 0,\n");
      sb.append("      \"total_tokens\": 0,\n");
      sb.append("      \"latency_ms\": 0\n");
      sb.append("    }");
      if (i + 1 < snapshots.size()) {
        sb.append(',');
      }
      sb.append('\n');
    }
    sb.append("  ]\n");
    sb.append("}\n");
    Files.createDirectories(out.getParent() == null ? Path.of(".") : out.getParent());
    Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
  }

  /** @deprecated prefer {@link #write(Path, UUID, GeneticAlgorithm.Result, List, String)} */
  public static void write(
      Path out,
      UUID jobId,
      GeneticAlgorithm.Result result,
      List<GenerationSnapshot> snapshots)
      throws IOException {
    write(out, jobId, result, snapshots, "hapr-repair-model");
  }

  private static String jsonString(String s) {
    if (s == null) {
      return "null";
    }
    String esc =
        s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "")
            .replace("\n", "\\n")
            .replace("\t", "\\t");
    return "\"" + esc + "\"";
  }
}
