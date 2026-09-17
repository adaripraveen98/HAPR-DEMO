package com.hapr.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import spoon.reflect.code.CtStatement;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtType;

public final class StatementDeletionOperator implements MutationOperator {
  @Override
  public String name() {
    return "statement-deletion";
  }

  @Override
  public List<Mutation> propose(CtModel model, Random rng, int limit) {
    List<Mutation> all = new ArrayList<>();
    for (CtMethod<?> method : MethodBodies.publicMethods(model)) {
      CtType<?> type = method.getDeclaringType();
      if (type == null) continue;
      List<CtStatement> stmts = MethodBodies.topLevelStatements(method);
      // Keep at least one statement so methods stay compilable more often
      if (stmts.size() < 2) continue;
      for (int i = 0; i < stmts.size(); i++) {
        all.add(
            Mutation.delete(
                name(), type.getQualifiedName(), MethodBodies.signature(method), i));
      }
    }
    Collections.shuffle(all, rng);
    return all.subList(0, Math.min(limit, all.size()));
  }
}
