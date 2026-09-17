package com.hapr.fitness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class FitnessResultTest {
  @Test
  void regressionIsNotRepairEvenIfScoreHigh() {
    FitnessResult r =
        new FitnessResult(
            0.8,
            true,
            false,
            4,
            5,
            Set.of("A#t1"),
            Set.of("B#t2"),
            "REGRESSION");
    assertFalse(r.isRepair());
    assertEquals(0.8, r.score(), 1e-9);
    assertTrue(r.regressions().contains("B#t2"));
  }

  @Test
  void compileFailIsZero() {
    FitnessResult r = FitnessResult.compileFail("COMPILE_FAIL");
    assertEquals(0.0, r.score(), 1e-9);
    assertFalse(r.compileOk());
    assertFalse(r.isRepair());
  }
}
