package com.hapr.ast;

import java.util.ArrayList;
import java.util.List;
import spoon.reflect.CtModel;
import spoon.reflect.code.CtStatement;
import spoon.reflect.declaration.CtMethod;
import spoon.reflect.declaration.CtType;

final class MethodBodies {
  private MethodBodies() {}

  static List<CtMethod<?>> publicMethods(CtModel model) {
    List<CtMethod<?>> methods = new ArrayList<>();
    for (CtType<?> type : model.getAllTypes()) {
      for (CtMethod<?> method : type.getMethods()) {
        if (method.getBody() != null && !method.isAbstract()) {
          methods.add(method);
        }
      }
    }
    return methods;
  }

  static String signature(CtMethod<?> method) {
    return method.getSignature();
  }

  static List<CtStatement> topLevelStatements(CtMethod<?> method) {
    if (method.getBody() == null) {
      return List.of();
    }
    return new ArrayList<>(method.getBody().getStatements());
  }

  static CtMethod<?> findMethod(CtModel model, String typeName, String methodSignature) {
    for (CtType<?> type : model.getAllTypes()) {
      if (!typeName.equals(type.getQualifiedName())) {
        continue;
      }
      for (CtMethod<?> method : type.getMethods()) {
        if (methodSignature.equals(method.getSignature())) {
          return method;
        }
      }
    }
    throw new IllegalArgumentException("Method not found: " + typeName + "#" + methodSignature);
  }
}
