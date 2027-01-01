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
package de.cuioss.sheriff.token.validation.jwks.http;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.cache.AccessTokenCacheConfig;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import io.jsonwebtoken.Jwts;
import lombok.Getter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A cached access token is accepted only as long as the key that signed it is: active, or retired within the
 * grace period (VALIDATION-4.5). The check of a cached token never starts the unknown-kid fetch
 * (VALIDATION-4.6).
 */
@EnableTestLogger
@EnableMockWebServer
@DisplayName("A cached token and its signing key")
class CachedTokenSigningKeyTest {

    private static final String ISSUER = "https://cached-key-test.example.com";
    private static final Duration WINDOW = Duration.ofSeconds(30);

    @Getter
    private final UnknownKidJwksDispatcher moduleDispatcher = new UnknownKidJwksDispatcher();

    private final AtomicLong clock = new AtomicLong(1_000L);
    private ScheduledExecutorService executor;

    @BeforeEach
    void setUp() {
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_KEY);
        executor = Executors.newSingleThreadScheduledExecutor();
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @ParameterizedTest(name = "cache size {0}")
    @ValueSource(ints = {100, 0})
    @DisplayName("Should refuse a token whose key was withdrawn without a grace period, cached or not")
    void shouldRefuseTokenOfWithdrawnKey(int cacheSize, URIBuilder uriBuilder) throws Exception {
        try (var validator = validator(uriBuilder, Duration.ZERO, cacheSize)) {
            var request = AccessTokenRequest.of(token(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID));
            validator.createAccessToken(request);
            installRotatedKeySet(validator);
            long refusedBefore = validator.getSecurityEventCounter().getCount(EventType.KEY_NOT_FOUND);

            var refusal = assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertAll(
                    () -> assertEquals(EventType.KEY_NOT_FOUND, refusal.getEventType()),
                    () -> assertEquals(refusedBefore + 1,
                            validator.getSecurityEventCounter().getCount(EventType.KEY_NOT_FOUND)),
                    () -> assertEquals(0,
                            validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT)));
        }
    }

    @Test
    @DisplayName("Should start no fetch for a cached token whose key was withdrawn")
    void shouldNotFetchForCachedToken(URIBuilder uriBuilder) throws Exception {
        try (var validator = validator(uriBuilder, Duration.ZERO, 100)) {
            var request = AccessTokenRequest.of(token(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID));
            validator.createAccessToken(request);
            installRotatedKeySet(validator);
            clock.addAndGet(WINDOW.toNanos());
            int fetchesBefore = moduleDispatcher.getRequestCount();

            assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));
            drainExecutor();

            assertEquals(fetchesBefore, moduleDispatcher.getRequestCount(), "the window is open, and nothing is fetched");
        }
    }

    @Test
    @DisplayName("Should accept a cached token whose key is retired within its grace period")
    void shouldAcceptTokenOfRetiredKeyInGrace(URIBuilder uriBuilder) throws Exception {
        try (var validator = validator(uriBuilder, Duration.ofMinutes(5), 100)) {
            var request = AccessTokenRequest.of(token(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID));
            validator.createAccessToken(request);
            installRotatedKeySet(validator);

            assertDoesNotThrow(() -> validator.createAccessToken(request));

            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT));
        }
    }

    @Test
    @DisplayName("Should answer the second call from the cache while the key set is unchanged")
    void shouldHitCacheUnderUnchangedKeySet(URIBuilder uriBuilder) {
        try (var validator = validator(uriBuilder, Duration.ZERO, 100)) {
            var request = AccessTokenRequest.of(token(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID));
            validator.createAccessToken(request);

            validator.createAccessToken(request);

            assertAll(
                    () -> assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT)),
                    () -> assertEquals(1, moduleDispatcher.getRequestCount()));
        }
    }

    @Test
    @DisplayName("Should validate a cached token in full when its key id names another key")
    void shouldValidateInFullWhenKeyIdNamesAnotherKey() {
        var signingKey = new KeyInfo(InMemoryKeyMaterialHandler.getDefaultPublicKey(), "RS256", InMemoryKeyMaterialHandler.DEFAULT_KEY_ID);
        var otherKey = new KeyInfo(InMemoryKeyMaterialHandler.getPublicKey(InMemoryKeyMaterialHandler.Algorithm.RS256, "other-key"),
                "RS256", InMemoryKeyMaterialHandler.DEFAULT_KEY_ID);
        var loader = new SwitchableKeyLoader(signingKey);
        try (var validator = validator(loader, 100)) {
            var request = AccessTokenRequest.of(token(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID));
            validator.createAccessToken(request);
            loader.key.set(otherKey);

            var refusal = assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertAll(
                    () -> assertEquals(EventType.SIGNATURE_VALIDATION_FAILED, refusal.getEventType()),
                    () -> assertEquals(0, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT)));
        }
    }

    /** A token of an unknown key triggers the one fetch of the window, which installs the rotated key set. */
    private void installRotatedKeySet(TokenValidator validator) throws Exception {
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.ROTATED_KEY);
        var unknown = AccessTokenRequest.of(token("invented-kid"));
        assertThrows(TokenValidationException.class, () -> validator.createAccessToken(unknown));
        drainExecutor();
        assertEquals(2, moduleDispatcher.getRequestCount(), "the rotated key set must have been fetched");
    }

    private void drainExecutor() throws Exception {
        executor.submit(() -> {
        }).get(30, TimeUnit.SECONDS);
    }

    /** A loader of an application that implements the abstract methods only. */
    private static final class SwitchableKeyLoader implements JwksLoader {

        private final AtomicReference<KeyInfo> key;

        private SwitchableKeyLoader(KeyInfo key) {
            this.key = new AtomicReference<>(key);
        }

        @Override
        public Optional<KeyInfo> getKeyInfo(String kid) {
            return Optional.of(key.get()).filter(candidate -> candidate.keyId().equals(kid));
        }

        @Override
        public Set<String> getKeyIds() {
            return Set.of(key.get().keyId());
        }

        @Override
        public JwksType getJwksType() {
            return JwksType.MEMORY;
        }

        @Override
        public Optional<String> getIssuerIdentifier() {
            return Optional.of(ISSUER);
        }

        @Override
        public CompletableFuture<LoaderStatus> initJWKSLoader(SecurityEventCounter securityEventCounter) {
            return CompletableFuture.completedFuture(LoaderStatus.OK);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return LoaderStatus.OK;
        }
    }

    private TokenValidator validator(URIBuilder uriBuilder, Duration grace, int cacheSize) {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .allowLoopbackEgress(true)
                .allowInsecureHttp(true)
                .jwksUrl(uriBuilder.addPathSegment(UnknownKidJwksDispatcher.LOCAL_PATH).buildAsString())
                .issuerIdentifier(ISSUER)
                .refreshIntervalSeconds(3600)
                .scheduledExecutorService(executor)
                .unknownKidRefreshWindow(WINDOW)
                .keyRotationGracePeriod(grace)
                .build();
        return validator(new HttpJwksLoader(config, config.getEgressPolicy(), clock::get), cacheSize);
    }

    private static TokenValidator validator(JwksLoader loader, int cacheSize) {
        return TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier(ISSUER)
                        .audienceValidationDisabled(true)
                        .jwksLoader(loader)
                        .build())
                .cacheConfig(AccessTokenCacheConfig.builder().maxSize(cacheSize).build())
                .build();
    }

    private static String token(String kid) {
        return Jwts.builder()
                .header().keyId(kid).and()
                .issuer(ISSUER).subject("subject")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(InMemoryKeyMaterialHandler.getDefaultPrivateKey(), Jwts.SIG.RS256)
                .compact();
    }
}
