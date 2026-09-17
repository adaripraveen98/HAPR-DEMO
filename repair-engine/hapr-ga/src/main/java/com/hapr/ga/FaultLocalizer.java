package com.hapr.ga;

import com.hapr.ast.Mutation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Cheap fault localization without GZoltar: rank mutation targets from failing-test
 * names and optional explicit preferred classes. Prefer real Ochiai scores from
 * {@link GzoltarLocalizer} / Defects4J GZoltar; pass Defects4J {@code classes.modified}
 * only under the explicit {@code --localization oracle} debug mode.
 */
public final class FaultLocalizer {
  private FaultLocalizer() {}

  /**
   * Derive preferred production class names from failing test ids like {@code
   * com.foo.BarTest#method} or {@code com.foo.Bar}.
   */
  public static List<String> fromFailingTests(Collection<String> failingTests) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    if (failingTests == null) {
      return List.of();
    }
    for (String raw : failingTests) {
      if (raw == null || raw.isBlank()) {
        continue;
      }
      String id = raw.trim();
      // Defects4J export uses Class::method; GZoltar / JUnit often use Class#method.
      id = id.replace("::", "#");
      int hash = id.indexOf('#');
      String type = hash >= 0 ? id.substring(0, hash) : id;
      type = type.replace('/', '.').trim();
      if (type.isEmpty()) {
        continue;
      }
      out.add(type);
      String lower = type.toLowerCase(Locale.ROOT);
      if (lower.endsWith("test")) {
        out.add(type.substring(0, type.length() - 4));
      } else if (lower.endsWith("tests")) {
        out.add(type.substring(0, type.length() - 5));
      }
      int dollar = type.indexOf('$');
      if (dollar > 0) {
        out.add(type.substring(0, dollar));
      }
    }
    return List.copyOf(out);
  }

  public static List<String> merge(Collection<String> a, Collection<String> b) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    if (a != null) {
      a.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(out::add);
    }
    if (b != null) {
      b.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).forEach(out::add);
    }
    return List.copyOf(out);
  }

  public static boolean matches(Mutation m, Collection<String> preferred) {
    if (preferred == null || preferred.isEmpty()) {
      return true;
    }
    String qn = m.typeQualifiedName();
    String path = m.relativeSourcePath() == null ? "" : m.relativeSourcePath().replace('\\', '/');
    for (String c : preferred) {
      if (c == null || c.isBlank()) {
        continue;
      }
      if (qn.equals(c) || path.contains(c.replace('.', '/'))) {
        return true;
      }
      // Test-name heuristic: BarTest → prefer Bar
      if (c.endsWith("Test") && qn.equals(c.substring(0, c.length() - 4))) {
        return true;
      }
    }
    return false;
  }

  /** Prefer mutations hitting preferred classes; shuffle within buckets. */
  public static List<Mutation> prioritize(
      List<Mutation> pool, Collection<String> preferred, Random rng) {
    if (pool == null || pool.isEmpty() || preferred == null || preferred.isEmpty()) {
      List<Mutation> copy = new ArrayList<>(pool == null ? List.of() : pool);
      Collections.shuffle(copy, rng);
      return copy;
    }
    List<Mutation> localized = new ArrayList<>();
    List<Mutation> other = new ArrayList<>();
    for (Mutation m : pool) {
      if (matches(m, preferred)) {
        localized.add(m);
      } else {
        other.add(m);
      }
    }
    List<Mutation> guardFirst = new ArrayList<>();
    List<Mutation> restLocal = new ArrayList<>();
    for (Mutation m : localized) {
      if ("null-check-guard".equals(m.operatorName())) {
        guardFirst.add(m);
      } else {
        restLocal.add(m);
      }
    }
    Collections.shuffle(restLocal, rng);
    Collections.shuffle(other, rng);
    List<Mutation> ordered = new ArrayList<>(guardFirst);
    ordered.addAll(restLocal);
    ordered.addAll(other);
    return ordered;
  }

  /**
   * Score-weighted order: mutations matching top Ochiai methods dominate the front of the list.
   * Keeps a thin diversity tail so localization misses (e.g. Cli-5) still get some attempts.
   */
  public static List<Mutation> prioritizeByOchiai(
      List<Mutation> pool, List<OchiaiTarget> targets, Random rng) {
    if (pool == null || pool.isEmpty()) {
      return List.of();
    }
    if (targets == null || targets.isEmpty()) {
      List<Mutation> copy = new ArrayList<>(pool);
      Collections.shuffle(copy, rng);
      return copy;
    }
    double top = OchiaiTarget.topScore(targets);
    double[] mass = OchiaiTarget.massSchedule(top);
    List<Mutation> remaining = new ArrayList<>(pool);
    List<Mutation> ordered = new ArrayList<>();
    while (!remaining.isEmpty()) {
      double[] weights = new double[remaining.size()];
      double sum = 0;
      int unranked = 0;
      for (int i = 0; i < remaining.size(); i++) {
        Mutation m = remaining.get(i);
        int rank = OchiaiTarget.rankOf(targets, m.typeQualifiedName(), m.methodSignature());
        double w;
        if (rank == 1) w = mass[0];
        else if (rank == 2) w = mass[1];
        else if (rank == 3) w = mass[2];
        else if (rank > 0 && rank <= 10) w = mass[3] / Math.max(1, rank);
        else {
          w = 0;
          unranked++;
        }
        if ("null-check-guard".equals(m.operatorName()) && rank > 0 && rank <= 3) {
          w *= 1.25;
        }
        weights[i] = w;
        sum += w;
      }
      if (unranked > 0) {
        double each = (mass[3] * 0.5) / unranked; // half the tail shared by non-matches
        for (int i = 0; i < remaining.size(); i++) {
          int rank = OchiaiTarget.rankOf(targets, remaining.get(i).typeQualifiedName(), remaining.get(i).methodSignature());
          if (rank <= 0) {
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
      ordered.add(remaining.remove(choice));
    }
    return ordered;
  }

  public static Set<String> asSet(Collection<String> preferred) {
    if (preferred == null || preferred.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(preferred);
  }
}
