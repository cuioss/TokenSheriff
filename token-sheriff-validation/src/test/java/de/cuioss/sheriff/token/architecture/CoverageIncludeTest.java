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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.tools.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
            for (String include : named) {
                if (!matchesClass(pom.resolveSibling("src/main/java"), include)) {
                    unmatched.add(root.relativize(pom) + " -> " + include);
                }
            }
        }

        assertTrue(includes > 0, "no include was found, so nothing was checked");
        assertEquals(List.of(), unmatched, "a coverage include that matches no class gates nothing");
    }

    @Test
    @DisplayName("Should tell an existing class, a nested one and a missing one apart")
    void shouldTellMissingClassApart(@TempDir Path sources) throws Exception {
        Path folder = Files.createDirectories(sources.resolve("org/example"));
        Files.writeString(folder.resolve("Outer.java"), """
                package org.example;

                /** Once held a record Removed(int a). */
                public final class Outer {
                    /* record Commented(int a) { } */
                    static final String TEXT = "record Quoted(int a) { }";
                    record Nested(int a) { enum Deep { ONE } }
                }
                """);
        Files.writeString(folder.resolve("Moved.java"), "package org.elsewhere; final class Moved { }");
        Files.writeString(folder.resolve("Unnamed.java"), "final class Unnamed { }");

        assertAll("the forms an include takes",
                () -> assertFalse(matchesClass(sources, "org.example.Moved"), "it declares another package"),
                () -> assertFalse(matchesClass(sources, "org.example.Unnamed"), "it declares no package"),
                () -> assertTrue(matchesClass(sources, "org.example.Outer")),
                () -> assertTrue(matchesClass(sources, "org.example.Outer.Nested")),
                () -> assertTrue(matchesClass(sources, "org.example.Outer.Nested.Deep")),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Deep"), "it is nested in Nested"),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Renamed")),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Removed"), "a word of the Javadoc"),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Commented"), "a comment"),
                () -> assertFalse(matchesClass(sources, "org.example.Outer.Quoted"), "a string"),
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
    private static boolean matchesClass(Path sources, String include) throws IOException {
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
        CompilationUnitTree source = parsed(file);
        if (!String.join(".", segments.subList(0, outer)).equals(Objects.toString(source.getPackageName(), ""))) {
            return false;
        }
        List<? extends Tree> declared = source.getTypeDecls();
        for (String type : segments.subList(outer, segments.size())) {
            Optional<ClassTree> found = declared.stream().filter(ClassTree.class::isInstance).map(ClassTree.class::cast)
                    .filter(candidate -> candidate.getSimpleName().contentEquals(type)).findFirst();
            if (found.isEmpty()) {
                return false;
            }
            declared = found.get().getMembers();
        }
        return true;
    }

    /** A source file as the compiler reads it: a comment or a string declares nothing. */
    private static CompilationUnitTree parsed(Path file) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(problems, null, StandardCharsets.UTF_8)) {
            JavacTask task = (JavacTask) compiler.getTask(null, files, problems, List.of("-proc:none"), null,
                    files.getJavaFileObjects(file));
            return task.parse().iterator().next();
        }
    }
}
