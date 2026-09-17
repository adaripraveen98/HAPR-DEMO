package com.hapr.ga;

/**
 * Adaptive LLM-mutation schedule.
 * <ul>
 *   <li>{@code override == 0} → no LLM</li>
 *   <li>{@code override > 0} → fixed probability</li>
 *   <li>{@code override < 0} → adaptive (25%→5%, +15% on plateau)</li>
 * </ul>
 */
public final class AdaptiveSchedule {
  private int gensWithoutImprovement = 0;

  public void record(boolean improved) {
    if (improved) {
      gensWithoutImprovement = 0;
    } else {
      gensWithoutImprovement++;
    }
  }

  public boolean onPlateau() {
    return gensWithoutImprovement >= 3;
  }

  public double llmProbability(int generation, int maxGenerations, double override) {
    if (Double.compare(override, 0.0) == 0) {
      return 0.0;
    }
    if (override > 0.0) {
      return Math.min(1.0, override);
    }
    double t = maxGenerations <= 1 ? 1.0 : (double) (generation - 1) / (maxGenerations - 1);
    double base = 0.25 + (0.05 - 0.25) * t;
    if (onPlateau()) {
      base = Math.min(1.0, base + 0.15);
    }
    return base;
  }
}
