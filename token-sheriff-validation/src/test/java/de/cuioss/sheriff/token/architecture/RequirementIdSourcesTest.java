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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.cuioss.sheriff.token.architecture.RequirementIdSources.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Predicate tests for {@link RequirementIdSources}.
 * <p>
 * {@link RequirementIdIntegrityTest} sweeps the repository and applies the requirement-id checks to
 * what it finds. The tests here exercise the same checks on in-memory input instead, so that each
 * check is shown to discriminate: it accepts the well-formed case and reports the broken one.
 * <ol>
 * <li><b>Monotonic order</b> - gaps, reversals, misplaced sub-ids, repeated ids and an explicit zero
 * sub-number are violations; a sequential order is clean.</li>
 * <li><b>No dangling reference</b> - undefined ids, undefined sub-ids and either undefined endpoint
 * of a range dangle; comma items after a range are references of the range's prefix.</li>
 * <li><b>No duplicate definition</b> - a repeated anchor and an anchor outside the owning document
 * are violations.</li>
 * <li><b>Resolving xrefs</b> - a fragment resolves only against the exact anchors of the document it
 * links to, or of its own file when the document is omitted.</li>
 * <li><b>No prefix-less shorthand</b> - a separator-led number joined to an id, on the same line or
 * wrapped onto the next, is reported.</li>
 * </ol>
 * They also cover the "Former identifiers" exclusion and the resolution of the repository root.
 * <p>
 * This file never contains a literal requirement id. Every sample id is composed at runtime from a
 * prefix and a number, the same technique {@link DocumentedPackagePatternTest} uses for its ellipsis
 * glyph: the repository sweep scans {@code .java} files, so a literal sample would make the sweep
 * report this test.
 */
class RequirementIdSourcesTest {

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
    @DisplayName("A bare comma item after a range is a reference of the range's prefix")
    void commaItemAfterRangeIsReference() {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "3", "4"));
        List<Reference> references = parseReferences(SAMPLE_PREFIX, SAMPLE_DOCUMENT,
                List.of("<text>" + id(SAMPLE_PREFIX, "1") + "..2,4</text>"), new boolean[1]);

        assertAll("the comma items are parsed and checked",
                () -> assertEquals(List.of(RequirementId.topLevel(1), RequirementId.topLevel(2),
                                RequirementId.topLevel(4)), references.stream().map(Reference::id).toList(),
                        "the item after the range is a reference"),
                () -> assertTrue(dangling(id(SAMPLE_PREFIX, "1") + "..2,4", defined).isEmpty(),
                        "a defined comma item resolves"),
                () -> assertFalse(dangling(id(SAMPLE_PREFIX, "1") + "..2,4,14", defined).isEmpty(),
                        "an undefined comma item dangles"),
                () -> assertTrue(dangling(id(SAMPLE_PREFIX, "1") + "..2,14px", defined).isEmpty(),
                        "a number running into a word is no comma item"));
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
    @DisplayName("A local xref with an omitted document resolves against the anchors of its own file")
    void localXrefResolvesAgainstOwnDocument() {
        String source = "doc/sample/requirements.adoc";
        Map<String, List<String>> documents = Map.of(source, List.of(anchor("1"), anchor("2")));

        List<XrefReference> resolving = xrefs(source, "see xref:#" + id(SAMPLE_PREFIX, "2") + "[the rule]");
        List<XrefReference> undefined = xrefs(source, "see xref:#" + id(SAMPLE_PREFIX, "9") + "[gone]");

        assertAll("an omitted target names the scanned file",
                () -> assertEquals(source, resolving.getFirst().target(), "the target is the source itself"),
                () -> assertTrue(findUnresolvedXrefs(SAMPLE_PREFIX, resolving, documents::get).isEmpty(),
                        "an anchor of the own document resolves"),
                () -> assertFalse(findUnresolvedXrefs(SAMPLE_PREFIX, undefined, documents::get).isEmpty(),
                        "a fragment that is no anchor of the own document is a violation"),
                () -> assertEquals("doc/sample/requirements.adoc",
                        xrefs("doc/sample/guide.adoc", "xref:requirements.adoc#" + id(SAMPLE_PREFIX, "1") + "[x]")
                                .getFirst().target(), "an explicit target still resolves against the source"));
    }

    @Test
    @DisplayName("An xref fragment resolves only by the exact spelling of the anchor")
    void xrefFragmentMatchesExactSpelling() {
        String source = "doc/sample/requirements.adoc";
        Map<String, List<String>> documents = Map.of(source, List.of(anchor("1")));

        List<XrefReference> leadingZero = xrefs(source, "xref:#" + id(SAMPLE_PREFIX, "01") + "[the rule]");

        assertAll("AsciiDoc links by spelling, not by numeric value",
                () -> assertEquals(RequirementId.topLevel(1), leadingZero.getFirst().id(),
                        "the numeric id is the same"),
                () -> assertFalse(findUnresolvedXrefs(SAMPLE_PREFIX, leadingZero, documents::get).isEmpty(),
                        "a fragment with a leading zero does not resolve against the anchor without one"),
                () -> assertTrue(findUnresolvedXrefs(SAMPLE_PREFIX,
                                xrefs(source, "xref:#" + id(SAMPLE_PREFIX, "1") + "[the rule]"), documents::get).isEmpty(),
                        "the exact spelling resolves"));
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
    @DisplayName("A prefix-less shorthand wrapped onto the next line of the paragraph is reported")
    void wrappedShorthandIsReported() {
        String head = "the rules " + id(SAMPLE_PREFIX, "3") + " and";

        assertAll("a shorthand split by a line break is still a shorthand",
                () -> assertFalse(shorthands(head, SEPARATOR + "4 apply").isEmpty(),
                        "an id and its conjunction ending a line, -NN opening the next, is a shorthand"),
                () -> assertFalse(shorthands(id(SAMPLE_PREFIX, "3") + ",", SEPARATOR + "4").isEmpty(),
                        "an id and its comma ending a line, -NN opening the next, is a shorthand"),
                () -> assertEquals(1, shorthands(id(SAMPLE_PREFIX, "3") + ", " + SEPARATOR + "4", "more").size(),
                        "a one-line shorthand is reported once"),
                () -> assertTrue(shorthands(head, id(SAMPLE_PREFIX, "4") + " apply").isEmpty(),
                        "a fully prefixed wrapped list is clean"),
                () -> assertTrue(shorthands(head, "", SEPARATOR + "4 apply").isEmpty(),
                        "a blank line ends the paragraph"),
                () -> assertTrue(findShorthands(SAMPLE_PREFIX, SAMPLE_DOCUMENT, List.of(head, SEPARATOR + "4 gone"),
                                new boolean[]{false, true}).isEmpty(),
                        "a continuation line inside the former-identifiers section is excluded"));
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
}
