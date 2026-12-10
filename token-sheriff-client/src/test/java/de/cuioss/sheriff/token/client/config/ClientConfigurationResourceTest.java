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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the configured RFC 8707 resource list of {@link ClientConfiguration}: its default, its order
 * and immutability, and its construction-time validation through {@link ResourceIndicatorValidator}
 * against the configuration's own {@code allowInsecureHttp}.
 */
@EnableGeneratorController
@DisplayName("ClientConfiguration resource indicators (RFC 8707)")
class ClientConfigurationResourceTest {

    /** A distinctive host part, so an echo of the refused value in a message is detectable. */
    private static final String MARKER_HOST = "rs-marker-7f3a.example";

    private static ClientConfiguration.ClientConfigurationBuilder builder() {
        return ClientConfiguration.builder()
                .issuer("https://" + Generators.letterStrings(3, 12).next() + ".example.com")
                .clientId(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .clientSecret(Generators.nonBlankStrings().next());
    }

    @Test
    @DisplayName("Should hold the one configured resource")
    void shouldHoldSingleResource() {
        var configuration = builder().resource("https://rs.example/api").build();

        assertEquals(List.of("https://rs.example/api"), configuration.getResources());
    }

    @Test
    @DisplayName("Should default to an empty resource list")
    void shouldDefaultToEmpty() {
        var configuration = builder().build();

        assertEquals(List.of(), configuration.getResources(), "no resource(...) means no resource anywhere");
    }

    @Test
    @DisplayName("Should keep several resources in configured order")
    void shouldKeepOrder() {
        List<String> resources = IntStream.range(0, 4)
                .mapToObj(i -> "https://" + Generators.letterStrings(3, 8).next() + i + ".example/api")
                .toList();

        var configuration = builder().resources(resources).build();

        assertEquals(resources, configuration.getResources(), "request order is configured order");
    }

    @Test
    @DisplayName("Should store an immutable copy of the configured list")
    void shouldStoreImmutableCopy() {
        List<String> input = new ArrayList<>(List.of("https://a.example/api", "https://b.example/api"));
        var configuration = builder().resources(input).build();

        input.set(0, "https://other.example/api");
        List<String> stored = configuration.getResources();

        assertAll("immutable copy",
                () -> assertEquals(List.of("https://a.example/api", "https://b.example/api"), stored,
                        "a later change to the caller's list does not reach the configuration"),
                () -> assertThrows(UnsupportedOperationException.class, () -> stored.add("https://c.example/api"),
                        "the stored list cannot be changed through the getter"));
    }

    @Test
    @DisplayName("Should take part in equals, so configurations naming different resources differ")
    void shouldTakePartInEquals() {
        String issuer = "https://" + Generators.letterStrings(3, 12).next() + ".example.com";
        String clientId = Generators.nonBlankStrings().next();
        String secret = Generators.nonBlankStrings().next();
        var base = ClientConfiguration.builder().issuer(issuer).clientId(clientId)
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC).clientSecret(secret).build();
        var withResource = ClientConfiguration.builder().issuer(issuer).clientId(clientId)
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC).clientSecret(secret)
                .resource("https://rs.example/api").build();

        assertNotEquals(base, withResource, "the resource list is part of the value");
    }

    // The display name carries the index only: the variants hold control characters that must not reach
    // a test report.
    @ParameterizedTest(name = "refuses variant #{index}")
    @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
    @DisplayName("Should refuse an invalid resource at build time, naming the index but never the value")
    void shouldRefuseInvalidResource(String value, String expectedReason) {
        var configurationBuilder = builder().allowInsecureHttp(true)
                .resource("https://first.example/api")
                .resource(value);

        var exception = assertThrows(IllegalArgumentException.class, configurationBuilder::build,
                "an invalid resource never reaches a built configuration");

        assertAll("refusal",
                () -> assertEquals("resources entry 1 is refused: " + expectedReason, exception.getMessage()),
                () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the value does not appear"),
                () -> assertNull(exception.getCause(), "no cause could echo the value"));
    }

    @Test
    @DisplayName("Should refuse a duplicate resource at build time")
    void shouldRefuseDuplicate() {
        String value = "https://" + MARKER_HOST + "/api";
        var configurationBuilder = builder().resource(value).resource(value);

        var exception = assertThrows(IllegalArgumentException.class, configurationBuilder::build);

        assertAll("duplicate",
                () -> assertEquals("resources entry 1 is refused: " + ResourceIndicatorValidator.DUPLICATE,
                        exception.getMessage()),
                () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the value does not appear"));
    }

    @Test
    @DisplayName("Should refuse more than MAX_RESOURCES resources at build time")
    void shouldRefuseListOverBound() {
        var configurationBuilder = builder();
        IntStream.rangeClosed(0, ResourceIndicatorValidator.MAX_RESOURCES)
                .forEach(i -> configurationBuilder.resource("https://rs" + i + ".example/api"));

        var exception = assertThrows(IllegalArgumentException.class, configurationBuilder::build);

        assertEquals("resources must hold at most 16 entries, but held 17", exception.getMessage());
    }

    @Test
    @DisplayName("Should refuse an http resource unless allowInsecureHttp is set")
    void shouldAcceptHttpOnlyWithOptIn() {
        String httpValue = "http://" + MARKER_HOST + "/api";
        var optedOut = builder().resource(httpValue);

        var exception = assertThrows(IllegalArgumentException.class, optedOut::build,
                "http is refused without the opt-in");
        var optedIn = builder().allowInsecureHttp(true).resource(httpValue).build();

        assertAll("http opt-in",
                () -> assertEquals("resources entry 0 is refused: " + ResourceIndicatorValidator.INSECURE_SCHEME,
                        exception.getMessage()),
                () -> assertFalse(exception.getMessage().contains(MARKER_HOST), "the value does not appear"),
                () -> assertEquals(List.of(httpValue), optedIn.getResources(), "http is accepted with the opt-in"));
    }
}
