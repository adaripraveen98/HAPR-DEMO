package com.hapr.toy2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StringUtilsTest {

  @Test
  void lengthNullIsZero() {
    assertEquals(0, StringUtils.lengthOrZero(null));
  }

  @Test
  void lengthNonEmpty() {
    // Fails on buggy code (returns 0 instead of 3)
    assertEquals(3, StringUtils.lengthOrZero("abc"));
  }

  @Test
  void lengthEmptyString() {
    assertEquals(0, StringUtils.lengthOrZero(""));
  }

  @Test
  void blankNull() {
    assertTrue(StringUtils.isBlank(null));
  }

  @Test
  void blankWhitespace() {
    assertTrue(StringUtils.isBlank("  "));
  }

  @Test
  void notBlank() {
    assertFalse(StringUtils.isBlank("x"));
  }
}
