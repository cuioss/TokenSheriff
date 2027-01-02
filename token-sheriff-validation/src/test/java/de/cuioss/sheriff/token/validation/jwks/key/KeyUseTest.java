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

import com.dslplatform.json.JsonAttribute;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwkKey;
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
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.stream.Stream;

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
                "\"key_ops\":[1]",
                "\"key_ops\":\"verify\"",
                "\"use\":5",
                "\"use\":[\"sig\"]",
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

    @ParameterizedTest
    @MethodSource("oddMembers")
    @DisplayName("Should load the good key beside a key with an odd member")
    void shouldLoadTheGoodKeyBesideAnOddOne(String members) {
        String odd = keySet(Algorithm.RS256, members);
        String good = InMemoryKeyMaterialHandler.createJwks(Algorithm.ES256, "good-key");
        String both = odd.substring(0, odd.lastIndexOf(']')) + "," + good.substring(good.indexOf('[') + 1);

        JwksLoader loader = load(both);

        assertTrue(loader.getKeyInfo("good-key").isPresent(), both.substring(0, Math.min(both.length(), 200)));
    }

    static Stream<String> oddMembers() {
        String longText = "\"" + "A".repeat(20_000) + "\"";
        return Stream.of("\"use\":5", "\"use\":{\"a\":[]}", "\"key_ops\":\"verify\"", "\"key_ops\":[1,{}]", "\"d\":null",
                "\"d\":-1.5e3", "\"d\":1e2147483648", "\"use\":-1e-2147483649", "\"key_ops\":[1e2147483648]",
                "\"k\":\"a\\qb\"", "\"use\":[[[1]]]",
                "\"d\":true", "\"d\":" + longText, "\"oth\":[{\"d\":" + longText + "}]",
                "\"oth\":[\"]\",\"\\\"]\",{\"a\":\"}\"}]", "\"oth\":" + "[".repeat(50_000) + "]".repeat(50_000));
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

        @Test
        @DisplayName("Should look for the same private members in a key set and in a DPoP proof")
        void shouldReadEveryPrivateMember() {
            // A key set is read with the names of the annotation, the key of a DPoP proof with the set. The
            // annotation is not visible to reflection, ArchUnit reads it from the class file.
            JsonAttribute attribute = new ClassFileImporter().importClasses(JwkKey.class).get(JwkKey.class)
                    .getField("privateMember").getAnnotationOfType(JsonAttribute.class);

            Set<String> read = new HashSet<>(List.of(attribute.alternativeNames()));
            read.add(attribute.name());

            assertEquals(JwkKey.PRIVATE_MEMBERS, read);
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
        return jwks.replaceFirst("\"kty\"", Matcher.quoteReplacement(members + ",\"kty\""));
    }
}
