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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The records, parsers, predicates and sample fixtures behind {@link RequirementIdIntegrityTest}.
 * <p>
 * Like the test, this file never contains a literal requirement id: every pattern and every sample id
 * is composed at runtime from a prefix and a number, because the repository sweep scans {@code .java}
 * files and a literal sample would make the test report its own helpers.
 */
final class RequirementIdSources {

    static final String SEPARATOR = "-";

    static final String FORMER_IDENTIFIERS_ANCHOR = "[#former-identifiers]";

    static final String LEVEL_TWO_HEADING = "== ";

    static final String SAMPLE_PREFIX = RequirementPrefix.COMMONS.name();

    static final String SAMPLE_DOCUMENT = "sample/requirements.adoc";

    private static final String REQUIREMENTS_DOCUMENT_NAME = "requirements.adoc";

    private RequirementIdSources() {
    }

    /** The registered requirement-id prefixes, each with its defining document. */
    enum RequirementPrefix {
        COMMONS("doc/commons/requirements.adoc"),
        VALIDATION("doc/validation/requirements.adoc"),
        CLIENT("doc/client/requirements.adoc");

        private final String document;

        RequirementPrefix(String document) {
            this.document = document;
        }

        /** @return the repository-relative path of the prefix's requirements document */
        String document() {
            return document;
        }
    }

    /**
     * A requirement id; {@code subNumber} is {@link #NO_SUB_NUMBER} for a top-level id. An explicitly
     * written zero sub-number is kept as {@code 0}, so it stays distinguishable from the top-level id.
     *
     * @param number the top-level number
     * @param subNumber the sub-id number, or {@link #NO_SUB_NUMBER} when the id has none
     */
    record RequirementId(int number, int subNumber) {

        /** The {@code subNumber} of a top-level id, which carries no sub-number at all. */
        static final int NO_SUB_NUMBER = -1;

        static RequirementId topLevel(int number) {
            return new RequirementId(number, NO_SUB_NUMBER);
        }

        boolean isTopLevel() {
            return subNumber == NO_SUB_NUMBER;
        }

        boolean hasZeroSubNumber() {
            return subNumber == 0;
        }

        String render(String prefix) {
            return prefix + SEPARATOR + number + (isTopLevel() ? "" : "." + subNumber);
        }
    }

    /**
     * An anchor defining a requirement id.
     *
     * @param id the defined id
     * @param source the repository-relative path of the defining file
     * @param location {@code path:line} of the anchor
     * @param text the stripped anchor line
     */
    record Definition(RequirementId id, String source, String location, String text) {
    }

    /**
     * A token naming a requirement id.
     *
     * @param id the referenced id
     * @param location {@code path:line} of the token
     * @param text the stripped line carrying the token
     */
    record Reference(RequirementId id, String location, String text) {
    }

    /**
     * An {@code xref:} into a requirements document whose fragment names a requirement id.
     *
     * @param target the repository-relative, normalized path of the linked document
     * @param id the id the fragment names
     * @param location {@code path:line} of the xref
     * @param text the stripped line carrying the xref
     */
    record XrefReference(String target, RequirementId id, String location, String text) {
    }

    /**
     * Reports every definition that breaks the 1..N document order of its prefix.
     *
     * @param prefix the prefix the definitions belong to
     * @param definitions the definitions in document order
     * @return one {@code path:line -> text} entry per violation; empty when the order is sequential
     */
    static List<String> findOrderViolations(String prefix, List<Definition> definitions) {
        List<String> violations = new ArrayList<>();
        if (definitions.isEmpty()) {
            violations.add("no " + prefix + " id is defined; an empty document is not a sequential one");
            return violations;
        }
        final int noParent = -1;
        int expectedNumber = 1;
        int currentParent = noParent;
        int expectedSubNumber = 1;
        for (Definition definition : definitions) {
            RequirementId id = definition.id();
            if (id.isTopLevel()) {
                if (id.number() != expectedNumber) {
                    violations.add(describe(definition, "expected " + prefix + SEPARATOR + expectedNumber
                            + " but found " + id.render(prefix)));
                }
                currentParent = id.number();
                expectedNumber = id.number() + 1;
                expectedSubNumber = 1;
            } else if (id.hasZeroSubNumber()) {
                violations.add(describe(definition, "sub-id " + id.render(prefix)
                        + " has an explicit zero sub-number; sub-ids are numbered from 1"));
            } else if (id.number() != currentParent) {
                String enclosing = currentParent == noParent
                        ? "none, no top-level id precedes it"
                        : prefix + SEPARATOR + currentParent;
                violations.add(describe(definition, "sub-id " + id.render(prefix)
                        + " is not under its parent; the enclosing id is " + enclosing));
            } else {
                if (id.subNumber() != expectedSubNumber) {
                    violations.add(describe(definition, "expected " + prefix + SEPARATOR + currentParent + "."
                            + expectedSubNumber + " but found " + id.render(prefix)));
                }
                expectedSubNumber = id.subNumber() + 1;
            }
        }
        return violations;
    }

    /**
     * Reports every reference naming an id that is not defined.
     *
     * @param prefix the prefix the references belong to
     * @param references the references found by the sweep
     * @param defined the ids defined in the prefix's requirements document
     * @return one {@code path:line -> text} entry per dangling reference
     */
    static List<String> findDanglingReferences(String prefix, List<Reference> references, Set<RequirementId> defined) {
        List<String> violations = new ArrayList<>();
        for (Reference reference : references) {
            if (reference.id().hasZeroSubNumber()) {
                violations.add(reference.location() + " -> " + reference.id().render(prefix)
                        + " has an explicit zero sub-number and never names a valid id: " + reference.text());
            } else if (!defined.contains(reference.id())) {
                violations.add(reference.location() + " -> " + reference.id().render(prefix) + " is not defined: "
                        + reference.text());
            }
        }
        return violations;
    }

    /**
     * Reports every anchor that defines an id a second time or outside the prefix's own document.
     *
     * @param prefix the prefix the definitions belong to
     * @param ownDocument the repository-relative path of the prefix's requirements document
     * @param definitions every anchor of the prefix found by the sweep
     * @return one {@code path:line -> text} entry per violation
     */
    static List<String> findDuplicateDefinitions(String prefix, String ownDocument, List<Definition> definitions) {
        List<String> violations = new ArrayList<>();
        Map<RequirementId, Definition> firstDefinitions = new HashMap<>();
        for (Definition definition : definitions) {
            if (!ownDocument.equals(definition.source())) {
                violations.add(describe(definition, definition.id().render(prefix)
                        + " is defined outside its requirements document " + ownDocument));
                continue;
            }
            Definition first = firstDefinitions.putIfAbsent(definition.id(), definition);
            if (first != null) {
                violations.add(describe(definition, definition.id().render(prefix)
                        + " is already defined at " + first.location()));
            }
        }
        return violations;
    }

    /**
     * Reports every xref whose fragment is not an anchor of the document it links to. The linked
     * document's anchors are read the way the prefix's own document is read, with its former-identifiers
     * section excluded, so the check holds whichever requirements document the xref names.
     *
     * @param prefix the prefix the fragments belong to
     * @param xrefs the xrefs found by the sweep
     * @param documentLines the lines of a repository-relative document, or {@code null} when it does not exist
     * @return one {@code path:line -> text} entry per unresolved xref
     */
    static List<String> findUnresolvedXrefs(String prefix, List<XrefReference> xrefs,
            Function<String, List<String>> documentLines) {
        List<String> violations = new ArrayList<>();
        Map<String, Set<RequirementId>> anchorsByDocument = new HashMap<>();
        for (XrefReference xref : xrefs) {
            String named = xref.location() + " -> " + xref.id().render(prefix);
            List<String> lines = documentLines.apply(xref.target());
            if (lines == null) {
                violations.add(named + " links to " + xref.target() + ", which does not exist: " + xref.text());
                continue;
            }
            Set<RequirementId> anchors = anchorsByDocument.computeIfAbsent(xref.target(),
                    target -> definedIds(parseDefinitions(prefix, target, lines, formerIdentifiersMask(lines))));
            if (!anchors.contains(xref.id())) {
                violations.add(named + " is not an anchor of " + xref.target() + ": " + xref.text());
            }
        }
        return violations;
    }

    /**
     * Reports the prefix-less shorthand - a separator and a number written without the prefix - that
     * directly follows an id of the prefix in the same list, joined to it by a comma, a slash, an ampersand,
     * {@code and} or {@code or}. In a chain of shorthands after one id only the first is named, which is
     * enough to fail the line. A shorthand names an id the other checks cannot see, so it is never valid.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return one {@code path:line -> text} entry per shorthand
     */
    static List<String> findShorthands(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern shorthand = Pattern.compile("\\b" + prefix + SEPARATOR + "\\d+(?:\\.\\d+)?(?:\\.\\.\\d+(?:\\.\\d+)?)?"
                + "\\s*(?:,|/|&|\\band\\b|\\bor\\b)\\s*(" + SEPARATOR + "\\d+(?:\\.\\d+)?)");
        List<String> violations = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            Matcher matcher = shorthand.matcher(lines.get(index));
            while (matcher.find()) {
                violations.add(source + ":" + (index + 1) + " -> prefix-less shorthand " + matcher.group(1)
                        + " follows a " + prefix + " id; write the full id: " + lines.get(index).strip());
            }
        }
        return violations;
    }

    /**
     * Marks the lines of the former-identifiers section: from the {@code [#former-identifiers]} anchor
     * through its own level-2 heading up to, but excluding, the next level-2 heading or the end of the file.
     *
     * @param lines the lines of a requirements document
     * @return {@code true} at every index inside the section
     */
    static boolean[] formerIdentifiersMask(List<String> lines) {
        boolean[] excluded = new boolean[lines.size()];
        boolean inRegion = false;
        boolean regionHeadingSeen = false;
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index).strip();
            if (FORMER_IDENTIFIERS_ANCHOR.equals(line)) {
                inRegion = true;
                regionHeadingSeen = false;
            } else if (inRegion && line.startsWith(LEVEL_TWO_HEADING)) {
                if (regionHeadingSeen) {
                    inRegion = false;
                } else {
                    regionHeadingSeen = true;
                }
            }
            excluded[index] = inRegion;
        }
        return excluded;
    }

    /**
     * Collects the anchors {@code [#PREFIX-N]} and {@code [#PREFIX-N.M]} outside the excluded lines.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return the definitions in document order
     */
    static List<Definition> parseDefinitions(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern anchor = Pattern.compile("\\[#" + prefix + SEPARATOR + "(\\d+)(?:\\.(\\d+))?]");
        List<Definition> definitions = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            Matcher matcher = anchor.matcher(lines.get(index));
            while (matcher.find()) {
                definitions.add(new Definition(toId(matcher.group(1), matcher.group(2)), source,
                        source + ":" + (index + 1),
                        lines.get(index).strip()));
            }
        }
        return definitions;
    }

    /**
     * Collects the id tokens of a prefix outside the excluded lines. A sub-id needs a digit after the
     * dot, so a sentence-ending period is not a sub-id. A range - a first id, two periods and a last
     * number, optionally with its own sub-number - yields one reference per endpoint; when the first id
     * is a sub-id and the last number carries no sub-number, the last number is a sub-number under the
     * same parent.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return the references in document order
     */
    static List<Reference> parseReferences(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern token = Pattern.compile(
                "\\b" + prefix + SEPARATOR + "(\\d+)(?:\\.(\\d+))?(?:\\.\\.(\\d+)(?:\\.(\\d+))?)?");
        List<Reference> references = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            String location = source + ":" + (index + 1);
            String text = lines.get(index).strip();
            Matcher matcher = token.matcher(lines.get(index));
            while (matcher.find()) {
                RequirementId first = toId(matcher.group(1), matcher.group(2));
                references.add(new Reference(first, location, text));
                if (matcher.group(3) != null) {
                    references.add(new Reference(rangeEnd(first, matcher.group(3), matcher.group(4)), location, text));
                }
            }
        }
        return references;
    }

    /**
     * Collects the {@code xref:} macros whose target names a requirements document and whose fragment
     * names an id of the prefix. The target is resolved against the directory of the scanned file.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return the xrefs in document order
     */
    static List<XrefReference> parseXrefs(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern xref = Pattern.compile("xref:([^\\[\\s#]*" + Pattern.quote(REQUIREMENTS_DOCUMENT_NAME) + ")#"
                + prefix + SEPARATOR + "(\\d+)(?:\\.(\\d+))?\\[");
        Path directory = Optional.ofNullable(Path.of(source).getParent()).orElse(Path.of(""));
        List<XrefReference> xrefs = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            Matcher matcher = xref.matcher(lines.get(index));
            while (matcher.find()) {
                String target = directory.resolve(matcher.group(1)).normalize().toString().replace('\\', '/');
                xrefs.add(new XrefReference(target, toId(matcher.group(2), matcher.group(3)),
                        source + ":" + (index + 1), lines.get(index).strip()));
            }
        }
        return xrefs;
    }

    /**
     * Resolves the repository root as the first of {@code start} and its ancestors that carries the
     * repository markers: a {@code pom.xml} and a registered requirements document. Works whether the
     * test runs from a module directory or from the repository root.
     *
     * @param start the directory the search begins at, typically the module base directory
     * @return the first directory carrying the markers, or the normalized {@code start} when none does;
     *         the setup assertions then refuse the run
     */
    static Path resolveRepositoryRoot(Path start) {
        Path base = start.toAbsolutePath().normalize();
        for (Path candidate = base; candidate != null; candidate = candidate.getParent()) {
            if (carriesRepositoryMarkers(candidate)) {
                return candidate;
            }
        }
        return base;
    }

    private static boolean carriesRepositoryMarkers(Path candidate) {
        return Files.isRegularFile(candidate.resolve("pom.xml"))
                && Arrays.stream(RequirementPrefix.values())
                .anyMatch(prefix -> Files.isRegularFile(candidate.resolve(prefix.document())));
    }

    static Set<RequirementId> definedIds(List<Definition> definitions) {
        Set<RequirementId> ids = new HashSet<>();
        definitions.forEach(definition -> ids.add(definition.id()));
        return ids;
    }

    private static RequirementId toId(String number, String subNumber) {
        return subNumber == null
                ? RequirementId.topLevel(Integer.parseInt(number))
                : new RequirementId(Integer.parseInt(number), Integer.parseInt(subNumber));
    }

    private static RequirementId rangeEnd(RequirementId first, String lastNumber, String lastSubNumber) {
        if (lastSubNumber != null || first.isTopLevel()) {
            return toId(lastNumber, lastSubNumber);
        }
        return new RequirementId(first.number(), Integer.parseInt(lastNumber));
    }

    private static String describe(Definition definition, String problem) {
        return definition.location() + " -> " + problem + ": " + definition.text();
    }

    static String id(String prefix, String number) {
        return prefix + SEPARATOR + number;
    }

    static String anchor(String number) {
        return "[#" + id(SAMPLE_PREFIX, number) + "]";
    }

    static Definition definition(String number, String source) {
        return parseDefinitions(SAMPLE_PREFIX, source, List.of(anchor(number)), new boolean[1]).getFirst();
    }

    static List<Definition> definitions(String... numbers) {
        List<String> lines = Arrays.stream(numbers).map(RequirementIdSources::anchor).toList();
        return parseDefinitions(SAMPLE_PREFIX, SAMPLE_DOCUMENT, lines, new boolean[lines.size()]);
    }

    static List<String> dangling(String line, Set<RequirementId> defined) {
        List<String> lines = List.of(line);
        return findDanglingReferences(SAMPLE_PREFIX,
                parseReferences(SAMPLE_PREFIX, SAMPLE_DOCUMENT, lines, new boolean[1]), defined);
    }
}
