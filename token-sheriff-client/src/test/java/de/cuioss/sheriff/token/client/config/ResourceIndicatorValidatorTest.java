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
package de.cuioss.sheriff.token.client.config;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the RFC 8707 §2 resource-indicator rule of {@link ResourceIndicatorValidator}: which values
 * and lists it accepts, which it refuses with which fixed reason, and that no refusal ever echoes the
 * refused value.
 */
@EnableGeneratorController
@DisplayName("ResourceIndicatorValidator (RFC 8707 §2)")
class ResourceIndicatorValidatorTest {

    /** A distinctive host part, so an echo of the refused value in a message is detectable. */
    private static final String MARKER_HOST = "rs-marker-7f3a.example";

    /**
     * Each structurally invalid value paired with the fixed reason it is refused with. None of them is
     * {@code null}; the {@code null} case is tested separately.
     */
    static Stream<Arguments> structurallyInvalidValues() {
        return Stream.of(
                Arguments.of("", ResourceIndicatorValidator.BLANK_RESOURCE),
                Arguments.of("   ", ResourceIndicatorValidator.BLANK_RESOURCE),
                Arguments.of("https://" + MARKER_HOST + "/a b", ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/a\tb", ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/a\r\nInjected: x",
                        ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/nul\u0000byte", ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/del\u007Fbyte", ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/caf" + Character.toString(0x00E9),
                        ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/smile" + Character.toString(0x1F600),
                        ResourceIndicatorValidator.ILLEGAL_CHARACTER),
                Arguments.of("https://" + MARKER_HOST + "/a{b}", ResourceIndicatorValidator.UNPARSABLE),
                Arguments.of("https://" + MARKER_HOST + "/%zz", ResourceIndicatorValidator.UNPARSABLE),
                Arguments.of(MARKER_HOST + "/api", ResourceIndicatorValidator.NOT_ABSOLUTE_WITH_HOST),
                Arguments.of("/" + MARKER_HOST + "/api", ResourceIndicatorValidator.NOT_ABSOLUTE_WITH_HOST),
                Arguments.of("https:///" + MARKER_HOST, ResourceIndicatorValidator.NOT_ABSOLUTE_WITH_HOST),
                Arguments.of("urn:" + MARKER_HOST + ":api", ResourceIndicatorValidator.NOT_ABSOLUTE_WITH_HOST),
                Arguments.of("https://:443/" + MARKER_HOST, ResourceIndicatorValidator.NOT_ABSOLUTE_WITH_HOST),
                Arguments.of("https://user:secret@" + MARKER_HOST + "/api", ResourceIndicatorValidator.USER_INFO),
                Arguments.of("https://user@" + MARKER_HOST + "/api", ResourceIndicatorValidator.USER_INFO),
                Arguments.of("https://" + MARKER_HOST + ":84a3/api", ResourceIndicatorValidator.UNPARSABLE),
                Arguments.of("https://" + MARKER_HOST + ":443:80/api", ResourceIndicatorValidator.UNPARSABLE),
                Arguments.of("https://" + MARKER_HOST + "/api#section", ResourceIndicatorValidator.FRAGMENT),
                Arguments.of("https://" + MARKER_HOST + "/api#", ResourceIndicatorValidator.FRAGMENT),
                Arguments.of("ftp://" + MARKER_HOST + "/api", ResourceIndicatorValidator.NOT_HTTP_SCHEME),
                Arguments.of("ws://" + MARKER_HOST + "/api", ResourceIndicatorValidator.NOT_HTTP_SCHEME),
                Arguments.of("file://" + MARKER_HOST + "/etc/passwd", ResourceIndicatorValidator.NOT_HTTP_SCHEME));
    }

    @Nested
    @DisplayName("Single value")
    class SingleValue {

        @Test
        @DisplayName("Should refuse null in both the full and the structural check")
        void shouldRefuseNull() {
            assertAll("null refused",
                    () -> assertEquals(Optional.of(ResourceIndicatorValidator.NULL_RESOURCE),
                            ResourceIndicatorValidator.refusal(null, true)),
                    () -> assertEquals(Optional.of(ResourceIndicatorValidator.NULL_RESOURCE),
                            ResourceIndicatorValidator.structuralRefusal(null)));
        }

        // The display name carries the index only: the variants hold control characters that must not
        // reach a test report.
        @ParameterizedTest(name = "refuses variant #{index}")
        @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
        @DisplayName("Should refuse a structurally invalid value with its fixed reason, with and without the opt-in")
        void shouldRefuseStructurallyInvalidValue(String value, String expectedReason) {
            assertAll("refused with the fixed reason",
                    () -> assertEquals(Optional.of(expectedReason), ResourceIndicatorValidator.refusal(value, false)),
                    () -> assertEquals(Optional.of(expectedReason), ResourceIndicatorValidator.refusal(value, true)),
                    () -> assertEquals(Optional.of(expectedReason),
                            ResourceIndicatorValidator.structuralRefusal(value)));
        }

        @ParameterizedTest(name = "refuses variant #{index}")
        @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
        @DisplayName("Should never echo the refused value in the refusal text")
        void shouldNotEchoRefusedValue(String value, String expectedReason) {
            String reason = ResourceIndicatorValidator.refusal(value, true).orElseThrow();

            assertAll("no echo",
                    () -> assertEquals(expectedReason, reason),
                    () -> assertFalse(reason.contains(MARKER_HOST), "the refused host does not appear"),
                    () -> assertFalse(!value.isBlank() && reason.contains(value), "the refused value does not appear"),
                    () -> assertFalse(reason.contains("\r") || reason.contains("\n"), "no CR or LF reaches the text"));
        }

        @Test
        @DisplayName("Should refuse http without the opt-in and accept it with the opt-in")
        void shouldRefuseHttpWithoutOptIn() {
            String value = "http://" + MARKER_HOST + "/api";

            assertAll("http opt-in",
                    () -> assertEquals(Optional.of(ResourceIndicatorValidator.INSECURE_SCHEME),
                            ResourceIndicatorValidator.refusal(value, false)),
                    () -> assertEquals(Optional.empty(), ResourceIndicatorValidator.refusal(value, true)),
                    () -> assertEquals(Optional.empty(), ResourceIndicatorValidator.structuralRefusal(value)),
                    () -> assertFalse(ResourceIndicatorValidator.INSECURE_SCHEME.contains(MARKER_HOST),
                            "the insecure-scheme refusal does not echo the value"));
        }

        @ParameterizedTest(name = "accepts {0}")
        @ValueSource(strings = {
                "https://rs.example/api",
                "HTTPS://rs.example/api",
                "https://rs.example",
                "https://rs.example:8443/api/v1",
                "https://rs.example/api?tenant=a&region=eu",
                "https://127.0.0.1/api",
                "https://my_service.internal/api",
                "https://my_service:8443/api",
                "https://rs.example/api/@version",
                "https://[::1]:8443/api"})
        @DisplayName("Should accept an absolute https URI with a host, including a port and a query")
        void shouldAcceptHttps(String value) {
            assertAll("accepted",
                    () -> assertEquals(Optional.empty(), ResourceIndicatorValidator.refusal(value, false)),
                    () -> assertEquals(Optional.empty(), ResourceIndicatorValidator.refusal(value, true)),
                    () -> assertEquals(Optional.empty(), ResourceIndicatorValidator.structuralRefusal(value)));
        }
    }

    @Nested
    @DisplayName("List")
    class ListValidation {

        private List<String> distinctResources(int count) {
            String base = Generators.letterStrings(3, 10).next();
            return IntStream.range(0, count)
                    .mapToObj(i -> "https://" + base + i + ".example/api")
                    .toList();
        }

        @Test
        @DisplayName("Should keep a valid list in order and return an immutable copy")
        void shouldKeepOrderAndCopy() {
            List<String> input = new ArrayList<>(distinctResources(3));
            List<String> expected = List.copyOf(input);

            List<String> validated = ResourceIndicatorValidator.validateResources(input, false);
            input.set(0, "https://other.example/api");

            assertAll("validated list",
                    () -> assertEquals(expected, validated, "order kept and the caller's later change not seen"),
                    () -> assertThrows(UnsupportedOperationException.class,
                            () -> validated.add("https://more.example/api"), "the result is immutable"));
        }

        @Test
        @DisplayName("Should accept an empty list")
        void shouldAcceptEmptyList() {
            assertAll("empty",
                    () -> assertEquals(List.of(), ResourceIndicatorValidator.validateResources(List.of(), false)),
                    () -> assertEquals(List.of(), ResourceIndicatorValidator.validateStructure(List.of())));
        }

        @Test
        @DisplayName("Should accept exactly MAX_RESOURCES entries")
        void shouldAcceptListAtBound() {
            List<String> atBound = distinctResources(ResourceIndicatorValidator.MAX_RESOURCES);

            assertEquals(atBound, ResourceIndicatorValidator.validateResources(atBound, false));
        }

        @Test
        @DisplayName("Should refuse a list over MAX_RESOURCES entries without echoing an entry")
        void shouldRefuseListOverBound() {
            List<String> overBound = distinctResources(ResourceIndicatorValidator.MAX_RESOURCES + 1);

            var full = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateResources(overBound, true));
            var structural = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateStructure(overBound));

            assertAll("over the bound",
                    () -> assertEquals("resources must hold at most 16 entries, but held 17", full.getMessage()),
                    () -> assertEquals(full.getMessage(), structural.getMessage()),
                    () -> assertTrue(overBound.stream().noneMatch(full.getMessage()::contains),
                            "no entry appears in the message"));
        }

        @Test
        @DisplayName("Should refuse an exact duplicate, naming the index of the repeat but not the entry")
        void shouldRefuseDuplicate() {
            String value = "https://" + MARKER_HOST + "/api";
            List<String> duplicated = List.of(value, "https://other.example/api", value);

            var full = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateResources(duplicated, false));
            var structural = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateStructure(duplicated));

            assertAll("duplicate",
                    () -> assertEquals("resources entry 2 is refused: " + ResourceIndicatorValidator.DUPLICATE,
                            full.getMessage()),
                    () -> assertEquals(full.getMessage(), structural.getMessage()),
                    () -> assertFalse(full.getMessage().contains(MARKER_HOST), "the entry does not appear"));
        }

        @Test
        @DisplayName("Should treat values differing in letter case as distinct")
        void shouldTreatCaseVariantsAsDistinct() {
            List<String> caseVariants = List.of("https://rs.example/api", "https://rs.example/API");

            assertEquals(caseVariants, ResourceIndicatorValidator.validateResources(caseVariants, false),
                    "only an exact repeat is a duplicate");
        }

        @ParameterizedTest(name = "refuses variant #{index}")
        @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
        @DisplayName("Should refuse an invalid entry, naming its index and reason but never the entry")
        void shouldRefuseInvalidEntryByIndex(String value, String expectedReason) {
            List<String> resources = List.of("https://first.example/api", value);

            var exception = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateResources(resources, true));

            assertAll("entry refusal",
                    () -> assertEquals("resources entry 1 is refused: " + expectedReason, exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the entry does not appear"),
                    () -> assertNull(exception.getCause(), "no cause could echo the entry"));
        }

        @Test
        @DisplayName("Should refuse a null entry by index")
        void shouldRefuseNullEntry() {
            List<String> resources = Arrays.asList("https://first.example/api", null);

            var exception = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateStructure(resources));

            assertEquals("resources entry 1 is refused: " + ResourceIndicatorValidator.NULL_RESOURCE,
                    exception.getMessage());
        }

        @Test
        @DisplayName("Should refuse a null list")
        void shouldRefuseNullList() {
            assertAll("null list",
                    () -> assertThrows(NullPointerException.class,
                            () -> ResourceIndicatorValidator.validateResources(null, true)),
                    () -> assertThrows(NullPointerException.class,
                            () -> ResourceIndicatorValidator.validateStructure(null)));
        }

        @Test
        @DisplayName("Should refuse an http entry without the opt-in, while the structural check accepts it")
        void shouldApplySchemeOptInOnlyInFullCheck() {
            String httpValue = "http://" + MARKER_HOST + "/api";
            List<String> resources = List.of("https://first.example/api", httpValue);

            var exception = assertThrows(IllegalArgumentException.class,
                    () -> ResourceIndicatorValidator.validateResources(resources, false));

            assertAll("scheme opt-in",
                    () -> assertEquals("resources entry 1 is refused: " + ResourceIndicatorValidator.INSECURE_SCHEME,
                            exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the entry does not appear"),
                    () -> assertEquals(resources, ResourceIndicatorValidator.validateResources(resources, true)),
                    () -> assertEquals(resources, ResourceIndicatorValidator.validateStructure(resources)));
        }
    }
}
