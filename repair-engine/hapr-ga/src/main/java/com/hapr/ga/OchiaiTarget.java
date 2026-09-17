package com.hapr.ga;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * Method-level Ochiai targets with score-weighted sampling so top-ranked locations dominate
 * mutation attempts (while keeping a small diversity tail).
 */
public final class OchiaiTarget {
  private final String typeQualifiedName;
  private final String methodName;
  private final String rawName;
  private final double suspiciousness;
  private final int rank; // 1-based among parsed method entries

  public OchiaiTarget(
      String typeQualifiedName, String methodName, String rawName, double suspiciousness, int rank) {
    this.typeQualifiedName = Objects.requireNonNull(typeQualifiedName);
    this.methodName = methodName == null ? "" : methodName;
    this.rawName = rawName == null ? "" : rawName;
    this.suspiciousness = suspiciousness;
    this.rank = rank;
  }

  public String typeQualifiedName() {
    return typeQualifiedName;
  }

  public String methodName() {
    return methodName;
  }

  public String rawName() {
    return rawName;
  }

  public double suspiciousness() {
    return suspiciousness;
  }

  public int rank() {
    return rank;
  }

  public String sourcePath() {
    return typeQualifiedName.replace('.', '/') + ".java";
  }

  /** Match Spoon method signature / simple name against this Ochiai row. */
  public boolean matchesMethod(String typeQn, String methodSignatureOrName) {
    if (!typeQualifiedName.equals(typeQn)) {
      return false;
    }
    if (methodName.isBlank()) {
      return true; // class-only row
    }
    if (methodSignatureOrName == null || methodSignatureOrName.isBlank()) {
      return false;
    }
    String sig = methodSignatureOrName.trim();
    if (sig.equals(methodName) || sig.startsWith(methodName + "(")) {
      return true;
    }
    int paren = sig.indexOf('(');
    String simple = paren > 0 ? sig.substring(0, paren) : sig;
    return methodName.equals(simple);
  }

  /**
   * Parse GZoltar Ochiai rows {@code pkg.Class#method(...):line} or {@code pkg$Class#method:line}.
   * Dedupes by (type, methodName) keeping the highest score / earliest rank.
   */
  public static List<OchiaiTarget> fromScoredEntries(List<GzoltarLocalizer.ScoredEntry> entries) {
    if (entries == null || entries.isEmpty()) {
      return List.of();
    }
    Map<String, OchiaiTarget> best = new LinkedHashMap<>();
    int rank = 0;
    for (GzoltarLocalizer.ScoredEntry e : entries) {
      if (e == null || e.name() == null || e.name().isBlank()) {
        continue;
      }
      OchiaiTarget t = parse(e.name(), e.suspiciousness(), ++rank);
      if (t == null) {
        continue;
      }
      String key = t.typeQualifiedName() + "#" + t.methodName();
      OchiaiTarget prev = best.get(key);
      if (prev == null || t.suspiciousness() > prev.suspiciousness()) {
        best.put(key, t);
      }
    }
    List<OchiaiTarget> out = new ArrayList<>(best.values());
    out.sort(
        Comparator.comparingDouble(OchiaiTarget::suspiciousness)
            .reversed()
            .thenComparingInt(OchiaiTarget::rank));
    // Re-number ranks after dedupe
    List<OchiaiTarget> renumbered = new ArrayList<>();
    for (int i = 0; i < out.size(); i++) {
      OchiaiTarget t = out.get(i);
      renumbered.add(
          new OchiaiTarget(
              t.typeQualifiedName(), t.methodName(), t.rawName(), t.suspiciousness(), i + 1));
    }
    return List.copyOf(renumbered);
  }

  static OchiaiTarget parse(String raw, double score, int rank) {
    String name = raw.trim();
    int hash = name.indexOf('#');
    int colon = name.indexOf(':');
    String typePart;
    String methodPart = "";
    if (hash >= 0) {
      typePart = name.substring(0, hash);
      int end = name.length();
      if (colon > hash) {
        end = colon;
      }
      methodPart = name.substring(hash + 1, end).trim();
      int paren = methodPart.indexOf('(');
      if (paren > 0) {
        methodPart = methodPart.substring(0, paren);
      }
    } else {
      int cut = colon >= 0 ? colon : name.length();
      typePart = name.substring(0, cut);
    }
    String fqcn = typePart.replace('$', '.');
    while (fqcn.endsWith(".")) {
      fqcn = fqcn.substring(0, fqcn.length() - 1);
    }
    if (fqcn.isBlank()) {
      return null;
    }
    return new OchiaiTarget(fqcn, methodPart, raw, score, rank);
  }

  /**
   * Weighted pick of indices into {@code candidates}. When the top Ochiai score is high (≥0.8),
   * ~70% of draws hit rank-1 matches, ~15% rank-2, ~10% rank-3, ~5% the remaining candidates.
   * Softer schedule when top score is weaker.
   */
  public static <T> List<T> sampleWeighted(
      List<T> candidates,
      java.util.function.ToIntFunction<T> ochiaiRankOf,
      int count,
      Random rng,
      double topScore) {
    if (candidates == null || candidates.isEmpty() || count <= 0) {
      return List.of();
    }
    int n = Math.min(count, candidates.size());
    double[] mass = massSchedule(topScore);
    List<T> picked = new ArrayList<>();
    List<T> remaining = new ArrayList<>(candidates);
    while (picked.size() < n && !remaining.isEmpty()) {
      double[] weights = new double[remaining.size()];
      double sum = 0;
      for (int i = 0; i < remaining.size(); i++) {
        int rank = ochiaiRankOf.applyAsInt(remaining.get(i));
        double w;
        if (rank == 1) w = mass[0];
        else if (rank == 2) w = mass[1];
        else if (rank == 3) w = mass[2];
        else if (rank > 0 && rank <= 10) w = mass[3] / Math.max(1, rank);
        else w = 0; // unranked share mass[3] below
        weights[i] = w;
        sum += w;
      }
      int unranked = 0;
      for (int i = 0; i < remaining.size(); i++) {
        if (ochiaiRankOf.applyAsInt(remaining.get(i)) <= 0) unranked++;
      }
      if (unranked > 0) {
        double each = mass[3] / unranked;
        for (int i = 0; i < remaining.size(); i++) {
          if (ochiaiRankOf.applyAsInt(remaining.get(i)) <= 0) {
            weights[i] = each;
            sum += each;
          }
        }
      }
      if (sum <= 0) {
        for (int i = 0; i < remaining.size(); i++) {
          weights[i] = 1;
          sum += 1;
        }
      }
      double r = rng.nextDouble() * sum;
      int choice = remaining.size() - 1;
      double acc = 0;
      for (int i = 0; i < remaining.size(); i++) {
        acc += weights[i];
        if (r <= acc) {
          choice = i;
          break;
        }
      }
      picked.add(remaining.remove(choice));
    }
    return picked;
  }

  /** Returns [w1, w2, w3, wTail] probability masses (need not sum to 1; relative). */
  public static double[] massSchedule(double topScore) {
    if (topScore >= 0.9) {
      return new double[] {0.70, 0.15, 0.10, 0.05};
    }
    if (topScore >= 0.7) {
      return new double[] {0.55, 0.20, 0.15, 0.10};
    }
    if (topScore >= 0.4) {
      return new double[] {0.50, 0.20, 0.15, 0.15};
    }
    return new double[] {0.35, 0.25, 0.20, 0.20};
  }

  public static double topScore(List<OchiaiTarget> targets) {
    if (targets == null || targets.isEmpty()) {
      return 0;
    }
    return targets.get(0).suspiciousness();
  }

  public static int rankOf(List<OchiaiTarget> targets, String typeQn, String methodSig) {
    if (targets == null) {
      return -1;
    }
    for (OchiaiTarget t : targets) {
      if (t.matchesMethod(typeQn, methodSig)) {
        return t.rank();
      }
    }
    // class-only match
    for (OchiaiTarget t : targets) {
      if (t.typeQualifiedName().equals(typeQn) && t.methodName().isBlank()) {
        return t.rank();
      }
    }
    return -1;
  }

  @Override
  public String toString() {
    return String.format(
        Locale.ROOT,
        "rank=%d score=%.4f %s#%s",
        rank,
        suspiciousness,
        typeQualifiedName,
        methodName.isBlank() ? "*" : methodName);
  }
}
