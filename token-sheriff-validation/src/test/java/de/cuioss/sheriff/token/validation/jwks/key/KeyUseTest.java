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
package de.cuioss.sheriff.token.validation.jwks.key;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages.WARN;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.JwksLoaderFactory;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler.Algorithm;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a key set says about the use of a key: {@code use} (RFC 7517 section 4.2) and {@code key_ops}
 * (section 4.3) are honoured, and a private member that has no place in a published key is reported.
 */
@EnableTestLogger
@DisplayName("The declared use of a key")
class KeyUseTest {

    private static final String KID = InMemoryKeyMaterialHandler.DEFAULT_KEY_ID;

    @Nested
    @DisplayName("use and key_ops")
    class DeclaredUse {

        @ParameterizedTest
        @ValueSource(strings = {
                "\"use\":\"enc\"",
                "\"use\":\"SIG\"",
                "\"use\":\"\"",
                "\"key_ops\":[\"encrypt\"]",
                "\"key_ops\":[]",
                "\"key_ops\":[null]",
                "\"use\":\"sig\",\"key_ops\":[\"wrapKey\"]",
                "\"use\":\"enc\",\"key_ops\":[\"verify\"]"
        })
        @DisplayName("Should skip a key that is not published to verify signatures")
        void shouldSkipKeyOfAnotherUse(String members) {
            JwksLoader loader = load(keySet(Algorithm.RS256, members));

            assertAll(
                    () -> assertTrue(loader.getKeyInfo(KID).isEmpty(), "the key must not be installed"),
                    () -> assertNotEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "\"use\":\"sig\"",
                "\"use\":null",
                "\"key_ops\":[\"verify\"]",
                "\"key_ops\":[\"sign\",\"verify\"]",
                "\"use\":\"sig\",\"key_ops\":[\"verify\"]",
                "\"x-other\":\"enc\""
        })
        @DisplayName("Should load a key that is published to verify signatures, or says nothing")
        void shouldLoadKeyForSignatures(String members) {
            JwksLoader loader = load(keySet(Algorithm.RS256, members));

            assertAll(
                    () -> assertTrue(loader.getKeyInfo(KID).isPresent(), "the key must be installed"),
                    () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        }
    }

    @Nested
    @DisplayName("Private members")
    class PrivateMembers {

        private static final String SECRET = "c2VjcmV0LXZhbHVl";

        @ParameterizedTest
        @FieldSource("de.cuioss.sheriff.token.commons.transport.JwkKey#PRIVATE_MEMBERS")
        @DisplayName("Should report a published private member once, without its value, and keep the key")
        void shouldReportPrivateMember(String member) {
            JwksLoader loader = load(keySet(Algorithm.RS256, "\"%s\":\"%s\"".formatted(member, SECRET)));

            assertTrue(loader.getKeyInfo(KID).isPresent(), "the key stays usable");
            assertSingleReport();
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, SECRET);
        }

        @ParameterizedTest
        @EnumSource(value = Algorithm.class, names = {"ES256", "ED_DSA"})
        @DisplayName("Should report the private member of an EC and an OKP key")
        void shouldReportPrivateMemberOfOtherKeyTypes(Algorithm algorithm) {
            load(keySet(algorithm, "\"d\":\"" + SECRET + "\""));

            assertSingleReport();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "\"oth\":[{\"r\":\"c2VjcmV0\",\"d\":\"c2VjcmV0\",\"t\":\"c2VjcmV0\"}]",
                "\"d\":\"c2VjcmV0\",\"p\":\"c2VjcmV0\",\"use\":\"enc\"",
                "\"d\":5"
        })
        @DisplayName("Should write one report for an array, for several members, for a skipped key and for a number")
        void shouldReportOncePerKey(String members) {
            load(keySet(Algorithm.RS256, members));

            assertSingleReport();
        }

        @Test
        @DisplayName("Should write no report for a public key")
        void shouldNotReportPublicKey() {
            load(InMemoryKeyMaterialHandler.createDefaultJwks());

            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN,
                    WARN.JWK_PRIVATE_MEMBER_PUBLISHED.resolveIdentifierString());
        }

        private void assertSingleReport() {
            var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    WARN.JWK_PRIVATE_MEMBER_PUBLISHED.resolveIdentifierString());
            assertEquals(1, records.size(), "exactly one report");
            assertTrue(records.getFirst().getMessage().contains(KID), records.getFirst().getMessage());
        }
    }

    private static JwksLoader load(String jwks) {
        JwksLoader loader = JwksLoaderFactory.createInMemoryLoader(jwks);
        loader.initJWKSLoader(new SecurityEventCounter()).join();
        return loader;
    }

    private static String keySet(Algorithm algorithm, String members) {
        String jwks = InMemoryKeyMaterialHandler.createDefaultJwks(algorithm);
        assertTrue(jwks.contains("\"kty\""), jwks);
        return jwks.replaceFirst("\"kty\"", members.replace("$", "\\$") + ",\"kty\"");
    }
}
