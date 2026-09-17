package com.hapr.ast;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import spoon.reflect.CtModel;

class ClassicalOperatorsTest {

  @TempDir Path temp;

  private Path writeToySources() throws Exception {
    Path root = temp.resolve("proj");
    Path src = root.resolve("src/main/java/com/hapr/toy");
    Files.createDirectories(src);
    Files.writeString(
        src.resolve("MathUtils.java"),
        """
        package com.hapr.toy;
        public final class MathUtils {
          public static int abs(int x) {
            if (x > 0) {
              return x;
            }
            return x;
          }
        }
        """);
    return root;
  }

  @Test
  void returnNegationFindsVariableReturns() throws Exception {
    Path root = writeToySources();
    CtModel model = AstModelLoader.load(root);
    List<Mutation> mutations = new ReturnNegationOperator().propose(model, new Random(1), 20);
    assertFalse(mutations.isEmpty());
    assertTrue(mutations.stream().anyMatch(m -> m.kind() == Mutation.Kind.NEGATE_RETURN));
  }

  @Test
  void deletionProposesWhenMultipleStatements() throws Exception {
    Path root = writeToySources();
    CtModel model = AstModelLoader.load(root);
    List<Mutation> mutations = new StatementDeletionOperator().propose(model, new Random(1), 20);
    // abs has if + return => at least one deletion candidate
    assertFalse(mutations.isEmpty());
  }

  @Test
  void applyNegationChangesSource() throws Exception {
    Path root = writeToySources();
    CtModel model = AstModelLoader.load(root);
    Mutation m =
        new ReturnNegationOperator().propose(model, new Random(1), 5).stream()
            .filter(x -> x.kind() == Mutation.Kind.NEGATE_RETURN)
            .findFirst()
            .orElseThrow();
    Path work = temp.resolve("work");
    MutationApplier.applyAll(root, work, List.of(m));
    String text =
        Files.readString(work.resolve("src/main/java/com/hapr/toy/MathUtils.java"));
    assertTrue(text.contains("-") || text.contains("NEG"), () -> "Expected negation in:\n" + text);
  }
}
