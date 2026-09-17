package com.hapr.ast;

import java.util.List;
import java.util.Random;
import spoon.reflect.CtModel;

public interface MutationOperator {
  String name();

  List<Mutation> propose(CtModel model, Random rng, int limit);
}
