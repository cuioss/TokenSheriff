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
package de.cuioss.sheriff.token.validation.pipeline;

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.sheriff.token.validation.test.junit.TestTokenSource;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;
import de.cuioss.test.generator.impl.CollectionGenerator;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.tools.logging.CuiLogger;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link TokenBuilder}.
 */
@EnableGeneratorController
@DisplayName("Tests TokenBuilder functionality")
class TokenBuilderTest {

    private TokenBuilder tokenBuilder;

    private SecurityEventCounter securityEventCounter;

    /**
     * Converts a JsonObject to MapRepresentation using DSL-JSON parsing.
     * This ensures proper DSL-JSON validation and type handling.
     */
    private static MapRepresentation convertJsonObjectToMapRepresentation(JsonObject jsonObject) {
        try {
            String json = jsonObject.toString();
            DslJson<Object> dslJson = ParserConfig.builder().build().getDslJson();
            return MapRepresentation.fromJson(dslJson, json);
        } catch (IOException e) {
            throw new AssertionError("Failed to convert JsonObject to MapRepresentation", e);
        }
    }

    @BeforeEach
    void setUp() {
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("test-issuer")
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .build();

        securityEventCounter = new SecurityEventCounter();
        tokenBuilder = new TokenBuilder(issuerConfig, securityEventCounter);
    }

    @Nested
    @DisplayName("AccessToken Tests")
    class AccessTokenTests {

        @ParameterizedTest
        @TestTokenSource(value = TokenType.ACCESS_TOKEN, count = 2)
        @DisplayName("createAccessToken should create AccessTokenContent from DecodedJwt")
        void createAccessTokenShouldCreateAccessTokenContent(TestTokenHolder tokenHolder) {
            DecodedJwt decodedJwt = tokenHolder.asDecodedJwt();

            Optional<AccessTokenContent> result = tokenBuilder.createAccessToken(decodedJwt);
            assertTrue(result.isPresent(), "Should return AccessTokenContent");
            AccessTokenContent accessTokenContent = result.get();

            assertEquals(TokenType.ACCESS_TOKEN, accessTokenContent.getTokenType(), "Token type should be ACCESS_TOKEN");
            assertEquals(decodedJwt.rawToken(), accessTokenContent.getRawToken(), "Raw token should match");
            assertFalse(accessTokenContent.getClaims().isEmpty(), "Claims should not be empty");
            assertTrue(accessTokenContent.getClaims().containsKey(ClaimName.SUBJECT.getName()),
                    "Claims should contain subject");
            assertTrue(accessTokenContent.getClaims().containsKey(ClaimName.ISSUER.getName()),
                    "Claims should contain issuer");
        }

        @Test
        @DisplayName("createAccessToken should handle DecodedJwt with empty body")
        void createAccessTokenShouldHandleDecodedJwtWithEmptyBody() {
            var emptyHeader = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
            DecodedJwt decodedJwt = new DecodedJwt(emptyHeader, new MapRepresentation(Map.of()), null, new String[]{"", "", ""}, "test-validation");

            Optional<AccessTokenContent> result = tokenBuilder.createAccessToken(decodedJwt);
            assertTrue(result.isEmpty(), "Should return empty Optional when body is empty");
        }
    }

    @Nested
    @DisplayName("IdToken Tests")
    class IdTokenTests {

        @ParameterizedTest
        @TestTokenSource(value = TokenType.ID_TOKEN, count = 2)
        @DisplayName("createIdToken should create IdTokenContent from DecodedJwt")
        void createIdTokenShouldCreateIdTokenContent(TestTokenHolder tokenHolder) {
            DecodedJwt decodedJwt = tokenHolder.asDecodedJwt();

            Optional<IdTokenContent> result = tokenBuilder.createIdToken(decodedJwt, null);
            assertTrue(result.isPresent(), "Should return IdTokenContent");
            IdTokenContent idTokenContent = result.get();

            assertEquals(TokenType.ID_TOKEN, idTokenContent.getTokenType(), "Token type should be ID_TOKEN");
            assertEquals(decodedJwt.rawToken(), idTokenContent.getRawToken(), "Raw token should match");
            assertFalse(idTokenContent.getClaims().isEmpty(), "Claims should not be empty");
            assertTrue(idTokenContent.getClaims().containsKey(ClaimName.SUBJECT.getName()),
                    "Claims should contain subject");
            assertTrue(idTokenContent.getClaims().containsKey(ClaimName.ISSUER.getName()),
                    "Claims should contain issuer");
            assertTrue(idTokenContent.getClaims().containsKey(ClaimName.AUDIENCE.getName()),
                    "Claims should contain audience");
        }

        @Test
        @DisplayName("createIdToken should handle DecodedJwt with empty body")
        void createIdTokenShouldHandleDecodedJwtWithEmptyBody() {
            var emptyHeader = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
            DecodedJwt decodedJwt = new DecodedJwt(emptyHeader, new MapRepresentation(Map.of()), null, new String[]{"", "", ""}, "test-validation");

            Optional<IdTokenContent> result = tokenBuilder.createIdToken(decodedJwt, null);
            assertTrue(result.isEmpty(), "Should return empty Optional when body is empty");
        }
    }

    @Nested
    @DisplayName("Claim Mapping Tests")
    class ClaimMappingTests {

        private static final String CUSTOM_CLAIM = "custom-claim";

        private static final String AMR = "amr";

        private TokenBuilder builderWithMapper(ClaimMapper mapper) {
            return new TokenBuilder(IssuerConfig.builder()
                    .issuerIdentifier("test-issuer")
                    .jwksContent("{\"keys\":[]}")
                    .audienceValidationDisabled(true)
                    .claimMapper(CUSTOM_CLAIM, mapper)
                    .build(), securityEventCounter);
        }

        private DecodedJwt decodedJwtWithBody(Map<String, Object> body) {
            var emptyHeader = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
            return new DecodedJwt(emptyHeader, new MapRepresentation(body), null, new String[]{"", "", ""},
                    "test-validation");
        }

        @Test
        @DisplayName("A mapper throwing a RuntimeException is translated to a MISSING_CLAIM TokenValidationException")
        void translatesMapperRuntimeExceptionToMissingClaim() {
            IllegalStateException cause = new IllegalStateException(Generators.letterStrings(5, 20).next());
            TokenBuilder builder = builderWithMapper((map, name) -> {
                throw cause;
            });
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(CUSTOM_CLAIM, Generators.letterStrings(5, 20).next()));

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> builder.createAccessToken(decodedJwt));

            assertAll("the mapper failure is reported as a malformed claim",
                    () -> assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType()),
                    () -> assertEquals("Malformed claim '" + CUSTOM_CLAIM + "': " + cause.getMessage(),
                            exception.getMessage()),
                    () -> assertSame(cause, exception.getCause()));
        }

        @Test
        @DisplayName("A mapper throwing a RuntimeException increments the MISSING_CLAIM count by exactly one")
        void countsMissingClaimWhenMapperThrowsRuntimeException() {
            TokenBuilder builder = builderWithMapper((map, name) -> {
                throw new IllegalArgumentException(Generators.letterStrings(5, 20).next());
            });
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(CUSTOM_CLAIM, Generators.letterStrings(5, 20).next()));
            long countBefore = securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM);

            assertThrows(TokenValidationException.class, () -> builder.createAccessToken(decodedJwt));

            assertEquals(countBefore + 1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM),
                    "A mapper failure must be counted as exactly one MISSING_CLAIM event");
        }

        @Test
        @DisplayName("A mapper throwing a TokenValidationException propagates that same instance and counts it once under its own event type")
        void propagatesMapperTokenValidationExceptionAsIs() {
            TokenValidationException thrown = new TokenValidationException(
                    SecurityEventCounter.EventType.INVALID_JWT_FORMAT, Generators.letterStrings(5, 20).next());
            TokenBuilder builder = builderWithMapper((map, name) -> {
                throw thrown;
            });
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(CUSTOM_CLAIM, Generators.letterStrings(5, 20).next()));

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> builder.createAccessToken(decodedJwt));

            assertAll("the mapper's own exception is passed through unchanged and counted once under its own event type",
                    () -> assertSame(thrown, exception),
                    () -> assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.INVALID_JWT_FORMAT),
                            "A propagated TokenValidationException must be counted once under its own event type"),
                    () -> assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM),
                            "A propagated TokenValidationException of another event type must not add a MISSING_CLAIM event"));
        }

        @Test
        @DisplayName("A mapper throwing a MISSING_CLAIM TokenValidationException is counted exactly once")
        void countsMapperMissingClaimExceptionOnce() {
            TokenValidationException thrown = new TokenValidationException(
                    SecurityEventCounter.EventType.MISSING_CLAIM, Generators.letterStrings(5, 20).next());
            TokenBuilder builder = builderWithMapper((map, name) -> {
                throw thrown;
            });
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(CUSTOM_CLAIM, Generators.letterStrings(5, 20).next()));

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> builder.createAccessToken(decodedJwt));

            assertAll("a mapper's own MISSING_CLAIM rejection is propagated unchanged and counted once, not twice",
                    () -> assertSame(thrown, exception),
                    () -> assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM),
                            "A propagated MISSING_CLAIM exception must be counted exactly once"));
        }

        @Test
        @DisplayName("A mapper returning null omits the claim")
        void omitsClaimWhenMapperReturnsNull() {
            TokenBuilder builder = builderWithMapper((map, name) -> null);
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(
                    CUSTOM_CLAIM, Generators.letterStrings(5, 20).next(),
                    ClaimName.SUBJECT.getName(), Generators.letterStrings(5, 20).next()));

            Map<String, ClaimValue> claims = builder.createAccessToken(decodedJwt).orElseThrow().getClaims();

            assertAll("only the null-mapped claim is omitted",
                    () -> assertFalse(claims.containsKey(CUSTOM_CLAIM)),
                    () -> assertTrue(claims.containsKey(ClaimName.SUBJECT.getName())));
        }

        @Test
        @DisplayName("Unknown claims are mapped by identity, non-string values stringified")
        void mapsUnknownClaimsByIdentity() {
            String stringValue = Generators.letterStrings(5, 20).next();
            int numericValue = Generators.integers(1, 10_000).next();
            DecodedJwt decodedJwt = decodedJwtWithBody(Map.of(
                    "unknown-string", stringValue,
                    "unknown-number", numericValue));

            Map<String, ClaimValue> claims = tokenBuilder.createAccessToken(decodedJwt).orElseThrow().getClaims();

            assertAll("unknown claims keep their value as a plain string",
                    () -> assertEquals(stringValue, claims.get("unknown-string").getOriginalString()),
                    () -> assertEquals(String.valueOf(numericValue), claims.get("unknown-number").getOriginalString()));
        }

        @Test
        @DisplayName("An amr array of strings is mapped to a string list carrying every method")
        void mapsAmrArrayOfStringsToStringList() {
            String first = Generators.letterStrings(2, 10).next();
            String second = Generators.letterStrings(2, 10).next();
            MapRepresentation body = convertJsonObjectToMapRepresentation(Json.createObjectBuilder()
                    .add(ClaimName.SUBJECT.getName(), Generators.letterStrings(5, 20).next())
                    .add(AMR, Json.createArrayBuilder().add(first).add(second))
                    .build());
            String plainStringForm = body.getValue(AMR).orElseThrow().toString();

            ClaimValue amr = tokenBuilder.createIdToken(decodedJwtWithBody(body.data()), null).orElseThrow()
                    .getClaims().get(AMR);

            assertAll("every authentication method is kept as its own element",
                    () -> assertEquals(ClaimValueType.STRING_LIST, amr.getType()),
                    () -> assertEquals(List.of(first, second), amr.getAsList()),
                    () -> assertEquals(plainStringForm, amr.getOriginalString(),
                            "The original string must stay the one the plain-string fallback produces"));
        }

        @Test
        @DisplayName("An amr array with a non-string element stays a plain string")
        void keepsAmrArrayWithNonStringElementAsPlainString() {
            MapRepresentation body = convertJsonObjectToMapRepresentation(Json.createObjectBuilder()
                    .add(AMR, Json.createArrayBuilder()
                            .add(Generators.letterStrings(2, 10).next())
                            .add(Generators.integers(1, 10_000).next()))
                    .build());
            String plainStringForm = body.getValue(AMR).orElseThrow().toString();

            ClaimValue amr = tokenBuilder.createIdToken(decodedJwtWithBody(body.data()), null).orElseThrow()
                    .getClaims().get(AMR);

            assertAll("a mixed array is not read as a list of methods",
                    () -> assertEquals(ClaimValueType.STRING, amr.getType()),
                    () -> assertEquals(plainStringForm, amr.getOriginalString()));
        }

        @Test
        @DisplayName("An array of strings under another unknown claim stays a plain string")
        void keepsOtherUnknownArrayClaimAsPlainString() {
            MapRepresentation body = convertJsonObjectToMapRepresentation(Json.createObjectBuilder()
                    .add(CUSTOM_CLAIM, Json.createArrayBuilder()
                            .add(Generators.letterStrings(2, 10).next())
                            .add(Generators.letterStrings(2, 10).next()))
                    .build());

            ClaimValue custom = tokenBuilder.createIdToken(decodedJwtWithBody(body.data()), null).orElseThrow()
                    .getClaims().get(CUSTOM_CLAIM);

            assertEquals(ClaimValueType.STRING, custom.getType(),
                    "Only amr is read as a list by the fallback");
        }

        @Test
        @DisplayName("A mapper configured for amr takes precedence over the list fallback")
        void usesConfiguredAmrMapper() {
            ClaimValue mapped = ClaimValue.forPlainString(Generators.letterStrings(5, 20).next());
            TokenBuilder builder = new TokenBuilder(IssuerConfig.builder()
                    .issuerIdentifier("test-issuer")
                    .jwksContent("{\"keys\":[]}")
                    .audienceValidationDisabled(true)
                    .claimMapper(AMR, (map, name) -> mapped)
                    .build(), securityEventCounter);
            MapRepresentation body = convertJsonObjectToMapRepresentation(Json.createObjectBuilder()
                    .add(AMR, Json.createArrayBuilder().add(Generators.letterStrings(2, 10).next()))
                    .build());

            ClaimValue amr = builder.createIdToken(decodedJwtWithBody(body.data()), null).orElseThrow()
                    .getClaims().get(AMR);

            assertSame(mapped, amr, "The configured mapper's value must be used unchanged");
        }
    }

    @Nested
    @DisplayName("RefreshToken Claims Tests")
    class RefreshTokenClaimsTests {

        @Test
        @DisplayName("extractClaimsForRefreshToken should extract claims from JsonObject")
        void extractClaimsForRefreshTokenShouldExtractClaims() {

            JsonObject jsonObject = Json.createObjectBuilder()
                    .add("sub", "test-subject")
                    .add("iss", "test-issuer")
                    .add("custom-claim", "custom-value")
                    .build();

            Map<String, ClaimValue> claims = TokenBuilder.extractClaimsForRefreshToken(convertJsonObjectToMapRepresentation(jsonObject));
            assertNotNull(claims, "Claims should not be null");
            assertFalse(claims.isEmpty(), "Claims should not be empty");
            assertEquals(3, claims.size(), "Should extract all claims");

            assertTrue(claims.containsKey("sub"), "Claims should contain subject");
            assertEquals("test-subject", claims.get("sub").getOriginalString(), "Subject claim value should match");

            assertTrue(claims.containsKey("iss"), "Claims should contain issuer");
            assertEquals("test-issuer", claims.get("iss").getOriginalString(), "Issuer claim value should match");

            assertTrue(claims.containsKey("custom-claim"), "Claims should contain custom claim");
            assertEquals("custom-value", claims.get("custom-claim").getOriginalString(), "Custom claim value should match");
        }

        @Test
        @DisplayName("extractClaimsForRefreshToken should handle empty JsonObject")
        void extractClaimsForRefreshTokenShouldHandleEmptyJsonObject() {
            JsonObject jsonObject = Json.createObjectBuilder().build();

            Map<String, ClaimValue> claims = TokenBuilder.extractClaimsForRefreshToken(convertJsonObjectToMapRepresentation(jsonObject));
            assertNotNull(claims, "Claims should not be null");
            assertTrue(claims.isEmpty(), "Claims should be empty");
        }
    }

    @Nested
    @DisplayName("Thread Safety Tests")
    class ThreadSafetyTests {

        private static final CuiLogger LOGGER = new CuiLogger(ThreadSafetyTests.class);
        private static final int CONCURRENT_THREADS = 8;

        @Test
        @DisplayName("TokenBuilder should be thread-safe under concurrent access")
        void shouldBeThreadSafeUnderConcurrentAccess() throws Exception {
            LOGGER.info("Verifying thread safety of TokenBuilder implementation");

            // Generate test tokens
            TypedGenerator<TestTokenHolder> generator = TestTokenGenerators.accessTokens();
            List<TestTokenHolder> tokenHolders = new CollectionGenerator<>(generator).list(100);
            List<DecodedJwt> testTokens = tokenHolders.stream()
                    .map(TestTokenHolder::asDecodedJwt)
                    .toList();

            final int concurrentIterations = 1000;
            final AtomicInteger errorCount = new AtomicInteger(0);
            final CountDownLatch startLatch = new CountDownLatch(1);
            final CountDownLatch completionLatch = new CountDownLatch(CONCURRENT_THREADS);

            ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_THREADS);

            try {
                for (int i = 0; i < CONCURRENT_THREADS; i++) {
                    executor.submit(() -> {
                        try {
                            startLatch.await();
                            // Each thread gets its own generator for thread-local random access
                            TypedGenerator<DecodedJwt> localGenerator = Generators.fixedValues(testTokens);

                            for (int j = 0; j < concurrentIterations; j++) {
                                DecodedJwt token = localGenerator.next();

                                try {
                                    Optional<AccessTokenContent> result = tokenBuilder.createAccessToken(token);
                                    assertTrue(result.isPresent(), "Token should be created");

                                    // Verify basic claim presence
                                    AccessTokenContent accessToken = result.get();
                                    assertFalse(accessToken.getClaims().isEmpty(), "Claims should not be empty");
                                    assertTrue(accessToken.getClaims().containsKey("iss"), "Should contain issuer");
                                    assertTrue(accessToken.getClaims().containsKey("sub"), "Should contain subject");
                                } catch (IllegalArgumentException | IllegalStateException e) {
                                    LOGGER.error(e, "Error in concurrent test");
                                    errorCount.incrementAndGet();
                                }
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            completionLatch.countDown();
                        }
                    });
                }

                // Start all threads
                startLatch.countDown();

                // Wait for completion
                assertTrue(completionLatch.await(30, TimeUnit.SECONDS), "Concurrent test should complete");
                assertEquals(0, errorCount.get(), "No errors should occur during concurrent access");

            } finally {
                executor.shutdownNow();
            }

            LOGGER.info("Concurrent access verification completed successfully");
        }
    }

}
