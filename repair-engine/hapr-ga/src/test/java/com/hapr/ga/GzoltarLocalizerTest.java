package com.hapr.ga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GzoltarLocalizerTest {

  @Test
  void parseOchiaiEntriesIncludesScores(@TempDir Path dir) throws Exception {
    Path csv = dir.resolve("ochiai.ranking.csv");
    Files.writeString(
        csv,
        """
            name;suspiciousness_value
            org.apache.commons.cli$Util#stripLeadingHyphens(java.lang.String):42;0.7071067811865475
            org.apache.commons.cli$Util#stripLeadingHyphens(java.lang.String):43;0.5
            """);
    List<GzoltarLocalizer.ScoredEntry> entries = GzoltarLocalizer.parseOchiaiEntries(csv, 5);
    assertEquals(2, entries.size());
    assertEquals(0.7071067811865475, entries.get(0).suspiciousness(), 1e-9);
    assertTrue(entries.get(0).name().contains("Util"));
  }

  @Test
  void parseOchiaiRankingExtractsClasses(@TempDir Path dir) throws Exception {
    Path csv = dir.resolve("ochiai.ranking.csv");
    Files.writeString(
        csv,
        """
            name;suspiciousness_value
            com.hapr.toy.MathUtils#abs(int):12;1.0
            com.hapr.toy.MathUtils#abs(int):13;0.8
            com.other.Helper$Inner#foo():1;0.1
            """);
    List<String> classes = GzoltarLocalizer.parseOchiaiClasses(csv, 5);
    assertEquals(List.of("com.hapr.toy.MathUtils", "com.other.Helper.Inner"), classes);
  }

  @Test
  void parseOchiaiRankingHandlesGzoltarDollarPackageSeparator(@TempDir Path dir) throws Exception {
    Path csv = dir.resolve("ochiai.ranking.csv");
    Files.writeString(
        csv,
        """
            name;suspiciousness_value
            com.hapr.toy$MathUtils#abs(int):13;0.7
            com.hapr.toy$MathUtils#abs(int):10;0.5
            """);
    List<String> classes = GzoltarLocalizer.parseOchiaiClasses(csv, 5);
    assertEquals(List.of("com.hapr.toy.MathUtils"), classes);
  }

  @Test
  void injectProfileIsIdempotent(@TempDir Path dir) throws Exception {
    Path pom = dir.resolve("pom.xml");
    Files.writeString(
        pom,
        """
            <?xml version="1.0"?>
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>x</groupId>
              <artifactId>y</artifactId>
              <version>1</version>
            </project>
            """);
    GzoltarLocalizer.injectGzoltarProfile(pom, false, dir, false);
    String once = Files.readString(pom);
    assertTrue(once.contains("hapr-gzoltar"));
    assertTrue(once.contains("JUnitListener"));
    GzoltarLocalizer.injectGzoltarProfile(pom, false, dir, false);
    assertEquals(once, Files.readString(pom));
  }

  @Test
  void injectJupiterProfileAddsAutodetectAndSkipsJunit4Listener(@TempDir Path dir)
      throws Exception {
    Path pom = dir.resolve("pom.xml");
    Files.writeString(
        pom,
        """
            <?xml version="1.0"?>
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>x</groupId>
              <artifactId>y</artifactId>
              <version>1</version>
              <dependencies>
                <dependency>
                  <groupId>org.junit.jupiter</groupId>
                  <artifactId>junit-jupiter</artifactId>
                  <version>5.10.2</version>
                </dependency>
              </dependencies>
            </project>
            """);
    assertTrue(GzoltarLocalizer.usesJUnitJupiter(pom));
    GzoltarLocalizer.injectGzoltarProfile(pom, true, dir, false);
    String xml = Files.readString(pom);
    assertTrue(xml.contains("com.gzoltar.agent"));
    assertTrue(xml.contains("junit.jupiter.extensions.autodetection.enabled"));
    assertTrue(xml.contains("GzoltarJupiterExtension"));
    assertTrue(xml.contains("-javaagent:"));
    assertFalse(xml.contains("JUnitListener"));
  }

  @Test
  void installJupiterBridgeWritesExtensionAndServiceFile(@TempDir Path dir) throws Exception {
    GzoltarLocalizer.installJupiterBridge(dir);
    Path java =
        dir.resolve("src/test/java/com/hapr/gzoltar/GzoltarJupiterExtension.java");
    Path svc =
        dir.resolve(
            "src/test/resources/META-INF/services/org.junit.jupiter.api.extension.Extension");
    Path props = dir.resolve("src/test/resources/junit-platform.properties");
    assertTrue(Files.isRegularFile(java));
    assertTrue(Files.readString(java).contains("UnknownError"));
    assertTrue(Files.readString(java).contains("$gzoltarAccess"));
    assertEquals("com.hapr.gzoltar.GzoltarJupiterExtension\n", Files.readString(svc));
    assertTrue(Files.readString(props).contains("autodetection.enabled=true"));
  }
}
