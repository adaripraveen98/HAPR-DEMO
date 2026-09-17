package com.hapr.ast;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import spoon.reflect.CtModel;

public class NullCheckGuardOperatorTest {
  @Test
  void insertsNullGuardOnUtilStyleMethod() throws Exception {
    Path base = Files.createTempDirectory("hapr-null");
    Path root = base.resolve("project");
    Path work = base.resolve("work");
    Path src = root.resolve("src/main/java/com/ex");
    Files.createDirectories(src);
    Files.writeString(
        src.resolve("Util.java"),
        """
        package com.ex;
        class Util {
          static String strip(String str) {
            if (str.startsWith("-")) {
              return str.substring(1);
            }
            return str;
          }
        }
        """,
        StandardCharsets.UTF_8);

    CtModel model = AstModelLoader.load(root);
    List<Mutation> props = new NullCheckGuardOperator().propose(model, new Random(1), 10);
    assertTrue(props.stream().anyMatch(m -> m.methodSignature().contains("strip")), props.toString());

    Mutation guard =
        props.stream().filter(m -> m.methodSignature().contains("strip")).findFirst().orElseThrow();
    MutationApplier.applyAll(root, work, List.of(guard));
    String out =
        Files.readString(work.resolve("src/main/java/com/ex/Util.java"), StandardCharsets.UTF_8);
    assertTrue(out.contains("str == null"), out);
  }
}
