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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

import static de.cuioss.sheriff.token.architecture.RequirementIdSources.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Keeps the requirement ids of every registered prefix sequential and resolvable.
 * <p>
 * Each registered prefix owns one requirements document in which its ids are defined by anchor
 * lines of the form {@code [#PREFIX-N]} or {@code [#PREFIX-N.M]}. Five checks guard them:
 * <ol>
 * <li><b>Monotonic order</b> - in document order the top-level ids run 1, 2, 3, ... N with no gap
 * and no reversal, and every sub-id {@code N.M} sits under its parent {@code N} with {@code M}
 * running 1, 2, ... in order. A sub-id written with an explicit zero sub-number is never valid.</li>
 * <li><b>No dangling reference</b> - every id token found in the repository's documentation,
 * diagrams and sources resolves to a definition. Both endpoints of a range token (a first id, two
 * periods and a last number) must resolve, and an explicit zero sub-number never resolves.</li>
 * <li><b>No duplicate definition</b> - every id is defined once, and only in its prefix's own
 * requirements document.</li>
 * <li><b>Resolving links</b> - a link to any document of the repository, or a local one with the document
 * omitted, whose fragment names an id must spell an anchor of the document it links to exactly, not merely
 * name an id defined somewhere.</li>
 * <li><b>No prefix-less shorthand</b> - a separator and a number following an id in the same list
 * (an id, a comma and {@code -NN}), on the same line or wrapped onto the next, names an id no other
 * check can see, so it is a violation. {@link RequirementIdNotationTest} holds the notations it sees.</li>
 * </ol>
 * The "Former identifiers" section of a requirements document (from the {@code [#former-identifiers]}
 * anchor to the next level-2 heading) lists ids that no longer exist by design and is excluded from
 * every check.
 * <p>
 * The sweep reads AsciiDoc and Markdown documentation, Java sources and SVG diagrams, whose text
 * labels carry ids and id ranges. Every other file kind is excluded: build descriptors, configuration,
 * scripts and binary assets carry no requirement ids, and the excluded directories hold build output,
 * version-control metadata, planning state, dependencies and tool configuration that the repository's
 * requirements do not govern.
 * <p>
 * The predicate tests that exercise these checks on in-memory input live in
 * {@link RequirementIdSourcesTest}; this class keeps the repository sweep and the test of the sweep's
 * per-file collection.
 * <p>
 * This file and {@link RequirementIdSources} never contain a literal requirement id. Every sample id
 * is composed at runtime from a prefix and a number, the same technique
 * {@link DocumentedPackagePatternTest} uses for its ellipsis glyph: the repository sweep scans
 * {@code .java} files, so a literal sample would make this test report itself.
 */
class RequirementIdIntegrityTest {

    private static final Set<String> SCANNED_EXTENSIONS = Set.of(".adoc", ".md", ".java", ".svg");

    private static final Set<String> EXCLUDED_DIRECTORIES =
            Set.of("target", ".git", ".plan", "node_modules", ".claude", ".github");

    private static Path repositoryRoot;

    private static final Map<RequirementPrefix, List<Definition>> OWN_DEFINITIONS = new EnumMap<>(RequirementPrefix.class);

    private static final Map<RequirementPrefix, List<Definition>> SWEPT_DEFINITIONS = new EnumMap<>(RequirementPrefix.class);

    private static final Map<RequirementPrefix, List<Reference>> SWEPT_REFERENCES = new EnumMap<>(RequirementPrefix.class);

    private static final Map<RequirementPrefix, List<XrefReference>> SWEPT_XREFS = new EnumMap<>(RequirementPrefix.class);

    private static final Map<RequirementPrefix, List<String>> SWEPT_SHORTHANDS = new EnumMap<>(RequirementPrefix.class);

    @BeforeAll
    static void sweepRepository() throws IOException {
        repositoryRoot = resolveRepositoryRoot(Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        assertTrue(Files.isRegularFile(repositoryRoot.resolve("pom.xml")),
                "Repository root did not resolve to a Maven project root (resolved to " + repositoryRoot
                        + "). Refusing to report success: the sweep never ran, so a passing result here "
                        + "would be vacuous rather than evidence that the requirement ids are intact.");
        for (RequirementPrefix prefix : RequirementPrefix.values()) {
            assertTrue(Files.isRegularFile(repositoryRoot.resolve(prefix.document())),
                    "The requirements document of " + prefix + " is missing at " + prefix.document()
                            + ". Refusing to report success: without it no id of the prefix can be checked.");
            OWN_DEFINITIONS.put(prefix, new ArrayList<>());
            SWEPT_DEFINITIONS.put(prefix, new ArrayList<>());
            SWEPT_REFERENCES.put(prefix, new ArrayList<>());
            SWEPT_XREFS.put(prefix, new ArrayList<>());
            SWEPT_SHORTHANDS.put(prefix, new ArrayList<>());
        }
        Files.walkFileTree(repositoryRoot, new SimpleFileVisitor<Path>() {

            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                Path name = directory.getFileName();
                return name != null && EXCLUDED_DIRECTORIES.contains(name.toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (isScanned(file)) {
                    collect(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RequirementPrefix.class)
    @DisplayName("Requirement ids run 1..N in document order, sub-ids under their parent")
    void idsRunSequentiallyInDocumentOrder(RequirementPrefix prefix) {
        List<String> violations = findOrderViolations(prefix.name(), OWN_DEFINITIONS.get(prefix));
        assertNoViolations(prefix, "ids must run 1, 2, 3, ... N in document order with no gap or reversal, "
                + "each sub-id under its parent and numbered 1, 2, ... in order", violations);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RequirementPrefix.class)
    @DisplayName("Every requirement-id reference resolves to a definition")
    void everyReferenceResolves(RequirementPrefix prefix) {
        List<String> violations = findDanglingReferences(prefix.name(), SWEPT_REFERENCES.get(prefix),
                definedIds(OWN_DEFINITIONS.get(prefix)));
        assertNoViolations(prefix, "every reference must name an id defined in " + prefix.document(),
                violations);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RequirementPrefix.class)
    @DisplayName("Every requirement id is defined once, in its own requirements document")
    void everyIdIsDefinedOnce(RequirementPrefix prefix) {
        List<String> violations = findDuplicateDefinitions(prefix.name(), prefix.document(),
                SWEPT_DEFINITIONS.get(prefix));
        assertNoViolations(prefix, "every id must be defined exactly once, in " + prefix.document(), violations);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RequirementPrefix.class)
    @DisplayName("Every xref into a requirements document names an anchor of the linked document")
    void everyXrefResolvesAgainstItsTarget(RequirementPrefix prefix) {
        assertFalse(SWEPT_XREFS.values().stream().allMatch(List::isEmpty),
                "The sweep found no xref into any requirements document. Refusing to report success: the "
                        + "documentation links its requirements by xref, so an empty sweep means the parser missed them.");
        List<String> violations = findUnresolvedXrefs(prefix.name(), SWEPT_XREFS.get(prefix),
                RequirementIdIntegrityTest::readRepositoryDocument);
        assertNoViolations(prefix, "every xref fragment must be an anchor of the document the xref links to",
                violations);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(RequirementPrefix.class)
    @DisplayName("No prefix-less shorthand follows a requirement id")
    void noPrefixLessShorthand(RequirementPrefix prefix) {
        assertNoViolations(prefix, "every id in a list must carry its prefix", SWEPT_SHORTHANDS.get(prefix));
    }

    @Test
    @DisplayName("A range label in a swept SVG file is collected and checked at both endpoints")
    void svgRangeLabelChecksBothEndpoints(@TempDir Path temporary) throws Exception {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "3"));
        Path diagram = temporary.resolve("diagram.svg");
        Files.writeString(diagram, String.join("\n", "<svg>",
                "  <text x=\"450\" y=\"156\" class=\"item-c\">" + id(SAMPLE_PREFIX, "1") + "..3</text>",
                "  <text x=\"450\" y=\"212\" class=\"item-c\">" + id(SAMPLE_PREFIX, "2") + "..9</text>", "</svg>"));

        List<Reference> collected = scanFile("doc/diagram.svg", readLines(diagram))
                .get(RequirementPrefix.valueOf(SAMPLE_PREFIX)).references();
        List<String> violations = findDanglingReferences(SAMPLE_PREFIX, collected, defined);

        assertAll("the sweep's per-file collection reads SVG text labels like any other reference",
                () -> assertTrue(isScanned(diagram), "SVG diagrams are swept"),
                () -> assertEquals(4, collected.size(), () -> "both ranges yield both endpoints, got " + collected),
                () -> assertEquals(1, violations.size(), () -> "only the undefined end dangles, got " + violations),
                () -> assertTrue(violations.getFirst().contains(id(SAMPLE_PREFIX, "9")),
                        () -> "the dangling end is named, got " + violations));
    }

    private static void assertNoViolations(RequirementPrefix prefix, String rule, List<String> violations) {
        assertTrue(violations.isEmpty(),
                () -> prefix + " requirement ids: " + rule + ". " + violations.size() + " violation(s) found:"
                        + System.lineSeparator()
                        + String.join(System.lineSeparator(), violations));
    }

    private static boolean isScanned(Path file) {
        String name = file.getFileName().toString();
        return SCANNED_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    private static List<String> readRepositoryDocument(String relativePath) {
        Path document = repositoryRoot.resolve(relativePath);
        return Files.isRegularFile(document) ? readLines(document) : null;
    }

    private static void collect(Path file) {
        String source = repositoryRoot.relativize(file).toString().replace('\\', '/');
        scanFile(source, readLines(file)).forEach((prefix, scan) -> {
            SWEPT_DEFINITIONS.get(prefix).addAll(scan.definitions());
            if (prefix.document().equals(source)) {
                OWN_DEFINITIONS.get(prefix).addAll(scan.definitions());
            }
            SWEPT_REFERENCES.get(prefix).addAll(scan.references());
            SWEPT_XREFS.get(prefix).addAll(scan.xrefs());
            SWEPT_SHORTHANDS.get(prefix).addAll(scan.shorthands());
        });
    }
}
