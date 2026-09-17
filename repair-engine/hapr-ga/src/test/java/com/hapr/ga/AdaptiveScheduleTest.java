package com.hapr.ga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AdaptiveScheduleTest {

  @Test
  void fixedOverrideUsesValue() {
    AdaptiveSchedule s = new AdaptiveSchedule();
    assertEquals(0.0, s.llmProbability(1, 10, 0.0), 1e-9);
    assertEquals(0.4, s.llmProbability(1, 10, 0.4), 1e-9);
  }

  @Test
  void adaptiveDecaysAndBoostsOnPlateau() {
    AdaptiveSchedule s = new AdaptiveSchedule();
    double early = s.llmProbability(1, 10, -1.0);
    double late = s.llmProbability(10, 10, -1.0);
    assertTrue(early > late);
    s.record(false);
    s.record(false);
    s.record(false);
    assertTrue(s.onPlateau());
    double boosted = s.llmProbability(10, 10, -1.0);
    assertTrue(boosted > late);
    assertTrue(boosted <= 1.0);
  }

  @Test
  void improvementResetsPlateau() {
    AdaptiveSchedule s = new AdaptiveSchedule();
    s.record(false);
    s.record(false);
    s.record(false);
    assertTrue(s.onPlateau());
    s.record(true);
    assertFalse(s.onPlateau());
  }
}
