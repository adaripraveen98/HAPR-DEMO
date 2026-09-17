package com.hapr.llm;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LlmLocalContextTest {
  @Test
  void extractsAssertEqualsLines() {
    String src =
        """
        public class T {
          public void testFoo() {
            assertEquals(3, x.size());
            Assert.assertTrue(ok);
          }
        }
        """;
    List<String> lines = LlmLocalContext.extractAssertions(src, "testFoo");
    assertTrue(lines.stream().anyMatch(l -> l.contains("assertEquals")));
  }
}
