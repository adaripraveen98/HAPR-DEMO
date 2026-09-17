package com.hapr.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import spoon.reflect.code.CtReturn;
import spoon.reflect.code.CtVariableRead;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtType;
import spoon.reflect.visitor.filter.TypeFilter;

/**
 * Negate {@code return &lt;var&gt;;} → {@code return -&lt;var&gt;;} for any return of a bare variable.
 */
public final class ReturnNegationOperator implements MutationOperator {
  @Override
  public String name() {
    return "return-negation";
  }

  @Override
  public List<Mutation> propose(CtModel model, Random rng, int limit) {
    List<Mutation> all = new ArrayList<>();
    for (CtMethod<?> method : MethodBodies.publicMethods(model)) {
      CtType<?> type = method.getDeclaringType();
      if (type == null || method.getBody() == null) continue;
      List<CtReturn<?>> returns =
          method.getBody().getElements(new TypeFilter<>(CtReturn.class));
      for (int i = 0; i < returns.size(); i++) {
        CtReturn<?> ret = returns.get(i);
        if (ret.getReturnedExpression() instanceof CtVariableRead<?>) {
          // statementIndex encodes the ordinal among all returns in the method body
          all.add(
              Mutation.negateReturn(
                  name(), type.getQualifiedName(), MethodBodies.signature(method), i));
        }
      }
    }
    Collections.shuffle(all, rng);
    return all.subList(0, Math.min(limit, all.size()));
  }
}
