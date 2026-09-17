package com.hapr.ga;

import com.hapr.ast.Mutation;
import com.hapr.fitness.FitnessResult;
import java.util.ArrayList;
import java.util.List;

public final class Individual {
  private final List<Mutation> mutations;
  private FitnessResult fitness;

  public Individual(List<Mutation> mutations) {
    this.mutations = new ArrayList<>(mutations);
  }

  public List<Mutation> mutations() {
    return mutations;
  }

  public FitnessResult fitness() {
    return fitness;
  }

  public void setFitness(FitnessResult fitness) {
    this.fitness = fitness;
  }

  public Individual copy() {
    Individual clone = new Individual(mutations);
    clone.fitness = fitness;
    return clone;
  }

  public double score() {
    return fitness == null ? 0.0 : fitness.score();
  }

  public boolean isRepair() {
    return fitness != null && fitness.isRepair();
  }
}
