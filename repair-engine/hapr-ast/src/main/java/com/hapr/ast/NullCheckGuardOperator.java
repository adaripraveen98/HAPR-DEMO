package com.hapr.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtParameter;
import spoon.reflect.declaration.CtType;
import spoon.reflect.reference.CtTypeReference;

/**
 * Classical APR operator: insert a null-guard at the start of a method for a reference parameter.
 * Fixes NPE-style bugs such as Defects4J Cli-5 without relying on the LLM.
 */
public final class NullCheckGuardOperator implements MutationOperator {
  @Override
  public String name() {
    return "null-check-guard";
  }

  @Override
  public List<Mutation> propose(CtModel model, Random rng, int limit) {
    List<Mutation> all = new ArrayList<>();
    for (CtMethod<?> method : MethodBodies.publicMethods(model)) {
      CtType<?> type = method.getDeclaringType();
      if (type == null || method.getBody() == null) continue;
      CtTypeReference<?> ret = method.getType();
      boolean returnsRef =
          ret != null
              && !ret.isPrimitive()
              && !"void".equals(ret.getSimpleName());
      boolean isVoid = ret != null && "void".equals(ret.getSimpleName());
      if (!returnsRef && !isVoid) {
        // Skip primitive-return methods — a null return would not type-check.
        continue;
      }
      String bodyText = method.getBody().toString();
      for (CtParameter<?> param : method.getParameters()) {
        CtTypeReference<?> pType = param.getType();
        if (pType == null || pType.isPrimitive()) continue;
        String pname = param.getSimpleName();
        if (bodyText.contains(pname + " == null") || bodyText.contains(pname + "==null")) {
          continue;
        }
        String guard =
            returnsRef
                ? "if (" + pname + " == null) { return null; }"
                : "if (" + pname + " == null) { return; }";
        // insertAfterIndex = -1 means insert at method start (handled in MutationApplier).
        all.add(
            Mutation.insert(
                name(),
                type.getQualifiedName(),
                MethodBodies.signature(method),
                -1,
                guard));
      }
    }
    Collections.shuffle(all, rng);
    return all.subList(0, Math.min(limit, all.size()));
  }
}
