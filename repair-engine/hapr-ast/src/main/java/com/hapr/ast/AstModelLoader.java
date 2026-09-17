package com.hapr.ast;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import spoon.Launcher;
import spoon.reflect.CtModel;
import spoon.reflect.declaration.CtType;
import spoon.support.compiler.FileSystemFolder;

public final class AstModelLoader {
  private AstModelLoader() {}

  public static CtModel load(Path projectRoot) {
    return load(projectRoot, "src/main/java");
  }

  public static CtModel load(Path projectRoot, String sourceRootRelative) {
    Path sources = projectRoot.resolve(sourceRootRelative);
    if (!Files.isDirectory(sources)) {
      throw new IllegalArgumentException(
          "No source root '" + sourceRootRelative + "' under " + projectRoot);
    }
    Launcher launcher = new Launcher();
    launcher.getEnvironment().setComplianceLevel(17);
    launcher.getEnvironment().setNoClasspath(true);
    launcher.getEnvironment().setAutoImports(true);
    launcher.getEnvironment().setCommentEnabled(true);
    launcher.addInputResource(new FileSystemFolder(sources.toFile()));
    launcher.buildModel();
    return launcher.getModel();
  }

  public static List<String> listSourceFiles(Path projectRoot) throws IOException {
    return listSourceFiles(projectRoot, "src/main/java");
  }

  public static List<String> listSourceFiles(Path projectRoot, String sourceRootRelative)
      throws IOException {
    Path sources = projectRoot.resolve(sourceRootRelative);
    List<String> files = new ArrayList<>();
    try (var walk = Files.walk(sources)) {
      walk.filter(p -> p.toString().endsWith(".java"))
          .forEach(p -> files.add(sources.relativize(p).toString().replace('\\', '/')));
    }
    return files;
  }

  public static CtType<?> findType(CtModel model, String qualifiedName) {
    return model.getAllTypes().stream()
        .filter(t -> qualifiedName.equals(t.getQualifiedName()))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Type not found: " + qualifiedName));
  }
}
