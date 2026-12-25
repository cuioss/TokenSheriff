/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.architecture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every class a JaCoCo rule names exists. JaCoCo evaluates no limit for an include that matches no class and
 * reports the coverage checks as met, so a renamed or misspelled class would leave its gate without a word.
 * <p>
 * The includes are read from the {@code pom.xml} of every module and looked up in the module's main sources, so
 * the check does not depend on what is compiled when it runs.
 */
@DisplayName("Coverage includes name existing classes")
class CoverageIncludeTest {

    private static final Pattern TYPE_NAME = Pattern.compile("[A-Z]\\w*");

    @Test
    @DisplayName("Should find a class for every include of every module")
    void shouldFindAClassForEveryInclude() throws Exception {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        List<String> unmatched = new ArrayList<>();
        int includes = 0;
        for (Path pom : poms(root)) {
            List<String> named = ruleIncludes(pom);
            includes += named.size();
            named.stream().filter(include -> !matchesClass(pom.resolveSibling("src/main/java"), include))
                    .map(include -> root.relativize(pom) + " -> " + include).forEach(unmatched::add);
        }

        assertTrue(includes > 0, "no include was found, so nothing was checked");
        assertEquals(List.of(), unmatched, "a coverage include that matches no class gates nothing");
    }

    @Test
    @DisplayName("Should tell an existing class, a nested one and a missing one apart")
    void shouldTellMissingClassApart(@TempDir Path sources) throws Exception {
        Path folder = Files.createDirectories(sources.resolve("org/example"));
        Files.writeString(folder.resolve("Outer.java"), "public final class Outer { record Nested(int a) { } }");

        assertAll("the forms an include takes",
                () -> assertTrue(matchesClass(sources, "org.example.Outer")),
                () -> assertTrue(matchesClass(sources, "org.example.Outer.Nested")),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Renamed")),
                () -> assertFalse(matchesClass(sources, "org.example.Outre")),
                () -> assertFalse(matchesClass(sources, "org.elsewhere.Outer")),
                () -> assertFalse(matchesClass(sources, "org/example/Outer"), "JaCoCo matches dotted names only"));
    }

    private static List<Path> poms(Path root) throws IOException {
        try (Stream<Path> files = Files.find(root, 3, (path, attributes) -> path.endsWith("pom.xml")
                     && !root.relativize(path).startsWith(".plan"))) {
            return files.sorted().toList();
        }
    }

    /** The includes of the rules of a {@code check} goal; those of an agent or a report select no class to gate. */
    private static List<String> ruleIncludes(Path pom) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document document = factory.newDocumentBuilder().parse(pom.toFile());
        List<String> includes = new ArrayList<>();
        NodeList rules = document.getElementsByTagName("rule");
        for (int rule = 0; rule < rules.getLength(); rule++) {
            NodeList named = ((Element) rules.item(rule)).getElementsByTagName("include");
            for (int index = 0; index < named.getLength(); index++) {
                includes.add(named.item(index).getTextContent().strip());
            }
        }
        return includes;
    }

    /** Whether a dotted name, {@code package.Outer} or {@code package.Outer.Nested}, is declared in the sources. */
    private static boolean matchesClass(Path sources, String include) {
        List<String> segments = List.of(include.split("\\."));
        int outer = 0;
        while (outer < segments.size() && !TYPE_NAME.matcher(segments.get(outer)).matches()) {
            outer++;
        }
        if (outer == segments.size()) {
            return false;
        }
        Path file = sources.resolve(String.join("/", segments.subList(0, outer + 1)) + ".java");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        String source = String.join("\n", RequirementIdSources.readLines(file));
        return segments.subList(outer, segments.size()).stream().allMatch(type ->
                Pattern.compile("\\b(?:class|record|enum|interface)\\s+" + type + "\\b").matcher(source).find());
    }
}
