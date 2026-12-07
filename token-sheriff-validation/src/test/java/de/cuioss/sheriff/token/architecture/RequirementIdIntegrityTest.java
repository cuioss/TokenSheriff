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
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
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
 * <li><b>Resolving xrefs</b> - an {@code xref:} to a requirements document whose fragment names an
 * id must name an anchor of the document it links to, not merely an id defined somewhere.</li>
 * <li><b>No prefix-less shorthand</b> - a separator and a number following an id in the same list
 * (an id, a comma and {@code -NN}) names an id no other check can see, so it is a violation.</li>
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
    @DisplayName("The order check accepts 1..N with sub-ids and rejects gaps, reversals and misplaced sub-ids")
    void orderPredicateDiscriminates() {
        assertAll("sequential orders are clean",
                () -> assertTrue(findOrderViolations(SAMPLE_PREFIX, definitions("1", "2", "2.1", "2.2", "3"))
                        .isEmpty(), "1, 2, 2.1, 2.2, 3 is sequential"),
                () -> assertTrue(findOrderViolations(SAMPLE_PREFIX, definitions("1")).isEmpty(),
                        "a single id 1 is sequential"));

        assertAll("broken orders are violations",
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "2", "4")).isEmpty(),
                        "a gap is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "3", "2")).isEmpty(),
                        "a reversal is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("2", "3")).isEmpty(),
                        "a sequence not starting at 1 is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "2", "1.1")).isEmpty(),
                        "a sub-id under the wrong parent is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "1.2")).isEmpty(),
                        "a sub-id numbering gap is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "1.2", "1.1")).isEmpty(),
                        "a sub-id reversal is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1", "1")).isEmpty(),
                        "a repeated id is a violation"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("0.1", "1", "2", "3")).isEmpty(),
                        "a sub-id of parent number 0 ahead of any top-level id is not under a parent"),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, List.of()).isEmpty(),
                        "a document defining no id is a violation, not a vacuous pass"));
    }

    @Test
    @DisplayName("The order check rejects an explicit zero sub-id and accepts sub-ids numbered from 1")
    void orderPredicateRejectsZeroSubId() {
        List<String> zeroSubIdViolations = findOrderViolations(SAMPLE_PREFIX, definitions("1", "1.0"));

        assertAll("an explicit zero sub-id is not the top-level id",
                () -> assertNotEquals(RequirementId.topLevel(1), definitions("1.0").getFirst().id(),
                        "an explicit zero sub-id is parsed apart from the top-level id"),
                () -> assertFalse(zeroSubIdViolations.isEmpty(), "an explicit zero sub-id is a violation"),
                () -> assertTrue(zeroSubIdViolations.getFirst().contains("zero sub-number"),
                        () -> "the violation names the zero sub-number, got " + zeroSubIdViolations),
                () -> assertFalse(findOrderViolations(SAMPLE_PREFIX, definitions("1.0", "1")).isEmpty(),
                        "an explicit zero sub-id ahead of its parent is a violation"),
                () -> assertTrue(findOrderViolations(SAMPLE_PREFIX, definitions("1", "1.1")).isEmpty(),
                        "the neighbouring sub-id 1 is sequential"));
    }

    @Test
    @DisplayName("The order check rejects the pre-renumbering VALIDATION, COMMONS and CLIENT orders")
    void orderPredicateRejectsPreRenumberingOrders() {
        List<Definition> formerValidationOrder =
                definitions("1", "2", "3", "4", "5", "6", "7", "8", "12", "13", "14", "9", "10");
        List<Definition> formerCommonsOrder = definitions("1", "2", "3", "4", "17", "5", "6", "7", "8", "9",
                "10", "11", "12", "16", "13", "14", "15");
        List<Definition> formerClientOrder = definitions("1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
                "11", "12", "13", "14", "23", "24", "25", "27", "29", "15", "16", "17", "18", "19", "20", "28",
                "30", "21", "22", "26");

        List<String> validationViolations = findOrderViolations(RequirementPrefix.VALIDATION.name(),
                formerValidationOrder);
        List<String> commonsViolations = findOrderViolations(RequirementPrefix.COMMONS.name(), formerCommonsOrder);
        List<String> clientViolations = findOrderViolations(RequirementPrefix.CLIENT.name(), formerClientOrder);

        assertAll("the former orders are not sequential",
                () -> assertFalse(validationViolations.isEmpty(), "... 8, 12 ... is not sequential"),
                () -> assertTrue(validationViolations.getFirst().contains(id(RequirementPrefix.VALIDATION.name(), "12")),
                        () -> "the first violation is the jump from 8 to 12, got " + validationViolations),
                () -> assertFalse(commonsViolations.isEmpty(), "... 4, 17 ... is not sequential"),
                () -> assertTrue(commonsViolations.getFirst().contains(id(RequirementPrefix.COMMONS.name(), "17")),
                        () -> "the first violation is the jump from 4 to 17, got " + commonsViolations),
                () -> assertFalse(clientViolations.isEmpty(), "... 14, 23 ... is not sequential"),
                () -> assertTrue(clientViolations.getFirst().contains(id(RequirementPrefix.CLIENT.name(), "23")),
                        () -> "the first violation is the jump from 14 to 23, got " + clientViolations));
    }

    @Test
    @DisplayName("The reference check resolves defined ids and reports dangling ids and sub-ids")
    void danglingPredicateDiscriminates() {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "2.1"));

        assertAll("defined references are clean",
                () -> assertTrue(dangling("see " + id(SAMPLE_PREFIX, "2") + " and " + id(SAMPLE_PREFIX, "2.1"),
                        defined).isEmpty(), "defined ids and sub-ids resolve"),
                () -> assertTrue(dangling("| " + id(SAMPLE_PREFIX, "1") + "..2 | transport", defined).isEmpty(),
                        "a range whose both endpoints are defined resolves"),
                () -> assertTrue(dangling("| " + id(SAMPLE_PREFIX, "2") + ".. | open", defined).isEmpty(),
                        "two periods without a last number are no range"),
                () -> assertTrue(dangling("ends with " + id(SAMPLE_PREFIX, "2") + ".", defined).isEmpty(),
                        "a sentence-ending period is not a sub-id"),
                () -> assertTrue(dangling("OTHER" + SAMPLE_PREFIX + SEPARATOR + 99, defined).isEmpty(),
                        "a prefix embedded in a longer word is not a reference"));

        assertAll("undefined references are violations",
                () -> assertFalse(dangling("see " + id(SAMPLE_PREFIX, "99"), defined).isEmpty(),
                        "an undefined id dangles"),
                () -> assertFalse(dangling("see " + id(SAMPLE_PREFIX, "2.7"), defined).isEmpty(),
                        "an undefined sub-id of a defined parent dangles"),
                () -> assertFalse(dangling("see " + id(SAMPLE_PREFIX, "1.1"), defined).isEmpty(),
                        "a sub-id is not resolved by its parent alone"),
                () -> assertFalse(dangling("| " + id(SAMPLE_PREFIX, "1") + "..9 | transport", defined).isEmpty(),
                        "a range with an undefined end dangles although its first id is defined"),
                () -> assertFalse(dangling("| " + id(SAMPLE_PREFIX, "9") + "..2 | transport", defined).isEmpty(),
                        "a range with an undefined first id dangles"));
    }

    @Test
    @DisplayName("The reference check rejects an explicit zero sub-id and accepts sub-ids numbered from 1")
    void danglingPredicateRejectsZeroSubId() {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "2.1"));
        Set<RequirementId> definedWithZeroAnchor = definedIds(definitions("1", "2", "2.0"));

        assertAll("an explicit zero sub-id never resolves",
                () -> assertFalse(dangling("see " + id(SAMPLE_PREFIX, "2.0"), defined).isEmpty(),
                        "an explicit zero sub-id is not read as its top-level parent"),
                () -> assertFalse(dangling("see " + id(SAMPLE_PREFIX, "2.0"), definedWithZeroAnchor).isEmpty(),
                        "an explicit zero sub-id dangles even when a zero-sub-id anchor exists"),
                () -> assertTrue(dangling("see " + id(SAMPLE_PREFIX, "2.1"), defined).isEmpty(),
                        "the neighbouring sub-id 1 resolves"),
                () -> assertTrue(dangling("see " + id(SAMPLE_PREFIX, "2"), defined).isEmpty(),
                        "the plain top-level form resolves"));
    }

    @Test
    @DisplayName("The sub-id range end inherits the parent of its first id")
    void rangeEndInheritsSubIdParent() {
        List<Reference> references = parseReferences(SAMPLE_PREFIX, SAMPLE_DOCUMENT,
                List.of("| " + id(SAMPLE_PREFIX, "2.1") + "..3 |"), new boolean[1]);

        assertEquals(List.of(new RequirementId(2, 1), new RequirementId(2, 3)),
                references.stream().map(Reference::id).toList(),
                "a sub-id range yields both endpoints under the same parent");
    }

    @Test
    @DisplayName("A range label in SVG text is checked at both endpoints")
    void svgRangeLabelChecksBothEndpoints() {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "3"));
        String clean = "<text x=\"450\" y=\"156\" class=\"item-c\">" + id(SAMPLE_PREFIX, "1") + "..3</text>";
        String danglingEnd = "<text x=\"450\" y=\"156\" class=\"item-c\">" + id(SAMPLE_PREFIX, "1") + "..9</text>";

        assertAll("SVG text labels are references like any other",
                () -> assertTrue(isScanned(Path.of("doc", "diagram.svg")), "SVG diagrams are swept"),
                () -> assertTrue(dangling(clean, defined).isEmpty(), "a label range with defined endpoints resolves"),
                () -> assertFalse(dangling(danglingEnd, defined).isEmpty(), "a label range with an undefined end dangles"));
    }

    @Test
    @DisplayName("An xref resolves only against the anchors of the document it links to")
    void xrefPredicateDiscriminates() {
        String target = "doc/sample/requirements.adoc";
        Map<String, List<String>> documents = Map.of(target, List.of(anchor("1"), anchor("2")),
                "doc/other/requirements.adoc", List.of(anchor("7")));
        String source = "doc/sample/guide.adoc";

        List<XrefReference> resolving = parseXrefs(SAMPLE_PREFIX, source,
                List.of("see xref:requirements.adoc#" + id(SAMPLE_PREFIX, "2") + "[the rule]"), new boolean[1]);
        List<XrefReference> wrongDocument = parseXrefs(SAMPLE_PREFIX, source,
                List.of("see xref:../other/requirements.adoc#" + id(SAMPLE_PREFIX, "2") + "[the rule]"), new boolean[1]);
        List<XrefReference> missingDocument = parseXrefs(SAMPLE_PREFIX, source,
                List.of("see xref:../gone/requirements.adoc#" + id(SAMPLE_PREFIX, "1") + "[gone]"), new boolean[1]);

        assertAll("the xref fragment is looked up in the linked document",
                () -> assertEquals(target, resolving.getFirst().target(), "the target resolves against the source"),
                () -> assertTrue(findUnresolvedXrefs(SAMPLE_PREFIX, resolving, documents::get).isEmpty(),
                        "an anchor of the linked document resolves"),
                () -> assertFalse(findUnresolvedXrefs(SAMPLE_PREFIX, wrongDocument, documents::get).isEmpty(),
                        "an id defined elsewhere but not in the linked document is a violation"),
                () -> assertFalse(findUnresolvedXrefs(SAMPLE_PREFIX, missingDocument, documents::get).isEmpty(),
                        "an xref to a document that does not exist is a violation"));
    }

    @Test
    @DisplayName("A prefix-less shorthand after an id in the same list is reported")
    void shorthandPredicateDiscriminates() {
        String shorthand = id(SAMPLE_PREFIX, "3") + ", " + SEPARATOR + "14";

        assertAll("only a separator-led number joined to an id is a shorthand",
                () -> assertFalse(shorthands(shorthand).isEmpty(), "an id, a comma and -NN is a shorthand"),
                () -> assertFalse(shorthands(id(SAMPLE_PREFIX, "3") + " and " + SEPARATOR + "4").isEmpty(),
                        "an id, and, -NN is a shorthand"),
                () -> assertTrue(shorthands(id(SAMPLE_PREFIX, "3") + ", " + id(SAMPLE_PREFIX, "14")).isEmpty(),
                        "a fully prefixed list is clean"),
                () -> assertTrue(shorthands(id(SAMPLE_PREFIX, "3") + " - see below").isEmpty(),
                        "a dash used as punctuation is not a shorthand"),
                () -> assertTrue(shorthands(id(SAMPLE_PREFIX, "3") + ", RFC 9700" + SEPARATOR + "2").isEmpty(),
                        "a separator inside another word is not a shorthand"));
    }

    @Test
    @DisplayName("The repository root resolves from the repository root and from a module directory")
    void repositoryRootResolvesFromModuleAndRoot(@TempDir Path temporary) throws Exception {
        Path root = temporary.resolve("repository");
        Path module = root.resolve("some-module");
        Files.createDirectories(module);
        Files.writeString(root.resolve("pom.xml"), "<project/>");
        Files.writeString(module.resolve("pom.xml"), "<project/>");
        Path document = root.resolve(RequirementPrefix.COMMONS.document());
        Files.createDirectories(document.getParent());
        Files.writeString(document, "= Requirements");

        assertAll("the first directory carrying the repository markers is the root",
                () -> assertEquals(root, resolveRepositoryRoot(root), "invoked from the repository root"),
                () -> assertEquals(root, resolveRepositoryRoot(module), "invoked from a module directory"));
    }

    @Test
    @DisplayName("Without any directory carrying the markers the root falls back to the start directory")
    void repositoryRootFallsBackToStart(@TempDir Path temporary) throws Exception {
        Path start = temporary.resolve("unmarked").resolve("module");
        Files.createDirectories(start);
        Files.writeString(start.resolve("pom.xml"), "<project/>");

        Path resolved = resolveRepositoryRoot(start.resolve("..").resolve("module"));

        assertAll("the normalized start is returned and the setup check then refuses it",
                () -> assertEquals(start, resolved, "no ancestor carries a requirements document"),
                () -> assertFalse(Files.isRegularFile(resolved.resolve(RequirementPrefix.COMMONS.document())),
                        "the fallback is not mistaken for a repository root"));
    }

    @Test
    @DisplayName("The duplicate check reports a repeated anchor and an anchor outside the owning document")
    void duplicatePredicateDiscriminates() {
        Definition first = definition("1", SAMPLE_DOCUMENT);
        Definition second = definition("2", SAMPLE_DOCUMENT);

        assertAll("single anchors in the owning document are clean",
                () -> assertTrue(findDuplicateDefinitions(SAMPLE_PREFIX, SAMPLE_DOCUMENT, List.of(first, second))
                        .isEmpty(), "distinct anchors in the owning document are clean"));

        assertAll("duplicate and foreign anchors are violations",
                () -> assertFalse(findDuplicateDefinitions(SAMPLE_PREFIX, SAMPLE_DOCUMENT,
                                List.of(first, second, definition("2", SAMPLE_DOCUMENT))).isEmpty(),
                        "an anchor defined twice is a violation"),
                () -> assertFalse(findDuplicateDefinitions(SAMPLE_PREFIX, SAMPLE_DOCUMENT,
                                List.of(first, definition("2", "sample/other.adoc"))).isEmpty(),
                        "an anchor outside the owning document is a violation"));
    }

    @Test
    @DisplayName("The former-identifiers section is excluded from definitions and references")
    void formerIdentifiersRegionIsExcluded() {
        List<String> lines = List.of(
                anchor("1"),
                "=== " + id(SAMPLE_PREFIX, "1") + ": first",
                "== Traceability",
                FORMER_IDENTIFIERS_ANCHOR,
                "== Former identifiers",
                "| " + id(SAMPLE_PREFIX, "99") + " | " + id(SAMPLE_PREFIX, "1"),
                anchor("98"),
                "== Appendix",
                anchor("2"));

        boolean[] excluded = formerIdentifiersMask(lines);
        List<Definition> parsedDefinitions = parseDefinitions(SAMPLE_PREFIX, SAMPLE_DOCUMENT, lines, excluded);
        List<Reference> parsedReferences = parseReferences(SAMPLE_PREFIX, SAMPLE_DOCUMENT, lines, excluded);

        assertAll("the region ends at the next level-2 heading",
                () -> assertEquals(List.of(RequirementId.topLevel(1), RequirementId.topLevel(2)),
                        parsedDefinitions.stream().map(Definition::id).toList(),
                        "anchors inside the region are not definitions; anchors after it are"),
                () -> assertTrue(parsedReferences.stream().noneMatch(reference -> reference.id().number() >= 98),
                        "ids inside the region are not references"),
                () -> assertTrue(findOrderViolations(SAMPLE_PREFIX, parsedDefinitions).isEmpty(),
                        "the region does not break the order of the surrounding definitions"));
    }

    private static void assertNoViolations(RequirementPrefix prefix, String rule, List<String> violations) {
        assertTrue(violations.isEmpty(),
                () -> prefix + " requirement ids: " + rule + ". " + violations.size() + " violation(s) found:"
                        + System.lineSeparator()
                        + String.join(System.lineSeparator(), violations));
    }

    private static List<String> shorthands(String line) {
        return findShorthands(SAMPLE_PREFIX, SAMPLE_DOCUMENT, List.of(line), new boolean[1]);
    }

    private static boolean isScanned(Path file) {
        String name = file.getFileName().toString();
        return SCANNED_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    private static List<String> readLines(Path file) {
        try {
            return Arrays.asList(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\n", -1));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file
                    + " during the requirement-id sweep; skipping it would leave the file unchecked", e);
        }
    }

    private static List<String> readRepositoryDocument(String relativePath) {
        Path document = repositoryRoot.resolve(relativePath);
        return Files.isRegularFile(document) ? readLines(document) : null;
    }

    private static void collect(Path file) {
        List<String> lines = readLines(file);
        String source = repositoryRoot.relativize(file).toString().replace('\\', '/');
        boolean isRequirementsDocument = Arrays.stream(RequirementPrefix.values())
                .anyMatch(prefix -> prefix.document().equals(source));
        boolean[] excluded = isRequirementsDocument ? formerIdentifiersMask(lines) : new boolean[lines.size()];
        for (RequirementPrefix prefix : RequirementPrefix.values()) {
            List<Definition> definitions = parseDefinitions(prefix.name(), source, lines, excluded);
            SWEPT_DEFINITIONS.get(prefix).addAll(definitions);
            if (prefix.document().equals(source)) {
                OWN_DEFINITIONS.get(prefix).addAll(definitions);
            }
            SWEPT_REFERENCES.get(prefix).addAll(parseReferences(prefix.name(), source, lines, excluded));
            SWEPT_XREFS.get(prefix).addAll(parseXrefs(prefix.name(), source, lines, excluded));
            SWEPT_SHORTHANDS.get(prefix).addAll(findShorthands(prefix.name(), source, lines, excluded));
        }
    }
}
