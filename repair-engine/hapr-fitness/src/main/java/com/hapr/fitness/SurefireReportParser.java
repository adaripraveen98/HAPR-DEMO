package com.hapr.fitness;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class SurefireReportParser {
  private SurefireReportParser() {}

  public static final class SuiteResult {
    public final Set<String> passing = new LinkedHashSet<>();
    public final Set<String> failing = new LinkedHashSet<>();

    public int total() {
      return passing.size() + failing.size();
    }
  }

  public static SuiteResult parse(Path projectRoot) throws Exception {
    Path reports = projectRoot.resolve("target/surefire-reports");
    SuiteResult result = new SuiteResult();
    if (!Files.isDirectory(reports)) {
      return result;
    }
    try (Stream<Path> files = Files.list(reports)) {
      files
          .filter(p -> p.getFileName().toString().startsWith("TEST-") && p.toString().endsWith(".xml"))
          .forEach(p -> parseFile(p, result));
    }
    return result;
  }

  private static void parseFile(Path xml, SuiteResult result) {
    try {
      Document doc =
          DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.toFile());
      NodeList cases = doc.getElementsByTagName("testcase");
      for (int i = 0; i < cases.getLength(); i++) {
        Element tc = (Element) cases.item(i);
        String classname = tc.getAttribute("classname");
        String name = tc.getAttribute("name");
        String id = classname + "#" + name;
        boolean failed =
            tc.getElementsByTagName("failure").getLength() > 0
                || tc.getElementsByTagName("error").getLength() > 0;
        if (failed) {
          result.failing.add(id);
        } else {
          result.passing.add(id);
        }
      }
    } catch (Exception e) {
      throw new RuntimeException("Failed to parse " + xml + ": " + e.getMessage(), e);
    }
  }
}
