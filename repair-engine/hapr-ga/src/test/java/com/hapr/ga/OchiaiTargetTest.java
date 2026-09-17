package com.hapr.ga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class OchiaiTargetTest {
  @Test
  void parsesMethodAndLine() {
    OchiaiTarget t =
        OchiaiTarget.parse(
            "org.jfree.chart.renderer.category.AbstractCategoryItemRenderer#getLegendItems():1797",
            1.0,
            1);
    assertEquals(
        "org.jfree.chart.renderer.category.AbstractCategoryItemRenderer", t.typeQualifiedName());
    assertEquals("getLegendItems", t.methodName());
    assertTrue(t.matchesMethod(t.typeQualifiedName(), "getLegendItems()"));
    assertTrue(t.matchesMethod(t.typeQualifiedName(), "getLegendItems"));
  }

  @Test
  void highConfidenceMassFavorsRank1() {
    List<GzoltarLocalizer.ScoredEntry> entries =
        List.of(
            new GzoltarLocalizer.ScoredEntry("a.A#gold():1", 1.0),
            new GzoltarLocalizer.ScoredEntry("a.A#other():2", 0.2),
            new GzoltarLocalizer.ScoredEntry("b.B#far():3", 0.1));
    List<OchiaiTarget> targets = OchiaiTarget.fromScoredEntries(entries);
    assertEquals(1, targets.get(0).rank());
    assertEquals("gold", targets.get(0).methodName());

    List<String> candidates = new ArrayList<>(List.of("gold", "other", "far", "noise"));
    Random rng = new Random(7);
    int goldHits = 0;
    int trials = 2000;
    for (int i = 0; i < trials; i++) {
      List<String> pick =
          OchiaiTarget.sampleWeighted(
              candidates,
              s -> {
                if ("gold".equals(s)) return 1;
                if ("other".equals(s)) return 2;
                if ("far".equals(s)) return 3;
                return -1;
              },
              1,
              rng,
              1.0);
      if ("gold".equals(pick.get(0))) {
        goldHits++;
      }
    }
    double rate = goldHits / (double) trials;
    assertTrue(rate > 0.55, "expected strong rank-1 bias, got " + rate);
  }
}
