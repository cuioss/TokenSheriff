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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Java samples of the user documents of this module are compiled code: a listing that a
 * document marks with the comment line {@code // Compiled sample: name} must be, character for
 * character, the region {@code name} of the classes in the test package
 * {@code validation.samples}. A sample that the compiler has not seen is how a document came to
 * show an issuer without an audience, which {@code build()} refuses.
 */
@DisplayName("The user documents quote the compiled samples")
class DocumentedSampleTest {

    private static final String MODULE = "token-sheriff-validation/";
    private static final String SAMPLES = MODULE + "src/test/java/de/cuioss/sheriff/token/validation/samples";
    private static final Pattern MARKED_LISTING =
            Pattern.compile("(?m)^// Compiled sample: ([a-z0-9-]+)\\n\\[source,java]\\n----\\n");
    private static final Pattern MARKER = Pattern.compile("(?m)^// Compiled sample: ");
    private static final String FENCE_END = "\n----\n";
    private static final String TAG = "// tag::";
    private static final String TAG_END = "[]";

    /** A listing of a document. */
    record Listing(String document, String region, String text) {

        @Override
        public String toString() {
            return region + " in " + document;
        }
    }

    private static final Map<String, String> REGIONS = new TreeMap<>();
    private static final List<Listing> LISTINGS = new ArrayList<>();

    @BeforeAll
    static void readSamplesAndDocuments() throws IOException {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        List<Path> sources;
        try (Stream<Path> files = Files.walk(root.resolve(SAMPLES))) {
            sources = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
        for (Path source : sources) {
            REGIONS.putAll(regionsOf(RequirementIdSources.readLines(source)));
        }
        Path module = root.resolve(MODULE);
        List<Path> documents;
        try (Stream<Path> files = Files.walk(module)) {
            documents = files.filter(file -> file.toString().endsWith(".adoc"))
                    .filter(file -> !module.relativize(file).startsWith("target"))
                    .sorted()
                    .toList();
        }
        for (Path document : documents) {
            LISTINGS.addAll(listingsOf(module.relativize(document).toString(), Files.readString(document)));
        }
    }

    static List<Listing> listings() {
        return LISTINGS;
    }

    @ParameterizedTest
    @MethodSource("listings")
    @DisplayName("A marked listing is its region, character for character")
    void shouldQuoteTheRegion(Listing listing) {
        assertTrue(REGIONS.containsKey(listing.region()), "no compiled sample has the region " + listing);
        assertEquals(REGIONS.get(listing.region()), listing.text(), "the listing differs from its region: " + listing);
    }

    @Test
    @DisplayName("Every region is quoted by a document")
    void shouldQuoteEveryRegion() {
        Set<String> quoted = new TreeSet<>();
        for (Listing listing : LISTINGS) {
            quoted.add(listing.region());
        }

        assertEquals(REGIONS.keySet(), quoted, "a region no document quotes is dead sample code");
    }

    @Test
    @DisplayName("A listing that differs from its region by one character is told apart")
    void shouldTellAChangedListingApart() {
        Map<String, String> regions = regionsOf(List.of(
                "class Sample {", "    void m() {", "        // tag::one[]", "        int a = 1;", "",
                "        int b = a;", "        // end::one[]", "    }", "}"));
        List<Listing> same = listingsOf("same.adoc",
                "Text.\n\n// Compiled sample: one\n[source,java]\n----\nint a = 1;\n\nint b = a;\n----\n");
        List<Listing> changed = listingsOf("changed.adoc",
                "// Compiled sample: one\n[source,java]\n----\nint a = 2;\n\nint b = a;\n----\n");
        List<Listing> unmarked = listingsOf("unmarked.adoc", "[source,java]\n----\nint a = 2;\n----\n");

        assertEquals(Map.of("one", "int a = 1;\n\nint b = a;"), regions);
        assertEquals(regions.get("one"), same.getFirst().text());
        assertNotEquals(regions.get("one"), changed.getFirst().text());
        assertTrue(unmarked.isEmpty(), "a listing without the marker is not compared");
    }

    @Test
    @DisplayName("A region that does not end, and a marked listing that does not end or is not read, are refused")
    void shouldRefuseWhatDoesNotEnd() {
        String otherHeader = "// Compiled sample: one\n[source,java,linenums]\n----\nint a = 1;\n----\n";

        assertThrows(AssertionError.class, () -> listingsOf("other.adoc", otherHeader),
                "a marked listing with another header would pass unread");
        List<String> openRegion = List.of("// tag::one[]", "int a = 1;");

        assertThrows(AssertionError.class, () -> regionsOf(openRegion));
        assertThrows(AssertionError.class,
                () -> listingsOf("open.adoc", "// Compiled sample: one\n[source,java]\n----\nint a = 1;\n"));
    }

    /** Reads the lines between the comment lines {@code tag::name[]} and {@code end::name[]}, without their common indentation. */
    static Map<String, String> regionsOf(List<String> lines) {
        Map<String, String> regions = new TreeMap<>();
        String region = null;
        List<String> content = new ArrayList<>();
        for (String line : lines) {
            int tag = line.indexOf(TAG);
            int tagEnd = tag < 0 ? -1 : line.indexOf(TAG_END, tag);
            if (region == null && tagEnd >= 0) {
                region = line.substring(tag + TAG.length(), tagEnd);
            } else if (region != null && line.contains("// end::" + region + TAG_END)) {
                assertNull(regions.put(region, String.join("\n", content).stripIndent().stripTrailing()),
                        "the region " + region + " is given twice");
                region = null;
                content.clear();
            } else if (region != null) {
                content.add(line);
            }
        }
        assertNull(region, "a region does not end");
        return regions;
    }

    /** Reads the listings a document marks as compiled samples. */
    static List<Listing> listingsOf(String document, String text) {
        List<Listing> listings = new ArrayList<>();
        Matcher marked = MARKED_LISTING.matcher(text);
        while (marked.find()) {
            int end = text.indexOf(FENCE_END, marked.end() - 1);
            assertTrue(end >= 0, "the listing of " + marked.group(1) + " in " + document + " does not end");
            listings.add(new Listing(document, marked.group(1),
                    end < marked.end() ? "" : text.substring(marked.end(), end)));
        }
        assertEquals(MARKER.matcher(text).results().count(), listings.size(),
                "a marked listing of " + document + " is not read: its header is not [source,java]");
        return listings;
    }
}
