package com.hapr.toy;

/**
 * Deliberately buggy absolute-value helper for classical-GA smoke testing.
 */
public final class MathUtils {
  private MathUtils() {}

  public static int abs(int x) {
    if (x > 0) {
      return x;
    }
    return x; // BUG: should be return -x;
  }

  /** Extra method so statement operators have more surface area. */
  public static int clampNonNegative(int x) {
    if (x < 0) {
      return 0;
    }
    return x;
  }
}
