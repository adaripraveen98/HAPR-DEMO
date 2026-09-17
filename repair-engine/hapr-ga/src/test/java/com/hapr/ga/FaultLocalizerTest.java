package com.hapr.ga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class FaultLocalizerTest {

  @Test
  void fromFailingTestsDerivesProductionClassGuess() {
    List<String> preferred =
        FaultLocalizer.fromFailingTests(List.of("com.hapr.toy.MathUtilsTest#absNegative"));
    assertTrue(preferred.contains("com.hapr.toy.MathUtilsTest"));
    assertTrue(preferred.contains("com.hapr.toy.MathUtils"));
  }

  @Test
  void mergeKeepsOrderAndDedupes() {
    List<String> merged =
        FaultLocalizer.merge(
            List.of("com.foo.A", "com.foo.B"), List.of("com.foo.B", "com.foo.C"));
    assertEquals(List.of("com.foo.A", "com.foo.B", "com.foo.C"), merged);
  }
}
