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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.cuioss.sheriff.token.architecture.RequirementIdSources.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The notations the requirement-id checks of {@link RequirementIdSources} have to see: how a list, a range and a
 * link are written in the documents and comments of the repository.
 * <p>
 * The samples write {@code ID} for the prefix, which is put in at run time: the repository sweep reads this file,
 * so a literal sample would report itself.
 */
@DisplayName("Requirement-id notations")
class RequirementIdNotationTest {

    private static final String SOURCE = "doc/sample/guide.adoc";

    private static String sample(String text) {
        return text.replace("ID", SAMPLE_PREFIX);
    }

    @ParameterizedTest
    @DisplayName("A shorthand is reported whatever joins it to the id")
    @ValueSource(strings = {"ID-25, and -26", "ID-25; -26", "ID-25 to -26", "ID-25 through -26", "ID-25 \u2013 -26",
            "ID-25/-26", "`ID-25`, `-26`", "{@code ID-25} and {@code -26}", "xref:requirements.adoc#ID-25[ID-25], -26",
            "ID-1\u20133, -26"})
    void shouldReportShorthand(String text) {
        assertEquals(1, shorthands(sample(text)).size(), text);
    }

    @ParameterizedTest
    @DisplayName("A number that is no shorthand is not reported")
    @ValueSource(strings = {"ID-25, and ID-26", "ID-25 to ID-26", "ID-25 - see below", "ID-25, RFC 9700-2",
            "ID-25 allows -1 as a value", "ID-25; the offset is -26"})
    void shouldNotReportProse(String text) {
        assertEquals(List.of(), shorthands(sample(text)), text);
    }

    @ParameterizedTest
    @DisplayName("A shorthand wrapped inside a comment, a quote or a list is reported")
    @CsvSource(delimiter = '#', value = {" * the rules ID-26, # * -27 apply", "    // see ID-26 and #    // -27",
            "> ID-26, #> -27", "<!-- ID-26; #     -27 -->", " * {@code ID-26}, # * {@code -27}"})
    void shouldReportWrappedShorthandInComment(String first, String second) {
        assertEquals(1, shorthands(sample(first), sample(second)).size(), first + " / " + second);
    }

    @ParameterizedTest
    @DisplayName("An empty comment line ends the paragraph")
    @ValueSource(strings = {" *", " * ", "//", ">"})
    void shouldEndParagraphAtEmptyCommentLine(String empty) {
        assertEquals(List.of(), shorthands(sample(" * the rules ID-26,"), empty, " * -27"));
    }

    @ParameterizedTest
    @DisplayName("A range written with an en dash is checked at both ends")
    @CsvSource({"ID-1\u20133, 0", "ID-1\u20139, 1", "ID-1\u20133 and ID-9, 1", "`ID-1`\u2013`ID-9`, 1"})
    void shouldCheckEnDashRange(String text, int danglingIds) {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "3"));

        assertEquals(danglingIds, dangling(sample(text), defined).size(), text);
    }

    @ParameterizedTest
    @DisplayName("A number in prose after a range is no id")
    @ValueSource(strings = {"ID-1..3,500 ms", "ID-1..3,500", "ID-1..2, 14 of them", "ID-1..3,14px"})
    void shouldReadNoProseNumberAsId(String text) {
        Set<RequirementId> defined = definedIds(definitions("1", "2", "3"));

        assertEquals(List.of(), dangling(sample(text), defined), text);
    }

    @ParameterizedTest
    @DisplayName("Every form of a link is checked against the document it names")
    @ValueSource(strings = {"xref:reference.adoc#%s[rule]", "link:reference.adoc#%s[rule]", "<<reference.adoc#%s>>",
            "<<reference.adoc#%s,the rule>>", "<<reference#%s,the rule>>", "[the rule](reference.adoc#%s)",
            "[the rule](reference.adoc#%s \"The rule\")", "[the rule](reference.adoc#%s 'The rule')",
            "xref:reference#%s[rule]",
            "xref:requirements.adoc#%s[rule]"})
    void shouldCheckEveryLinkForm(String form) {
        Map<String, List<String>> documents = Map.of("doc/sample/reference.adoc", List.of(anchor("7")),
                "doc/sample/requirements.adoc", List.of("[[" + sample("ID-7") + "]]"));

        List<XrefReference> resolving = xrefs(SOURCE, form.formatted(sample("ID-7")));
        List<XrefReference> dangling = xrefs(SOURCE, form.formatted(sample("ID-1")));

        assertAll(form,
                () -> assertEquals(1, resolving.size(), "the link is seen"),
                () -> assertEquals(List.of(), findUnresolvedXrefs(SAMPLE_PREFIX, resolving, documents::get)),
                () -> assertEquals(1, findUnresolvedXrefs(SAMPLE_PREFIX, dangling, documents::get).size(),
                        "an id defined elsewhere is no anchor of the linked document"));
    }

    @ParameterizedTest
    @DisplayName("A form that names its target literally needs the extension of the document")
    @ValueSource(strings = {"link:reference#ID-7[rule]", "[the rule](reference#ID-7)",
            "[the rule](reference#ID-7 'The rule')"})
    void shouldTakeLiteralTargetsAsWritten(String form) {
        Map<String, List<String>> documents = Map.of("doc/sample/reference.adoc", List.of(anchor("7")));

        List<XrefReference> link = xrefs(SOURCE, sample(form));

        assertAll(form,
                () -> assertEquals(1, link.size(), "the link is seen"),
                () -> assertEquals(1, findUnresolvedXrefs(SAMPLE_PREFIX, link, documents::get).size()));
    }

    @ParameterizedTest
    @DisplayName("An anchor is one only with the closing brackets of its form")
    @CsvSource({"[#ID-7], 0", "'[#ID-7,the rule]', 0", "[[ID-7]], 0", "'[[ID-7,the rule]]', 0", "[[ID-7], 1",
            "'[[ID-7,the rule]', 1", "[#ID-7, 1"})
    void shouldNeedTheClosingBrackets(String anchor, int unresolved) {
        Map<String, List<String>> documents = Map.of(SOURCE, List.of(sample(anchor)));

        List<XrefReference> link = xrefs(SOURCE, sample("xref:#ID-7[rule]"));

        assertEquals(unresolved, findUnresolvedXrefs(SAMPLE_PREFIX, link, documents::get).size(), anchor);
    }

    @ParameterizedTest
    @DisplayName("A link within the document and a link to another site")
    @CsvSource({"'<<ID-7>>', 1", "'<<#ID-7,the rule>>', 1", "'xref:#ID-7[rule]', 1",
            "'link:https://example.com/requirements.adoc#ID-7[rule]', 0"})
    void shouldResolveLocalAndSkipExternalLinks(String text, int links) {
        List<XrefReference> found = xrefs(SOURCE, sample(text));

        assertAll(text,
                () -> assertEquals(links, found.size()),
                () -> assertTrue(found.stream().allMatch(link -> SOURCE.equals(link.target()))));
    }
}
