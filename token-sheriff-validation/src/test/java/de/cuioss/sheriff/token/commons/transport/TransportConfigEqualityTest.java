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
package de.cuioss.sheriff.token.commons.transport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the transport configuration objects compare and print: {@link HttpJwksLoaderConfig} and
 * {@link EgressPolicy} take every setting that decides where a request goes and how it is checked
 * into {@code equals}, a policy prints the hosts it opens, and one {@link WellKnownConfig} builder
 * names one endpoint.
 */
@DisplayName("Transport configuration: equals, text form and one endpoint per builder")
class TransportConfigEqualityTest {

    private static final String ISSUER = "https://issuer.example.com";

    private static HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder direct(String jwksUrl) {
        return HttpJwksLoaderConfig.builder().jwksUrl(jwksUrl).issuerIdentifier(ISSUER);
    }

    @Test
    @DisplayName("Two configurations with the same settings are equal")
    void shouldEqualAConfigurationWithTheSameSettings() {
        HttpJwksLoaderConfig first = direct("https://keys.example.com/jwks").allowedEgressHost("keys.example.com").build();
        HttpJwksLoaderConfig second = direct("https://keys.example.com/jwks").allowedEgressHost("keys.example.com").build();

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    @DisplayName("Configurations for different hosts differ")
    void shouldDifferByEndpoint() {
        assertNotEquals(direct("https://keys.example.com/jwks").build(),
                direct("https://other.example.com/jwks").build());
    }

    @Test
    @DisplayName("A discovery endpoint and a key set endpoint at the same URI differ")
    void shouldDifferByKindOfEndpoint() {
        String endpoint = "https://keys.example.com/.well-known/openid-configuration";

        assertNotEquals(direct(endpoint).build(),
                HttpJwksLoaderConfig.builder().wellKnownUrl(endpoint).issuerIdentifier(ISSUER).build());
    }

    @Test
    @DisplayName("Configurations differ by egress policy, by parser configuration and by TLS settings")
    void shouldDifferByEgressParserAndTls() {
        String endpoint = "https://keys.example.com/jwks";
        HttpJwksLoaderConfig plain = direct(endpoint).build();

        assertNotEquals(plain, direct(endpoint).allowLoopbackEgress(true).build(), "loopback allowed");
        assertNotEquals(plain, direct(endpoint).allowedEgressHost("169.254.169.254").build(), "allowed host");
        assertNotEquals(plain, direct(endpoint)
                .parserConfig(ParserConfig.builder().maxStringLength(17).build()).build(), "parser configuration");
        assertNotEquals(plain, direct(endpoint).verifyHostname(false).build(), "hostname verification");
    }

    @Test
    @DisplayName("An egress policy with an allowed host neither equals the secure default nor prints as it")
    void shouldCompareAndPrintTheAllowedHosts() {
        EgressPolicy open = EgressPolicy.builder().allowedHost("Metadata.Internal").build();

        assertNotEquals(EgressPolicy.secureDefault(), open);
        assertEquals(EgressPolicy.builder().allowedHost("metadata.internal").build(), open);
        assertNotEquals(EgressPolicy.secureDefault().toString(), open.toString());
        assertTrue(open.toString().contains("allowedHosts=[metadata.internal]"), open.toString());
        assertTrue(EgressPolicy.secureDefault().toString().contains("allowedHosts=[]"),
                EgressPolicy.secureDefault().toString());
    }

    @Test
    @DisplayName("A second well-known endpoint with another value is refused, in both orders")
    void shouldRefuseAContradictingWellKnownEndpoint() {
        var urlFirst = WellKnownConfig.builder().wellKnownUrl("https://a.example.com/.well-known/openid-configuration");
        var uriFirst = WellKnownConfig.builder()
                .wellKnownUri(URI.create("https://a.example.com/.well-known/openid-configuration"));
        URI other = URI.create("https://b.example.com/.well-known/openid-configuration");
        String otherUrl = other.toString();

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> urlFirst.wellKnownUri(other));
        assertEquals("The well-known endpoint is set already, to another value. Call one of wellKnownUrl() and wellKnownUri(), once.",
                refused.getMessage());
        assertThrows(IllegalArgumentException.class, () -> uriFirst.wellKnownUrl(otherUrl));
        assertEquals("https://a.example.com/.well-known/openid-configuration",
                urlFirst.build().getHttpHandler().getUri().toString(), "the first value stays");
    }

    @Test
    @DisplayName("The same well-known endpoint given twice is accepted")
    void shouldAcceptTheSameWellKnownEndpointTwice() {
        String endpoint = "https://a.example.com/.well-known/openid-configuration";

        WellKnownConfig config = WellKnownConfig.builder().wellKnownUrl(endpoint)
                .wellKnownUri(URI.create(endpoint)).build();

        assertEquals(endpoint, config.getHttpHandler().getUri().toString());
    }
}
