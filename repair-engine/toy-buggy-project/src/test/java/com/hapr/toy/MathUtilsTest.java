package com.hapr.toy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MathUtilsTest {

  @Test
  void absPositive() {
    assertEquals(5, MathUtils.abs(5));
  }

  @Test
  void absNegative() {
    // This fails on the buggy implementation (returns -3 instead of 3? wait: returns x which is -3)
    // Expected 3, buggy returns -3.
    assertEquals(3, MathUtils.abs(-3));
  }

  @Test
  void absZero() {
    assertEquals(0, MathUtils.abs(0));
  }

  @Test
  void clampKeepsPositive() {
    assertEquals(4, MathUtils.clampNonNegative(4));
  }

  @Test
  void clampFixesNegative() {
    assertEquals(0, MathUtils.clampNonNegative(-2));
  }
}
