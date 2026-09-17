package com.hapr.llm;

import com.hapr.ast.Mutation;
import com.hapr.fitness.FitnessResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Optional per-attempt JSONL tracer for LLM proposals → apply → compile → fitness.
 * Enable via {@link #enable(Path)} (CLI {@code --verbose-llm-trace}).
 */
public final class LlmVerboseTrace {
  private static volatile boolean enabled;
  private static Path jsonl;
  private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
  private static final Map<Mutation, Integer> MUTATION_IDS = new IdentityHashMap<>();

  private LlmVerboseTrace() {}

  public static synchronized void enable(Path workRoot) throws IOException {
    enabled = true;
    Path dir = workRoot.toAbsolutePath().normalize();
    Files.createDirectories(dir);
    jsonl = dir.resolve("llm-trace.jsonl");
    Files.writeString(jsonl, "", StandardCharsets.UTF_8);
    NEXT_ID.set(1);
    MUTATION_IDS.clear();
    System.out.println("[hapr-llm-trace] enabled → " + jsonl);
  }

  public static boolean enabled() {
    return enabled;
  }

  public static Path jsonlPath() {
    return jsonl;
  }

  public static int nextAttemptId() {
    return NEXT_ID.getAndIncrement();
  }

  public static void bindMutation(Mutation m, int attemptId) {
    if (!enabled || m == null) return;
    synchronized (MUTATION_IDS) {
      MUTATION_IDS.put(m, attemptId);
    }
  }

  public static void logProposal(
      int attemptId,
      int generation,
      String phase,
      String file,
      String outcome,
      String detail,
      String extractionPath,
      String summary,
      String rootCause,
      String fixedCode,
      boolean enteredAsMutation) {
    if (!enabled) return;
    String preview = preview(fixedCode, 900);
    String hash = sha256(fixedCode);
    int chars = fixedCode == null ? 0 : fixedCode.length();
    append(
        String.format(
            Locale.ROOT,
            "{\"event\":\"proposal\",\"attempt_id\":%d,\"generation\":%d,\"phase\":%s,\"file\":%s,"
                + "\"outcome\":%s,\"detail\":%s,\"extraction_path\":%s,\"summary\":%s,\"root_cause\":%s,"
                + "\"fixed_code_chars\":%d,\"fixed_code_sha256\":%s,\"fixed_code_preview\":%s,"
                + "\"entered_as_mutation\":%s}%n",
            attemptId,
            generation,
            j(phase),
            j(file),
            j(outcome),
            j(detail),
            j(extractionPath),
            j(summary),
            j(rootCause),
            chars,
            j(hash),
            j(preview),
            enteredAsMutation));
    System.out.printf(
        Locale.ROOT,
        "[hapr-llm-trace] proposal id=%d gen=%d phase=%s outcome=%s file=%s extract=%s chars=%d entered=%s detail=%s%n",
        attemptId,
        generation,
        phase,
        outcome,
        file.isEmpty() ? "-" : file,
        extractionPath == null || extractionPath.isBlank() ? "-" : extractionPath,
        chars,
        enteredAsMutation,
        detail == null ? "-" : detail.replace('\n', ' '));
    if (preview != null && !preview.isBlank()) {
      System.out.println("[hapr-llm-trace] preview<<<");
      System.out.println(preview);
      System.out.println("[hapr-llm-trace] preview>>>");
    }
  }

  public static void logInitPlacement(int attemptId, boolean placedInInitPop, int popIndex) {
    if (!enabled) return;
    append(
        String.format(
            Locale.ROOT,
            "{\"event\":\"init_placement\",\"attempt_id\":%d,\"placed_in_init_pop\":%s,\"pop_index\":%d}%n",
            attemptId,
            placedInInitPop,
            popIndex));
    System.out.printf(
        Locale.ROOT,
        "[hapr-llm-trace] init_placement id=%d placed=%s popIndex=%d%n",
        attemptId,
        placedInInitPop,
        popIndex);
  }

  public static void logFitness(Mutation m, FitnessResult fr, String workTag) {
    if (!enabled || m == null || fr == null) return;
    Integer id;
    synchronized (MUTATION_IDS) {
      id = MUTATION_IDS.get(m);
    }
    if (id == null) {
      // Still log untracked llm-fix REPLACE_FILE individuals.
      if (m.kind() != Mutation.Kind.REPLACE_FILE
          && m.kind() != Mutation.Kind.REPLACE_METHOD) {
        return;
      }
      if (!"llm-fix".equals(m.operatorName())) {
        return;
      }
      id = -1;
    }
    append(
        String.format(
            Locale.ROOT,
            "{\"event\":\"fitness\",\"attempt_id\":%d,\"work_tag\":%s,\"file\":%s,\"operator\":%s,"
                + "\"compile_ok\":%s,\"is_repair\":%s,\"score\":%.6f,\"passing\":%d,\"total\":%d,"
                + "\"message\":%s,\"failing\":%s,\"regressions\":%s,\"compile_fail_category\":%s,"
                + "\"compile_detail\":%s}%n",
            id,
            j(workTag),
            j(
                m.kind() == Mutation.Kind.REPLACE_METHOD
                    ? m.typeQualifiedName() + "#" + m.methodSignature()
                    : m.relativeSourcePath()),
            j(m.operatorName()),
            fr.compileOk(),
            fr.isRepair(),
            fr.score(),
            fr.passing(),
            fr.total(),
            j(fr.message()),
            j(String.valueOf(fr.failingTests())),
            j(String.valueOf(fr.regressions())),
            j(
                fr.compileFailCategory() == null
                    ? null
                    : fr.compileFailCategory().name().toLowerCase(Locale.ROOT)),
            j(fr.compileDetail())));
    System.out.printf(
        Locale.ROOT,
        "[hapr-llm-trace] fitness id=%d tag=%s file=%s compileOk=%s score=%.4f passing=%d/%d msg=%s%s%n",
        id,
        workTag,
        m.kind() == Mutation.Kind.REPLACE_METHOD
            ? m.typeQualifiedName() + "#" + m.methodSignature()
            : m.relativeSourcePath(),
        fr.compileOk(),
        fr.score(),
        fr.passing(),
        fr.total(),
        fr.message(),
        fr.compileFailCategory() == null
            ? ""
            : (" category=" + fr.compileFailCategory().name().toLowerCase(Locale.ROOT)));
    if (!fr.compileOk() && fr.compileDetail() != null && !fr.compileDetail().isBlank()) {
      System.out.println("[hapr-llm-trace] compile_detail<<<");
      System.out.println(fr.compileDetail());
      System.out.println("[hapr-llm-trace] compile_detail>>>");
    }
  }

  public static void logNote(String note) {
    if (!enabled) return;
    append(String.format(Locale.ROOT, "{\"event\":\"note\",\"text\":%s}%n", j(note)));
    System.out.println("[hapr-llm-trace] note: " + note);
  }

  private static synchronized void append(String line) {
    if (jsonl == null) return;
    try {
      Files.writeString(jsonl, line, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
    } catch (IOException e) {
      System.err.println("[hapr-llm-trace] write failed: " + e.getMessage());
    }
  }

  private static String preview(String code, int max) {
    if (code == null) return "";
    String t = code.replace("\r\n", "\n");
    if (t.length() <= max) return t;
    return t.substring(0, max) + "\n/* … truncated " + (t.length() - max) + " chars … */";
  }

  private static String sha256(String code) {
    if (code == null) return "";
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] dig = md.digest(code.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(dig);
    } catch (Exception e) {
      return "";
    }
  }

  private static String j(String s) {
    if (s == null) return "null";
    StringBuilder sb = new StringBuilder(s.length() + 8);
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '\\' -> sb.append("\\\\");
        case '"' -> sb.append("\\\"");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
          else sb.append(c);
        }
      }
    }
    sb.append('"');
    return sb.toString();
  }
}
