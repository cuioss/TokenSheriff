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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.config.ResourceIndicatorValidator;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the per-call {@link AuthorizationRequestOptions} and the closed-set wire-value parsing of
 * {@link ResponseMode} and {@link Prompt}.
 */
@EnableGeneratorController
@DisplayName("AuthorizationRequestOptions and its closed-set values")
class AuthorizationRequestOptionsTest {

    /** The message prefix every scope-token rejection keeps. */
    private static final String SCOPE_TOKEN_PREFIX = "scopes must hold one scope-token per entry (RFC 6749 section 3.3)";

    /** The message a {@code null} or blank entry is refused with. */
    private static final String NULL_OR_BLANK = "scopes must not contain null or blank entries";

    /** The message the options builder refuses an empty override with. */
    static final String EMPTY_OVERRIDE =
            "a scope override must not be empty; omit it to request the configured scopes";

    private static String tokenRefusal(int entry, String characterClass, String codePoint) {
        return SCOPE_TOKEN_PREFIX + ", but entry " + entry + " holds a " + characterClass + " (U+" + codePoint + ")";
    }

    @Nested
    @DisplayName("Defaults")
    class Defaults {

        @Test
        @DisplayName("Should request the configured scopes, form_post and no prompt by default")
        void shouldHaveNoOptionSet() {
            var defaults = AuthorizationRequestOptions.DEFAULTS;

            assertAll("defaults",
                    () -> assertNull(defaults.getScopes(), "no scope override"),
                    () -> assertEquals(ResponseMode.FORM_POST, defaults.getResponseMode(), "form_post"),
                    () -> assertNull(defaults.getPrompt(), "no prompt"),
                    () -> assertNull(defaults.getResources(), "no resource override"));
        }

        @Test
        @DisplayName("Should equal an options instance built with nothing set")
        void shouldEqualEmptyBuilder() {
            assertEquals(AuthorizationRequestOptions.DEFAULTS, AuthorizationRequestOptions.builder().build(),
                    "the builder's defaults are the DEFAULTS constant");
        }

        @Test
        @DisplayName("Should refuse a null response mode")
        void shouldRefuseNullResponseMode() {
            var optionsBuilder = AuthorizationRequestOptions.builder().responseMode(null);

            var exception = assertThrows(NullPointerException.class, optionsBuilder::build,
                    "the response mode is never null");

            assertEquals("responseMode must not be null", exception.getMessage());
        }
    }

    /**
     * Each scope override the shared scope-token rule refuses, paired with the exact message the options
     * builder refuses it with: a null, blank, multi-token or empty list, and entries holding a character
     * outside the RFC 6749 §3.3 scope-token set {@code %x21 / %x23-5B / %x5D-7E}. Shared with
     * {@code RefreshFlowScopeOverrideTest}, so both entry points are held to the same variants and
     * messages; only the empty override names the entry point and carries its own message there.
     */
    static Stream<Arguments> invalidScopeOverridesWithMessage() {
        return Stream.of(
                Arguments.of(Arrays.asList("openid", null), NULL_OR_BLANK),
                Arguments.of(List.of("openid", " "), NULL_OR_BLANK),
                Arguments.of(List.of(""), NULL_OR_BLANK),
                Arguments.of(List.of("openid profile"), tokenRefusal(0, "whitespace character", "0020")),
                Arguments.of(List.of("openid\tprofile"), tokenRefusal(0, "whitespace character", "0009")),
                Arguments.of(List.of("openid\r\nprofile"), tokenRefusal(0, "whitespace character", "000D")),
                Arguments.of(List.of(), EMPTY_OVERRIDE),
                Arguments.of(List.of("openid", "say\"hello"), tokenRefusal(1, "double quote", "0022")),
                Arguments.of(List.of("openid", "back\\slash"), tokenRefusal(1, "backslash", "005C")),
                Arguments.of(List.of("openid", "nul\u0000byte"), tokenRefusal(1, "control character", "0000")),
                Arguments.of(List.of("openid", "del\u007Fbyte"), tokenRefusal(1, "control character", "007F")),
                Arguments.of(List.of("openid", "ctl\u0001byte"), tokenRefusal(1, "control character", "0001")),
                Arguments.of(List.of("openid", "caf" + Character.toString(0x00E9)),
                        tokenRefusal(1, "non-ASCII character", "00E9")),
                Arguments.of(List.of("openid", "smile" + Character.toString(0x1F600)),
                        tokenRefusal(1, "non-ASCII character", "1F600")),
                Arguments.of(List.of("openid", "non" + Character.toString(0x00A0) + "breaking"),
                        tokenRefusal(1, "whitespace character", "00A0")));
    }

    @Nested
    @DisplayName("Scope override")
    class ScopeOverride {

        // The display name carries the index only: the variants hold control characters that must not
        // reach a test report.
        @ParameterizedTest(name = "refuses variant #{index}")
        @MethodSource("de.cuioss.sheriff.token.client.flow.AuthorizationRequestOptionsTest#invalidScopeOverridesWithMessage")
        @DisplayName("Should refuse a null, blank, multi-token, empty or non-scope-token-character scope override")
        void shouldRefuseInvalidOverride(List<String> scopes, String expectedMessage) {
            var optionsBuilder = AuthorizationRequestOptions.builder().scopes(scopes);

            var exception = assertThrows(IllegalArgumentException.class, optionsBuilder::build,
                    "an invalid scope override never reaches a request");

            assertEquals(expectedMessage, exception.getMessage());
        }

        @Test
        @DisplayName("Should keep the scopes in request order")
        void shouldKeepScopesInOrder() {
            List<String> scopes = List.of(Generators.letterStrings(3, 10).next(), "openid",
                    Generators.letterStrings(3, 10).next());

            var options = AuthorizationRequestOptions.builder().scopes(scopes).build();

            assertEquals(scopes, options.getScopes(), "the override keeps every scope in order");
        }

        @Test
        @DisplayName("Should copy the input collection defensively")
        void shouldCopyDefensively() {
            List<String> input = new ArrayList<>(List.of("openid", "profile"));
            var options = AuthorizationRequestOptions.builder().scopes(input).build();

            input.add("admin");
            input.set(0, "email");

            assertEquals(List.of("openid", "profile"), options.getScopes(),
                    "a later change to the caller's list does not reach the options");
        }

        @Test
        @DisplayName("Should expose an unmodifiable scope list")
        void shouldExposeUnmodifiableScopes() {
            var options = AuthorizationRequestOptions.builder().scopes(List.of("openid")).build();
            List<String> scopes = options.getScopes();

            assertThrows(UnsupportedOperationException.class, () -> scopes.add("admin"),
                    "the scope list cannot be changed through the getter");
        }
    }

    @Nested
    @DisplayName("Resource override")
    class ResourceOverride {

        /** A distinctive host part, so an echo of the refused value in a message is detectable. */
        private static final String MARKER_HOST = "rs-marker-7f3a.example";

        private ClientConfiguration configuration(boolean allowInsecureHttp, String... resources) {
            return ClientConfiguration.builder()
                    .issuer("https://" + Generators.letterStrings(3, 12).next() + ".example.com")
                    .clientId(Generators.nonBlankStrings().next())
                    .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                    .clientSecret(Generators.nonBlankStrings().next())
                    .allowInsecureHttp(allowInsecureHttp)
                    .resources(List.of(resources))
                    .build();
        }

        @Test
        @DisplayName("Should refuse an empty resource override")
        void shouldRefuseEmptyOverride() {
            var optionsBuilder = AuthorizationRequestOptions.builder().resources(List.of());

            var exception = assertThrows(IllegalArgumentException.class, optionsBuilder::build,
                    "an empty override is refused like an empty scope override");

            assertEquals("a resource override must not be empty; omit it to name the configured resources",
                    exception.getMessage());
        }

        // The display name carries the index only: the variants hold control characters that must not
        // reach a test report.
        @ParameterizedTest(name = "refuses variant #{index}")
        @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
        @DisplayName("Should refuse a structurally invalid resource override without echoing it")
        void shouldRefuseInvalidOverride(String value, String expectedReason) {
            var optionsBuilder = AuthorizationRequestOptions.builder()
                    .resources(List.of("https://first.example/api", value));

            var exception = assertThrows(IllegalArgumentException.class, optionsBuilder::build,
                    "an invalid resource override never reaches a request");

            assertAll("refusal",
                    () -> assertEquals("resources entry 1 is refused: " + expectedReason, exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the value does not appear"));
        }

        @Test
        @DisplayName("Should refuse a duplicate or over-long resource override")
        void shouldRefuseDuplicateAndOverLongOverride() {
            String value = "https://" + MARKER_HOST + "/api";
            var duplicate = AuthorizationRequestOptions.builder().resources(List.of(value, value));
            var overLong = AuthorizationRequestOptions.builder().resources(IntStream
                    .rangeClosed(0, ResourceIndicatorValidator.MAX_RESOURCES)
                    .mapToObj(i -> "https://rs" + i + ".example/api")
                    .toList());

            var duplicateRefusal = assertThrows(IllegalArgumentException.class, duplicate::build);
            var overLongRefusal = assertThrows(IllegalArgumentException.class, overLong::build);

            assertAll("list rules",
                    () -> assertEquals("resources entry 1 is refused: a resource indicator must not repeat an earlier entry",
                            duplicateRefusal.getMessage()),
                    () -> assertFalse(duplicateRefusal.getMessage().contains(MARKER_HOST), "the value does not appear"),
                    () -> assertEquals("resources must hold at most 16 entries, but held 17",
                            overLongRefusal.getMessage()));
        }

        @Test
        @DisplayName("Should accept a structurally valid http override at construction")
        void shouldAcceptHttpOverrideAtConstruction() {
            List<String> resources = List.of("http://" + MARKER_HOST + "/api");

            var options = AuthorizationRequestOptions.builder().resources(resources).build();

            assertEquals(resources, options.getResources(),
                    "the options do not know allowInsecureHttp; the scheme opt-in is checked later");
        }

        @Test
        @DisplayName("Should copy the input collection defensively and expose an unmodifiable list")
        void shouldCopyDefensively() {
            List<String> input = new ArrayList<>(List.of("https://a.example/api", "https://b.example/api"));
            var options = AuthorizationRequestOptions.builder().resources(input).build();

            input.set(0, "https://other.example/api");
            List<String> resources = options.getResources();

            assertAll("immutable copy",
                    () -> assertEquals(List.of("https://a.example/api", "https://b.example/api"), resources,
                            "a later change to the caller's list does not reach the options"),
                    () -> assertThrows(UnsupportedOperationException.class,
                            () -> resources.add("https://c.example/api"),
                            "the resource list cannot be changed through the getter"));
        }

        @Test
        @DisplayName("Should use the configured resources when no override is set")
        void shouldUseConfiguredResourcesByDefault() {
            var configuration = configuration(false, "https://a.example/api", "https://b.example/api");

            assertEquals(List.of("https://a.example/api", "https://b.example/api"),
                    AuthorizationRequestOptions.DEFAULTS.effectiveResources(configuration),
                    "the configured list in configured order");
        }

        @Test
        @DisplayName("Should resolve to no resource when neither the call nor the configuration names one")
        void shouldResolveToEmpty() {
            assertEquals(List.of(), AuthorizationRequestOptions.DEFAULTS.effectiveResources(configuration(false)));
        }

        @Test
        @DisplayName("Should replace the configured resources with the override, never merging them")
        void shouldReplaceNotMerge() {
            var configuration = configuration(false, "https://configured.example/api");
            var options = AuthorizationRequestOptions.builder()
                    .resources(List.of("https://call-b.example/api", "https://call-a.example/api"))
                    .build();

            assertEquals(List.of("https://call-b.example/api", "https://call-a.example/api"),
                    options.effectiveResources(configuration),
                    "the per-call list alone, in its own order");
        }

        @Test
        @DisplayName("Should refuse an http override when the configuration does not allow insecure http")
        void shouldRefuseHttpOverrideWithoutOptIn() {
            String httpValue = "http://" + MARKER_HOST + "/api";
            var options = AuthorizationRequestOptions.builder().resources(List.of(httpValue)).build();
            var optedOut = configuration(false);

            var exception = assertThrows(IllegalArgumentException.class,
                    () -> options.effectiveResources(optedOut),
                    "the scheme opt-in is re-checked before any request is built");

            assertAll("http override",
                    () -> assertEquals("resources entry 0 is refused: "
                            + "a resource indicator must be a TLS (https) URI unless insecure http is allowed",
                            exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the value does not appear"),
                    () -> assertEquals(List.of(httpValue), options.effectiveResources(configuration(true)),
                            "accepted when the configuration allows insecure http"));
        }
    }

    @Nested
    @DisplayName("ResponseMode.of")
    class ResponseModeOf {

        @ParameterizedTest
        @EnumSource(ResponseMode.class)
        @DisplayName("Should map every supported wire value to its constant")
        void shouldMapSupportedValue(ResponseMode mode) {
            assertSame(mode, ResponseMode.of(mode.wireValue()), "round trip of " + mode.wireValue());
        }

        @Test
        @DisplayName("Should carry the exact wire values")
        void shouldCarryExactWireValues() {
            assertAll("wire values",
                    () -> assertEquals("form_post", ResponseMode.FORM_POST.wireValue()),
                    () -> assertEquals("query", ResponseMode.QUERY.wireValue()));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = " ")
        @DisplayName("Should refuse a null or blank value, naming the parameter")
        void shouldRefuseBlankValue(String value) {
            var exception = assertThrows(IllegalArgumentException.class, () -> ResponseMode.of(value),
                    "response_mode refuses a blank value");

            assertEquals("response_mode must not be null or blank", exception.getMessage());
        }

        @ParameterizedTest
        @ValueSource(strings = {"fragment", "query.jwt", "jwt", "FORM_POST", "Form_Post", "QUERY", "Query",
                " query", "query "})
        @DisplayName("Should refuse an unsupported or case-mismatched value with the fixed text")
        void shouldRefuseUnsupportedValue(String value) {
            var exception = assertThrows(IllegalArgumentException.class, () -> ResponseMode.of(value),
                    "response_mode refuses " + value);

            assertEquals("unsupported response_mode value", exception.getMessage());
        }

        @Test
        @DisplayName("Control: should not echo the refused value, so a CR LF it carries reaches no message")
        void shouldNotEchoRefusedValue() {
            String refused = "query.x" + Generators.letterStrings(6, 12).next() + "\r\n";

            var exception = assertThrows(IllegalArgumentException.class, () -> ResponseMode.of(refused));

            assertAll("no echo",
                    () -> assertEquals("unsupported response_mode value", exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(refused.strip()),
                            "the supplied value does not appear in the message"),
                    () -> assertFalse(exception.getMessage().contains("\r") || exception.getMessage().contains("\n"),
                            "no CR or LF reaches the message"));
        }
    }

    @Nested
    @DisplayName("Prompt.of")
    class PromptOf {

        @ParameterizedTest
        @EnumSource(Prompt.class)
        @DisplayName("Should map every supported wire value to its constant")
        void shouldMapSupportedValue(Prompt prompt) {
            assertSame(prompt, Prompt.of(prompt.wireValue()), "round trip of " + prompt.wireValue());
        }

        @Test
        @DisplayName("Should carry the exact wire values")
        void shouldCarryExactWireValues() {
            assertAll("wire values",
                    () -> assertEquals("none", Prompt.NONE.wireValue()),
                    () -> assertEquals("login", Prompt.LOGIN.wireValue()),
                    () -> assertEquals("consent", Prompt.CONSENT.wireValue()),
                    () -> assertEquals("select_account", Prompt.SELECT_ACCOUNT.wireValue()));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = " ")
        @DisplayName("Should refuse a null or blank value, naming the parameter")
        void shouldRefuseBlankValue(String value) {
            var exception = assertThrows(IllegalArgumentException.class, () -> Prompt.of(value),
                    "prompt refuses a blank value");

            assertEquals("prompt must not be null or blank", exception.getMessage());
        }

        @ParameterizedTest
        @ValueSource(strings = {"create", "login consent", "NONE", "Login", "SELECT_ACCOUNT", "select-account",
                " login", "login "})
        @DisplayName("Should refuse an unsupported or case-mismatched value with the fixed text")
        void shouldRefuseUnsupportedValue(String value) {
            var exception = assertThrows(IllegalArgumentException.class, () -> Prompt.of(value),
                    "prompt refuses " + value);

            assertEquals("unsupported prompt value", exception.getMessage());
        }

        @Test
        @DisplayName("Control: should not echo the refused value, so an LF it carries reaches no message")
        void shouldNotEchoRefusedValue() {
            String refused = "login" + Generators.letterStrings(6, 12).next() + "\n";

            var exception = assertThrows(IllegalArgumentException.class, () -> Prompt.of(refused));

            assertAll("no echo",
                    () -> assertEquals("unsupported prompt value", exception.getMessage()),
                    () -> assertFalse(exception.getMessage().contains(refused.strip()),
                            "the supplied value does not appear in the message"),
                    () -> assertFalse(exception.getMessage().contains("\n"), "no LF reaches the message"));
        }
    }
}
