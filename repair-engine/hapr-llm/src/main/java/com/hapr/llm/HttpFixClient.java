package com.hapr.llm;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HttpFixClient implements FixClient {
  private final String fixApiBase;
  private final String ollamaBase;
  private final String model;
  private final HttpClient http;

  public HttpFixClient(String fixApiBase, String ollamaBase, String model) {
    this.fixApiBase = trimSlash(fixApiBase);
    this.ollamaBase = trimSlash(ollamaBase);
    this.model = model == null || model.isBlank() ? "hapr-repair-model" : model;
    this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  }

  @Override
  public FixResponse fix(String code, String language, String errorMessage, String intent)
      throws Exception {
    return fix(code, language, errorMessage, intent, Scope.WHOLE_FILE);
  }

  @Override
  public FixResponse fix(
      String code, String language, String errorMessage, String intent, Scope scope)
      throws Exception {
    Scope s = scope == null ? Scope.WHOLE_FILE : scope;
    try {
      long t0 = System.nanoTime();
      FixResponse r = callFixApi(code, language, errorMessage, intent);
      logRoundTrip("fix-api", code, t0, s);
      return r;
    } catch (Exception apiErr) {
      String msg = apiErr.getMessage() == null ? "" : apiErr.getMessage();
      // Budget halt must not silently continue via Ollama — that would bypass the cost guardrail.
      if (msg.contains("llm_budget_exceeded") || msg.contains("HTTP 402")) {
        System.err.println("[hapr-llm] " + msg);
        throw apiErr;
      }
      // Rate-limit halt — same as budget cap; do not fall back to Ollama.
      if (msg.contains("llm_rate_limit_exceeded") || msg.contains("HTTP 429")) {
        System.err.println("[hapr-llm] " + msg);
        throw apiErr;
      }
      // When orchestration uses a hosted Tier-1 provider, do not silently fall back to Ollama —
      // that would look like a successful local-model demo when the API failed.
      String provider = System.getenv("ACTIVE_LLM_PROVIDER");
      if (isHostedTier1(provider)) {
        System.err.println(
            "[hapr-llm] ACTIVE_LLM_PROVIDER="
                + provider.trim()
                + "; not falling back to Ollama after fix-api error: "
                + msg);
        throw apiErr;
      }
      System.err.println(
          "[hapr-llm] /api/v1/fix unavailable (" + msg + "); trying Ollama");
      long t0 = System.nanoTime();
      FixResponse r = callOllama(code, language, errorMessage, intent, s);
      logRoundTrip("ollama/" + model, code, t0, s);
      return r;
    }
  }

  private void logRoundTrip(String backend, String code, long startNanos, Scope scope) {
    double sec = (System.nanoTime() - startNanos) / 1_000_000_000.0;
    int chars = code == null ? 0 : code.length();
    int predict = scope == Scope.METHOD ? 1024 : 8192;
    System.out.printf(
        Locale.ROOT,
        "[hapr-llm] TIMING backend=%s model=%s scope=%s codeChars=%d num_predict=%d wallSec=%.3f%n",
        backend,
        model,
        scope,
        chars,
        predict,
        sec);
  }

  private FixResponse callFixApi(String code, String language, String errorMessage, String intent)
      throws Exception {
    String body =
        "{"
            + jsonField("code", code)
            + ","
            + jsonField("language", language == null ? "java" : language)
            + ","
            + jsonField("errorMessage", errorMessage)
            + ","
            + jsonField("intent", intent)
            + "}";
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(fixApiBase + "/api/v1/fix"))
            .timeout(Duration.ofMinutes(10))
            .header("Content-Type", "application/json");
    // Optional job budget: set by orchestration engine via process env.
    String jobId = System.getenv("HAPR_JOB_ID");
    String maxCost = System.getenv("HAPR_MAX_COST_USD");
    if (jobId != null && !jobId.isBlank()) {
      builder.header("X-Hapr-Job-Id", jobId.trim());
    }
    if (maxCost != null && !maxCost.isBlank()) {
      builder.header("X-Hapr-Max-Cost-Usd", maxCost.trim());
    }
    HttpRequest req = builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
    HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (resp.statusCode() == 402) {
      throw new IllegalStateException(
          "llm_budget_exceeded: " + resp.body() + " (further LLM calls halted for this job)");
    }
    if (resp.statusCode() == 429) {
      throw new IllegalStateException(
          "llm_rate_limit_exceeded: " + resp.body() + " (hosted Tier-1 rate limit; job halted)");
    }
    if (resp.statusCode() >= 300) {
      throw new IllegalStateException("fix API HTTP " + resp.statusCode() + ": " + resp.body());
    }
    return parseJsonFix(resp.body(), code);
  }

  private FixResponse callOllama(
      String code, String language, String errorMessage, String intent, Scope scope)
      throws Exception {
    boolean method = scope == Scope.METHOD;
    int numPredict = method ? 1024 : 8192;
    String fixedCodeRule =
        method
            ? "fixedCode must be ONLY the complete corrected Java method (signature + body),"
                + " not the whole file. Do not omit braces."
            : "fixedCode must be the complete corrected Java source file (full compilation unit).";
    String prompt =
        "You are an APR tool. Fix the following "
            + (method ? "Java method" : "Java source file")
            + ".\n\n"
            + "Language: "
            + (language == null ? "java" : language)
            + "\n\nCode:\n"
            + code
            + "\n\n"
            + (errorMessage != null && !errorMessage.isBlank()
                ? "Error:\n" + errorMessage + "\n\n"
                : "")
            + (intent != null && !intent.isBlank() ? "Intent:\n" + intent + "\n\n" : "")
            + "Return ONLY a JSON object with keys: summary, rootCause, fixedCode, changes, confidence.\n"
            + fixedCodeRule;

    String body =
        "{"
            + jsonField("model", model)
            + ","
            + jsonField("prompt", prompt)
            + ","
            + "\"stream\":false,"
            // Keep model resident across GA's sparse LLM calls (default Ollama idle is ~5m).
            + "\"keep_alive\":\"24h\","
            + "\"options\":{\"temperature\":0.1,\"num_predict\":"
            + numPredict
            + "}"
            + "}";
    HttpRequest req =
        HttpRequest.newBuilder()
            .uri(URI.create(ollamaBase + "/api/generate"))
            .timeout(Duration.ofMinutes(30))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build();
    HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (resp.statusCode() >= 300) {
      throw new IllegalStateException("Ollama HTTP " + resp.statusCode() + ": " + resp.body());
    }
    String responseText = extractJsonStringField(resp.body(), "response");
    if (responseText == null) {
      responseText = resp.body();
    }
    responseText = unescapeJson(responseText);
    try {
      return parseJsonFix(stripCodeFence(responseText), code);
    } catch (Exception ignore) {
      String fixed = extractFixedCodeBlock(responseText);
      String path = "freeform_fixed_block";
      if (fixed == null || fixed.isBlank()) {
        // Last resort: look for a java class body in the free-form text.
        fixed = extractJavaSource(responseText);
        path = "freeform_java_extract";
      }
      if (fixed == null || fixed.isBlank()) {
        fixed = code;
        path = "fallback_input";
      }
      return new FixResponse(
          "ollama-raw",
          "ollama-raw",
          fixed,
          List.of("Parsed free-form Ollama response"),
          "medium",
          List.of("Non-JSON Ollama response"),
          path);
    }
  }

  static FixResponse parseJsonFix(String json, String fallbackCode) {
    String cleaned = stripCodeFence(json);
    String summary = extractJsonStringField(cleaned, "summary");
    String root = extractJsonStringField(cleaned, "rootCause");
    if (root == null) root = extractJsonStringField(cleaned, "root_cause");
    String fixed = extractJsonStringField(cleaned, "fixedCode");
    String path = "json_fixedCode";
    if (fixed == null) {
      fixed = extractJsonStringField(cleaned, "fixed_code");
      if (fixed != null) path = "json_fixed_code";
    }
    if (fixed == null || fixed.isBlank()) {
      fixed = extractJavaSource(cleaned);
      path = "java_extract";
    }
    if (fixed == null || fixed.isBlank()) {
      fixed = fallbackCode;
      path = "fallback_input";
    }
    String confidence = extractJsonStringField(cleaned, "confidence");
    List<String> changes = extractJsonStringArray(cleaned, "changes");
    List<String> warnings = extractJsonStringArray(cleaned, "warnings");
    return new FixResponse(
        summary == null ? "" : summary,
        root == null ? "" : root,
        fixed,
        changes,
        confidence == null ? "medium" : confidence,
        warnings,
        path);
  }

  /** Non-regex JSON string extractor — safe on large / escaped LLM payloads. */
  static String extractJsonStringField(String json, String field) {
    if (json == null || field == null) return null;
    String key = "\"" + field + "\"";
    int idx = 0;
    while (idx < json.length()) {
      int keyAt = json.indexOf(key, idx);
      if (keyAt < 0) return null;
      int colon = json.indexOf(':', keyAt + key.length());
      if (colon < 0) return null;
      int i = colon + 1;
      while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
      if (i >= json.length()) return null;
      if (json.charAt(i) != '"') {
        // LLM often emits raw code for fixedCode without quotes — capture until next JSON key.
        if ("fixedCode".equals(field) || "fixed_code".equals(field)) {
          String raw = extractUnquotedValue(json, i);
          if (raw != null && !raw.isBlank()) {
            return raw.trim();
          }
        }
        idx = keyAt + key.length();
        continue;
      }
      i++;
      StringBuilder sb = new StringBuilder();
      while (i < json.length()) {
        char c = json.charAt(i++);
        if (c == '\\' && i < json.length()) {
          char n = json.charAt(i++);
          switch (n) {
            case 'n' -> sb.append('\n');
            case 't' -> sb.append('\t');
            case 'r' -> sb.append('\r');
            case '"' -> sb.append('"');
            case '\\' -> sb.append('\\');
            case '/' -> sb.append('/');
            case 'u' -> {
              if (i + 3 < json.length()) {
                String hex = json.substring(i, i + 4);
                sb.append((char) Integer.parseInt(hex, 16));
                i += 4;
              }
            }
            default -> sb.append(n);
          }
        } else if (c == '"') {
          return sb.toString();
        } else {
          sb.append(c);
        }
      }
      return null;
    }
    return null;
  }

  /** Capture unquoted JSON value until the next `"key":` or end of object. */
  private static String extractUnquotedValue(String json, int start) {
    int end = json.length();
    String[] terminators = {
      "\n  \"", "\n\t\"", ",\n  \"", ",\n\t\"", "\n}", "\r\n}"
    };
    for (String t : terminators) {
      int at = json.indexOf(t, start);
      if (at >= 0 && at < end) {
        end = at;
      }
    }
    // Also stop before ,"changes" / ,"confidence" variants.
    for (String key : List.of("\"changes\"", "\"confidence\"", "\"warnings\"", "\"rootCause\"")) {
      int at = json.indexOf(key, start);
      if (at >= 0 && at < end) {
        // walk back over comma/whitespace
        int e = at;
        while (e > start && (json.charAt(e - 1) == ',' || Character.isWhitespace(json.charAt(e - 1)))) {
          e--;
        }
        end = e;
      }
    }
    if (end <= start) return null;
    return json.substring(start, end).trim();
  }

  private static String extractFixedCodeBlock(String text) {
    Pattern p =
        Pattern.compile(
            "Fixed code:\\s*```(?:java)?\\s*([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    Matcher m = p.matcher(text);
    if (m.find()) return m.group(1).trim();
    p =
        Pattern.compile(
            "```(?:java)?\\s*(package [\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    m = p.matcher(text);
    if (m.find()) return m.group(1).trim();
    return null;
  }

  private static String extractJavaSource(String text) {
    if (text == null) return null;
    int pkg = text.indexOf("package ");
    if (pkg < 0) return null;
    // Prefer content ending at last closing brace.
    int end = text.lastIndexOf('}');
    if (end > pkg) {
      return text.substring(pkg, end + 1).trim();
    }
    return text.substring(pkg).trim();
  }

  private static String stripCodeFence(String s) {
    String t = s.trim();
    if (t.startsWith("```json")) t = t.substring(7);
    else if (t.startsWith("```")) t = t.substring(3);
    if (t.endsWith("```")) t = t.substring(0, t.length() - 3);
    return t.trim();
  }

  private static List<String> extractJsonStringArray(String json, String field) {
    List<String> out = new ArrayList<>();
    if (json == null) return out;
    String key = "\"" + field + "\"";
    int keyAt = json.indexOf(key);
    if (keyAt < 0) return out;
    int lb = json.indexOf('[', keyAt + key.length());
    if (lb < 0) return out;
    int rb = json.indexOf(']', lb);
    if (rb < 0) return out;
    String inner = json.substring(lb + 1, rb);
    int i = 0;
    while (i < inner.length()) {
      while (i < inner.length() && inner.charAt(i) != '"') i++;
      if (i >= inner.length()) break;
      i++;
      StringBuilder sb = new StringBuilder();
      while (i < inner.length()) {
        char c = inner.charAt(i++);
        if (c == '\\' && i < inner.length()) {
          char n = inner.charAt(i++);
          sb.append(
              switch (n) {
                case 'n' -> '\n';
                case 't' -> '\t';
                case '"' -> '"';
                case '\\' -> '\\';
                default -> n;
              });
        } else if (c == '"') {
          out.add(sb.toString());
          break;
        } else {
          sb.append(c);
        }
      }
    }
    return out;
  }

  private static String unescapeJson(String s) {
    if (s == null) return null;
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\\' && i + 1 < s.length()) {
        char n = s.charAt(++i);
        switch (n) {
          case 'n' -> sb.append('\n');
          case 't' -> sb.append('\t');
          case 'r' -> sb.append('\r');
          case '"' -> sb.append('"');
          case '\\' -> sb.append('\\');
          default -> sb.append(n);
        }
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  private static String jsonField(String key, String value) {
    if (value == null) {
      return "\"" + key + "\":null";
    }
    String esc =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
            .replace("\t", "\\t");
    return "\"" + key + "\":\"" + esc + "\"";
  }

  private static String trimSlash(String s) {
    if (s == null || s.isBlank()) return "";
    return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
  }

  private static boolean isHostedTier1(String provider) {
    if (provider == null || provider.isBlank()) {
      return false;
    }
    String p = provider.trim().toLowerCase(Locale.ROOT);
    return "openai".equals(p) || "cerebras".equals(p);
  }
}
