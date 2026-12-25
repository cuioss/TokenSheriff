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

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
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

    private static final String DOCUMENT_EXTENSION = ".adoc";

    /**
     * The abbreviated comma items after a range, as in an SVG label: a comma and a bare number, repeated.
     * A word character right after the number ends the match, so {@code 14px} is no item. An item has at most two
     * digits: three after a comma are how a text writes a thousand, and no catalog holds a hundred ids. One that
     * does has to write its ids in full.
     */
    private static final String COMMA_ITEMS = "(?:,\\d{1,2}(?:\\.\\d+)?(?!\\w))*";

    /** What stands between the two numbers of a range: two periods or an en dash. */
    private static final String RANGE = "(?:\\.\\.|\u2013)";

    /** The markup that may close after an id: the text of a link, a code span, an inline tag, a parenthesis. */
    private static final String CLOSING_MARKUP = "(?:\\[[^\\]]*])?[`*_})\\]\"']*";

    /** The words and signs that join the items of a list, one or more of them. */
    private static final String JOINERS = "(?:\\s*(?:[,;/&\u2013]|\\b(?:and|or|to|through)\\b))+\\s*";

    /** The markup that may open in front of a shorthand. */
    private static final String OPENING_MARKUP = "[`*_(\\[\"']*(?:\\{@\\w+\\s+)?";

    /** What a line of a comment, a quote or a list starts with, in front of its text. */
    private static final Pattern LINE_LEADER = Pattern.compile(
            "^\\s*(?:(?:/\\*+|\\*+(?!/)|//+|<!--|>+|[-+.]+)(?=\\s|$)\\s*)*");

    private static final Pattern COMMA_ITEM = Pattern.compile(",(\\d+)(?:\\.(\\d+))?");

    private RequirementIdSources() {
    }

    /** The registered requirement-id prefixes, each with its defining document. */
    enum RequirementPrefix {
        COMMONS("doc/commons/requirements.adoc"),
        VALIDATION("doc/validation/requirements.adoc"),
        CLIENT("doc/client/requirements.adoc"),
        SESSION("doc/session/requirements.adoc"),
        BFF("doc/bff/requirements.adoc");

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
     * @param fragment the fragment exactly as written, which is what AsciiDoc matches against an anchor
     * @param location {@code path:line} of the xref
     * @param text the stripped line carrying the xref
     */
    record XrefReference(String target, RequirementId id, String fragment, String location, String text) {
    }

    /**
     * What the sweep collects from one file for one prefix.
     *
     * @param definitions the anchors of the prefix
     * @param references the id tokens of the prefix
     * @param xrefs the xrefs whose fragment names an id of the prefix
     * @param shorthands the prefix-less shorthand violations
     */
    record FileScan(List<Definition> definitions, List<Reference> references, List<XrefReference> xrefs,
    List<String> shorthands) {
    }

    /**
     * Collects everything the sweep checks from one file, for every registered prefix. A registered
     * requirements document has its former-identifiers section excluded; every other file is read whole.
     *
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @return one scan per registered prefix
     */
    static Map<RequirementPrefix, FileScan> scanFile(String source, List<String> lines) {
        boolean isRequirementsDocument = Arrays.stream(RequirementPrefix.values())
                .anyMatch(prefix -> prefix.document().equals(source));
        boolean[] excluded = isRequirementsDocument ? formerIdentifiersMask(lines) : new boolean[lines.size()];
        Map<RequirementPrefix, FileScan> scans = new EnumMap<>(RequirementPrefix.class);
        for (RequirementPrefix prefix : RequirementPrefix.values()) {
            String name = prefix.name();
            scans.put(prefix, new FileScan(parseDefinitions(name, source, lines, excluded),
                    parseReferences(name, source, lines, excluded), parseXrefs(name, source, lines, excluded),
                    findShorthands(name, source, lines, excluded)));
        }
        return scans;
    }

    /**
     * Reads a swept file as UTF-8 lines.
     *
     * @param file the file to read
     * @return its lines, split at line feeds
     * @throws UncheckedIOException when the file cannot be read, because skipping it would leave it unchecked
     */
    static List<String> readLines(Path file) {
        try {
            return Arrays.asList(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\n", -1));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file
                    + " during the requirement-id sweep; skipping it would leave the file unchecked", e);
        }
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
     * Reports every link whose fragment is not an anchor of the document it links to. The linked
     * document's anchors are read the way the prefix's own document is read, with its former-identifiers
     * section excluded, so the check holds whichever document the link names. The fragment
     * is compared by its exact spelling, as AsciiDoc links it: a fragment with a leading zero does not
     * resolve against the anchor without one, although both name the same numeric id.
     *
     * @param prefix the prefix the fragments belong to
     * @param xrefs the xrefs found by the sweep
     * @param documentLines the lines of a repository-relative document, or {@code null} when it does not exist
     * @return one {@code path:line -> text} entry per unresolved xref
     */
    static List<String> findUnresolvedXrefs(String prefix, List<XrefReference> xrefs,
            Function<String, List<String>> documentLines) {
        List<String> violations = new ArrayList<>();
        Map<String, Set<String>> anchorsByDocument = new HashMap<>();
        for (XrefReference xref : xrefs) {
            String named = xref.location() + " -> " + xref.fragment();
            List<String> lines = documentLines.apply(xref.target());
            if (lines == null) {
                violations.add(named + " links to " + xref.target() + ", which does not exist: " + xref.text());
                continue;
            }
            Set<String> anchors = anchorsByDocument.computeIfAbsent(xref.target(),
                    target -> anchorSpellings(prefix, lines, formerIdentifiersMask(lines)));
            if (!anchors.contains(xref.fragment())) {
                violations.add(named + " is not an anchor of " + xref.target() + ": " + xref.text());
            }
        }
        return violations;
    }

    /**
     * Reports the prefix-less shorthand - a separator and a number written without the prefix - that
     * directly follows an id of the prefix in the same list, joined to it by a comma, a semicolon, a slash, an
     * ampersand, an en dash, {@code and}, {@code or}, {@code to} or {@code through}, or by several of them. The
     * id and the shorthand may stand in markup, such as a code span or a link. In a chain of shorthands after one id only the first is named, which is
     * enough to fail the line. A shorthand wrapped onto the next line of the same paragraph is reported
     * too, inside a comment as well. A shorthand names an id the other checks cannot see, so it is never valid.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return one {@code path:line -> text} entry per shorthand
     */
    static List<String> findShorthands(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern shorthand = Pattern.compile("\\b" + prefix + SEPARATOR + "\\d+(?:\\.\\d+)?(?:" + RANGE
                + "\\d+(?:\\.\\d+)?" + COMMA_ITEMS + ")?" + CLOSING_MARKUP + JOINERS + OPENING_MARKUP
                + "(" + SEPARATOR + "\\d+(?:\\.\\d+)?)");
        List<String> violations = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            String line = lines.get(index);
            Matcher matcher = shorthand.matcher(line);
            while (matcher.find()) {
                violations.add(source + ":" + (index + 1) + " -> prefix-less shorthand " + matcher.group(1)
                        + " follows a " + prefix + " id; write the full id: " + line.strip());
            }
            Optional<String> wrapped = findWrappedShorthand(shorthand, lines, excluded, index);
            if (wrapped.isPresent()) {
                violations.add(source + ":" + (index + 2) + " -> prefix-less shorthand " + wrapped.get()
                        + " follows a " + prefix + " id at the end of the previous line; write the full id: "
                        + line.strip() + " / " + lines.get(index + 1).strip());
            }
        }
        return violations;
    }

    /**
     * Finds a shorthand split across a line break: an id and its joining word end the line at
     * {@code index}, and the separator-led number opens the next line of the same paragraph. A blank next
     * line ends the paragraph, also one that holds only the leader of a comment, and an excluded next line
     * belongs to the former-identifiers section.
     */
    private static Optional<String> findWrappedShorthand(Pattern shorthand, List<String> lines, boolean[] excluded,
            int index) {
        int next = index + 1;
        if (next >= lines.size() || excluded[next]) {
            return Optional.empty();
        }
        String continuation = LINE_LEADER.matcher(lines.get(next)).replaceFirst("").strip();
        if (continuation.isEmpty()) {
            return Optional.empty();
        }
        String head = lines.get(index).stripTrailing();
        Matcher matcher = shorthand.matcher(head + " " + continuation);
        while (matcher.find()) {
            if (matcher.start() < head.length() && matcher.start(1) > head.length()) {
                return Optional.of(matcher.group(1));
            }
        }
        return Optional.empty();
    }

    /**
     * Matches an anchor of the prefix, {@code [#PREFIX-N]} or the block form with two brackets at both ends, each
     * with an optional sub-number. Group 1 is the id as it is written, groups 2 and 3 are its numbers.
     */
    private static Pattern anchorOf(String prefix) {
        String id = "(" + prefix + SEPARATOR + "(\\d+)(?:\\.(\\d+))?)";
        return Pattern.compile("(?:\\[#|(?<!\\[)\\[\\[(?=[^\\]]*]]))" + id + "(?:,[^\\]]*)?]");
    }

    /**
     * Collects the exact spellings of the anchors of the prefix outside the excluded lines, as the fragment of a
     * link must spell them.
     */
    private static Set<String> anchorSpellings(String prefix, List<String> lines, boolean[] excluded) {
        Pattern anchor = anchorOf(prefix);
        Set<String> spellings = new HashSet<>();
        for (int index = 0; index < lines.size(); index++) {
            if (!excluded[index]) {
                Matcher matcher = anchor.matcher(lines.get(index));
                while (matcher.find()) {
                    spellings.add(matcher.group(1));
                }
            }
        }
        return spellings;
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
        Pattern anchor = anchorOf(prefix);
        List<Definition> definitions = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            Matcher matcher = anchor.matcher(lines.get(index));
            while (matcher.find()) {
                definitions.add(new Definition(toId(matcher.group(2), matcher.group(3)), source,
                        source + ":" + (index + 1),
                        lines.get(index).strip()));
            }
        }
        return definitions;
    }

    /**
     * Collects the id tokens of a prefix outside the excluded lines. A sub-id needs a digit after the
     * dot, so a sentence-ending period is not a sub-id. A range - a first id, two periods or an en dash and a last
     * number, optionally with its own sub-number - yields one reference per endpoint; when the first id
     * is a sub-id and the last number carries no sub-number, the last number is a sub-number under the
     * same parent. Abbreviated comma items written right after a range, as an SVG label writes
     * {@code PREFIX-1..11,14}, are references of the same prefix and read like the range's last number.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return the references in document order
     */
    static List<Reference> parseReferences(String prefix, String source, List<String> lines, boolean[] excluded) {
        Pattern token = Pattern.compile("\\b" + prefix + SEPARATOR
                + "(\\d+)(?:\\.(\\d+))?(?:" + RANGE + "(\\d+)(?:\\.(\\d+))?(" + COMMA_ITEMS + "))?");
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
                    Matcher item = COMMA_ITEM.matcher(matcher.group(5));
                    while (item.find()) {
                        references.add(new Reference(rangeEnd(first, item.group(1), item.group(2)), location, text));
                    }
                }
            }
        }
        return references;
    }

    /**
     * Collects the links whose fragment names an id of the prefix: the {@code xref:} and {@code link:} macros,
     * the reference in double angle brackets, and the Markdown link. An explicit target is resolved against the
     * directory of the scanned file; an omitted target ({@code xref:#PREFIX-N[...]}) links within the scanned
     * file itself, so it resolves to the source. A link to another site is not collected.
     *
     * @param prefix the prefix to look for
     * @param source the repository-relative path of the scanned file
     * @param lines the lines of the scanned file
     * @param excluded the lines to skip, one flag per line
     * @return the xrefs in document order
     */
    static List<XrefReference> parseXrefs(String prefix, String source, List<String> lines, boolean[] excluded) {
        String id = "(" + prefix + SEPARATOR + "(\\d+)(?:\\.(\\d+))?)";
        List<LinkForm> links = List.of(
                new LinkForm(Pattern.compile("xref:([^\\[\\s#]*)#" + id + "\\["), DOCUMENT_EXTENSION),
                new LinkForm(Pattern.compile("<<(?:([^>,\\s#]*)#)?" + id + "(?:,[^>]*)?>>"), DOCUMENT_EXTENSION),
                new LinkForm(Pattern.compile("link:([^\\[\\s#]*)#" + id + "\\["), ""),
                new LinkForm(Pattern.compile("]\\(([^)\\s#]*)#" + id + "(?:\\s[^)]*)?\\)"), ""));
        Path directory = Optional.ofNullable(Path.of(source).getParent()).orElse(Path.of(""));
        List<XrefReference> xrefs = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (excluded[index]) {
                continue;
            }
            String location = source + ":" + (index + 1);
            String text = lines.get(index).strip();
            for (LinkForm link : links) {
                link.pattern().matcher(text).results()
                        .filter(match -> match.group(1) == null || !match.group(1).contains("://"))
                        .map(match -> new XrefReference(linkTarget(source, directory, match.group(1), link),
                                toId(match.group(3), match.group(4)), match.group(2), location, text))
                        .forEach(xrefs::add);
            }
        }
        return xrefs;
    }

    /**
     * One notation of a link.
     *
     * @param pattern the notation, with the target, the id and the numbers of the id as its groups
     * @param impliedExtension what the notation adds to a target without an extension; a cross-reference of AsciiDoc
     *         implies the one of a document, a {@code link:} macro and a Markdown link name their target literally
     */
    private record LinkForm(Pattern pattern, String impliedExtension) {
    }

    /** Resolves the document a link names. */
    private static String linkTarget(String source, Path directory, @Nullable String named, LinkForm form) {
        if (named == null || named.isEmpty()) {
            return source;
        }
        Path target = directory.resolve(named).normalize();
        String extension = target.getFileName().toString().contains(".") ? "" : form.impliedExtension();
        return target.toString().replace('\\', '/') + extension;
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

    static List<String> shorthands(String... lines) {
        return findShorthands(SAMPLE_PREFIX, SAMPLE_DOCUMENT, List.of(lines), new boolean[lines.length]);
    }

    static List<XrefReference> xrefs(String source, String line) {
        return parseXrefs(SAMPLE_PREFIX, source, List.of(line), new boolean[1]);
    }
}
