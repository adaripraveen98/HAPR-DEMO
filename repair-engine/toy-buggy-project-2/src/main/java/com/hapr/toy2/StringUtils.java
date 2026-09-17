package com.hapr.toy2;

/**
 * Deliberately buggy length helper — classical statement-deletion should repair this.
 */
public final class StringUtils {
  private StringUtils() {}

  public static int lengthOrZero(String s) {
    if (s == null) {
      return 0;
    }
    int n = s.length();
    n = 0; // BUG: wipes the real length; should be deleted
    return n;
  }

  public static boolean isBlank(String s) {
    if (s == null) {
      return true;
    }
    return s.trim().isEmpty();
  }
}
