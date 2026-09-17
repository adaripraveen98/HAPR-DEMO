package com.hapr.ast;

import java.util.List;

public final class ClassicalOperators {
  private ClassicalOperators() {}

  public static List<MutationOperator> all() {
    return List.of(
        new StatementDeletionOperator(),
        new StatementInsertionOperator(),
        new StatementReplacementOperator(),
        new ReturnNegationOperator(),
        new NullCheckGuardOperator());
  }
}
