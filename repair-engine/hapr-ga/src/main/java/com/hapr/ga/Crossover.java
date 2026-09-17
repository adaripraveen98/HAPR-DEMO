package com.hapr.ga;

import com.hapr.ast.Mutation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class Crossover {
  private Crossover() {}

  /** Multi-point AST edit crossover: keep non-conflicting mutations from both parents. */
  public static Individual crossover(Individual a, Individual b, Random rng) {
    List<Mutation> child = new ArrayList<>();
    Set<String> used = new HashSet<>();
    List<Mutation> left = new ArrayList<>(a.mutations());
    List<Mutation> right = new ArrayList<>(b.mutations());
    // Shuffle order so either parent can contribute first
    if (rng.nextBoolean()) {
      List<Mutation> tmp = left;
      left = right;
      right = tmp;
    }
    for (Mutation m : left) {
      if (used.add(m.locationKey())) {
        child.add(m);
      }
    }
    for (Mutation m : right) {
      if (used.add(m.locationKey())) {
        child.add(m);
      }
    }
    if (child.isEmpty() && !a.mutations().isEmpty()) {
      return a.copy();
    }
    // Cap edit set size to keep candidates compilable
    while (child.size() > 3) {
      child.remove(rng.nextInt(child.size()));
    }
    return new Individual(child);
  }
}
