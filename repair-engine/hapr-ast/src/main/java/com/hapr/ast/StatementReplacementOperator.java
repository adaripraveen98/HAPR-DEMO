package com.hapr.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import spoon.reflect.code.CtStatement;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtType;

public final class StatementReplacementOperator implements MutationOperator {
  @Override
  public String name() {
    return "statement-replacement";
  }

  @Override
  public List<Mutation> propose(CtModel model, Random rng, int limit) {
    List<Mutation> all = new ArrayList<>();
    for (CtMethod<?> method : MethodBodies.publicMethods(model)) {
      CtType<?> type = method.getDeclaringType();
      if (type == null) continue;
      List<CtStatement> stmts = MethodBodies.topLevelStatements(method);
      if (stmts.size() < 2) continue;
      for (int i = 0; i < stmts.size(); i++) {
        for (int j = 0; j < stmts.size(); j++) {
          if (i == j) continue;
          all.add(
              Mutation.replace(
                  name(),
                  type.getQualifiedName(),
                  MethodBodies.signature(method),
                  i,
                  stmts.get(j).toString()));
        }
      }
    }
    Collections.shuffle(all, rng);
    return all.subList(0, Math.min(limit, all.size()));
  }
}
