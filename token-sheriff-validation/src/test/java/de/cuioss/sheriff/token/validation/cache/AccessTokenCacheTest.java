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
package de.cuioss.sheriff.token.validation.cache;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.context.ValidationContext;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.metrics.TokenValidatorMonitor;
import de.cuioss.sheriff.token.validation.metrics.TokenValidatorMonitorConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
class AccessTokenCacheTest {

    private static final KeyInfo SIGNING_KEY = new KeyInfo(InMemoryKeyMaterialHandler.getDefaultPublicKey(), "RS256",
            InMemoryKeyMaterialHandler.DEFAULT_KEY_ID);
    private static final Predicate<CachedToken> KEY_ACTIVE = entry -> SIGNING_KEY.equals(entry.getSigningKey());

    private AccessTokenCache cache;
    private SecurityEventCounter securityEventCounter;
    private TokenValidatorMonitor performanceMonitor;

    @BeforeEach
    void setUp() {
        securityEventCounter = new SecurityEventCounter();
        performanceMonitor = TokenValidatorMonitorConfig.builder()
                .measurementTypes(TokenValidatorMonitorConfig.ALL_MEASUREMENT_TYPES)
                .build()
                .createMonitor();
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(10)
                .evictionIntervalSeconds(300L) // Use longer interval to avoid race conditions in tests
                .build();
        cache = new AccessTokenCache(config, securityEventCounter);
    }

    @AfterEach
    void tearDown() {
        if (cache != null) {
            cache.shutdown();
        }
    }

    @Test
    void cacheMiss() {
        // Given
        String token = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJodHRwczovL2V4YW1wbGUuY29tIiwiZXhwIjoxOTk5OTk5OTk5fQ.signature";
        AtomicInteger validationCount = new AtomicInteger(0);
        AccessTokenContent expectedContent = createAccessToken("https://example.com",
                OffsetDateTime.now().plusHours(1));

        // When
        Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        assertTrue(cached.isEmpty());

        validationCount.incrementAndGet();
        cache.put(token, expectedContent, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        //noinspection UnnecessaryLocalVariable - Variable needed to avoid second cache access in assertions
        AccessTokenContent result = expectedContent;

        // Then
        assertNotNull(result);
        assertEquals(expectedContent, result);
        assertEquals(1, validationCount.get());
        assertEquals(1, cache.size());
        // No cache hit on first access
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
    }

    @Test
    void cacheHit() {
        // Given
        String token = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJodHRwczovL2V4YW1wbGUuY29tIiwiZXhwIjoxOTk5OTk5OTk5fQ.signature";
        AtomicInteger validationCount = new AtomicInteger(0);
        AccessTokenContent expectedContent = createAccessToken("https://example.com",
                OffsetDateTime.now().plusHours(1));

        // First access - cache miss
        Optional<AccessTokenContent> cached1 = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        if (cached1.isEmpty()) {
            validationCount.incrementAndGet();
            cache.put(token, expectedContent, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        }

        // When - second access should be cache hit
        Optional<AccessTokenContent> cached2 = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        AccessTokenContent result;
        if (cached2.isEmpty()) {
            validationCount.incrementAndGet();
            result = expectedContent;
            cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        } else {
            result = cached2.get();
        }

        // Then
        assertNotNull(result);
        assertEquals(expectedContent, result);
        assertEquals(1, validationCount.get()); // Validation function called only once
        assertEquals(1, cache.size());
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
    }

    @Test
    void expiredTokenNotReturned() {
        // This test verifies that expired tokens are detected and throw exception

        // Given
        AtomicInteger validationCount = new AtomicInteger(0);

        // Create test data with consistent token
        String testToken = "test-jwt-token";

        // First access - cache a token with a fixed TTL
        OffsetDateTime tokenExpiry = OffsetDateTime.now().plusSeconds(2);
        AccessTokenContent expiredContent = createAccessTokenWithRawToken(
                "https://example.com",
                tokenExpiry,
                testToken
        );

        Optional<AccessTokenContent> cached1 = cache.get(testToken, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        AccessTokenContent result1;
        if (cached1.isEmpty()) {
            validationCount.incrementAndGet();
            result1 = expiredContent;
            cache.put(testToken, result1, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        } else {
            result1 = cached1.get();
        }

        assertEquals(expiredContent, result1);
        assertEquals(1, validationCount.get());
        assertEquals(1, cache.size());

        // Injected clock: advance the reference instant past the token TTL instead of sleeping ~2 s
        // of wall-clock time. get(...) evaluates expiration against the supplied instant, so a
        // checkTime after the TTL makes the cached token expired deterministically.
        OffsetDateTime checkTime = tokenExpiry.plusSeconds(1);
        TokenValidationException exception =
                assertThrows(TokenValidationException.class, () ->
                        cache.get(testToken, performanceMonitor, checkTime, KEY_ACTIVE));

        // Then
        assertEquals(SecurityEventCounter.EventType.TOKEN_EXPIRED, exception.getEventType());
        assertEquals(1, validationCount.get()); // Validation function called only once
        assertEquals(0, cache.size()); // Cache cleared after detecting expiration
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_EXPIRED));
    }

    @Test
    void concurrentAccess() throws Exception {
        // Given
        String token = "concurrent-token";
        AtomicInteger validationCount = new AtomicInteger(0);
        AccessTokenContent content = createAccessToken("https://example.com", OffsetDateTime.now().plusHours(1));

        int threadCount = 5; // Reduced thread count for stability
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        // When - multiple threads access the same token concurrently
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
                        AccessTokenContent result;
                        if (cached.isEmpty()) {
                            validationCount.incrementAndGet();
                            // Simple atomic operation, no complex simulation
                            result = content;
                            cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
                        } else {
                            result = cached.get();
                        }
                        assertNotNull(result);
                        assertEquals(content, result);
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            // Wait for completion with shorter timeout
            assertTrue(doneLatch.await(2, TimeUnit.SECONDS), "All threads should complete quickly");
            executor.shutdown();
            assertTrue(executor.awaitTermination(1, TimeUnit.SECONDS), "Executor should terminate cleanly");
        }

        // Then - with optimistic caching, validation may happen 1-5 times (race condition)
        // Each thread validates in parallel, first to putIfAbsent wins
        int actualValidationCount = validationCount.get();
        assertTrue(actualValidationCount >= 1 && actualValidationCount <= threadCount,
                "Validation should happen at least once, at most " + threadCount + " times, actual: " + actualValidationCount);
        assertEquals(1, cache.size());

        // Verify subsequent access is a cache hit
        Optional<AccessTokenContent> cachedResult = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        assertTrue(cachedResult.isPresent(), "Token should be in cache");
        assertNotNull(cachedResult.get());
        assertEquals(content, cachedResult.get());
        // Validation count doesn't change after cache hit
        assertEquals(actualValidationCount, validationCount.get());
    }

    @Test
    // java:S1612 false positive: startLatch::await is an ambiguous method reference (CountDownLatch.await
    // is overloaded and assertDoesNotThrow accepts both Executable and ThrowingSupplier), so it does not compile
    @SuppressWarnings("java:S1612")
    void concurrentAccessHighContention() throws Exception {
        // Test optimistic caching under high contention (issue #131/#132 fix verification)
        // Given
        String token = "high-contention-token";
        AtomicInteger validationCount = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);
        AccessTokenContent content = createAccessToken("https://example.com", OffsetDateTime.now().plusHours(1));

        int threadCount = 50; // High concurrency to trigger race conditions
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        // When - many threads access the same token simultaneously
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        // Wait for all threads to be ready. A worker assertion failure is
                        // swallowed by the executor's Future; the exact successCount assertion
                        // on the test thread is the signal.
                        assertDoesNotThrow(() -> startLatch.await(), "Thread was interrupted");

                        Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
                        AccessTokenContent result;
                        if (cached.isEmpty()) {
                            validationCount.incrementAndGet();
                            // Simulate some work to widen the race window. Use a lightweight park
                            // rather than Awaitility (which is for async assertions): across 50
                            // concurrent threads under parallel CPU contention its polling machinery
                            // adds overhead and can throw ConditionTimeoutException, spuriously
                            // failing unrelated threads.
                            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                            result = content;
                            cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
                        } else {
                            result = cached.get();
                        }

                        assertNotNull(result);
                        assertEquals(content, result);
                        successCount.incrementAndGet();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            // Start all threads simultaneously
            startLatch.countDown();

            // Wait for completion
            assertTrue(doneLatch.await(5, TimeUnit.SECONDS), "All threads should complete without blocking");
            executor.shutdown();
            assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS), "Executor should terminate cleanly");
        }

        // Then - verify optimistic caching behavior
        assertEquals(threadCount, successCount.get(), "All threads should successfully retrieve the token");
        int actualValidationCount = validationCount.get();
        assertTrue(actualValidationCount >= 1, "Validation should happen at least once");
        assertTrue(actualValidationCount <= threadCount, "Validation should not exceed thread count");
        assertEquals(1, cache.size(), "Only one token should be cached");

        // Note: Multiple validations are expected (optimistic caching trades duplicate work for no blocking)
        // This is the fix for issue #131/#132
    }

    @Test
    // java:S1612 false positive: startLatch::await is an ambiguous method reference (CountDownLatch.await
    // is overloaded and assertDoesNotThrow accepts both Executable and ThrowingSupplier), so it does not compile
    @SuppressWarnings("java:S1612")
    void concurrentAccessMultipleTokens() throws Exception {
        // Test that different tokens can be validated in parallel without contention
        // Given
        int tokenCount = 10;
        int threadsPerToken = 5;
        AtomicInteger totalValidationCount = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);

        int totalThreads = tokenCount * threadsPerToken;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(totalThreads);

        // When - many threads access different tokens concurrently
        try (ExecutorService executor = Executors.newFixedThreadPool(totalThreads)) {
            for (int tokenIndex = 0; tokenIndex < tokenCount; tokenIndex++) {
                final String token = "token-" + tokenIndex;
                final AccessTokenContent content = createAccessToken("https://example.com", OffsetDateTime.now().plusHours(1));

                for (int threadIndex = 0; threadIndex < threadsPerToken; threadIndex++) {
                    executor.submit(() -> {
                        try {
                            // A worker assertion failure is swallowed by the executor's Future;
                            // the exact successCount assertion on the test thread is the signal.
                            assertDoesNotThrow(() -> startLatch.await(), "Thread was interrupted");

                            Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
                            AccessTokenContent result;
                            if (cached.isEmpty()) {
                                totalValidationCount.incrementAndGet();
                                result = content;
                                cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
                            } else {
                                result = cached.get();
                            }

                            assertNotNull(result);
                            successCount.incrementAndGet();
                        } finally {
                            doneLatch.countDown();
                        }
                    });
                }
            }

            // Start all threads simultaneously
            startLatch.countDown();

            // Wait for completion
            assertTrue(doneLatch.await(5, TimeUnit.SECONDS), "All threads should complete quickly");
            executor.shutdown();
            assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS), "Executor should terminate cleanly");
        }

        // Then
        assertEquals(totalThreads, successCount.get(), "All threads should successfully retrieve tokens");
        assertTrue(totalValidationCount.get() >= tokenCount, "Each token should be validated at least once");
        assertEquals(tokenCount, cache.size(), "All unique tokens should be cached");
    }

    @SuppressWarnings("SameParameterValue") // Test helper - intentionally uses consistent test data
    private AccessTokenContent createAccessToken(String issuer, OffsetDateTime expiration) {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(issuer));
        if (expiration != null) {
            tokenHolder.withClaim(ClaimName.EXPIRATION.getName(), ClaimValue.forDateTime(String.valueOf(expiration.toEpochSecond()), expiration));
        }
        tokenHolder.withClaim(ClaimName.ISSUED_AT.getName(), ClaimValue.forDateTime(String.valueOf(OffsetDateTime.now().minusMinutes(5).toEpochSecond()), OffsetDateTime.now().minusMinutes(5)));
        tokenHolder.withClaim(ClaimName.TOKEN_ID.getName(), ClaimValue.forPlainString("jti-" + System.nanoTime()));
        return tokenHolder.asAccessTokenContent();
    }

    @SuppressWarnings("SameParameterValue") // Test helper - intentionally uses consistent test data
    private AccessTokenContent createAccessTokenWithRawToken(String issuer, OffsetDateTime expiration, String rawToken) {
        // Create a simple AccessTokenContent with the specified raw token
        // This simulates what would happen in real JWT validation where the raw token matches the input
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(issuer));
        if (expiration != null) {
            tokenHolder.withClaim(ClaimName.EXPIRATION.getName(), ClaimValue.forDateTime(String.valueOf(expiration.toEpochSecond()), expiration));
        }
        tokenHolder.withClaim(ClaimName.ISSUED_AT.getName(), ClaimValue.forDateTime(String.valueOf(OffsetDateTime.now().minusMinutes(5).toEpochSecond()), OffsetDateTime.now().minusMinutes(5)));
        tokenHolder.withClaim(ClaimName.TOKEN_ID.getName(), ClaimValue.forPlainString("jti-" + System.nanoTime()));

        // Get the generated content
        AccessTokenContent generated = tokenHolder.asAccessTokenContent();

        // Create a new instance with our specified raw token
        return new AccessTokenContent(generated.getClaims(), rawToken);
    }

    @Test
    void cacheEvictionUnderLoad() {
        // Given - cache with maxSize 10
        assertEquals(0, cache.size());

        // When - fill cache to capacity
        for (int i = 0; i < 10; i++) {
            String token = "token-" + i;
            AccessTokenContent content = createAccessToken("https://example.com",
                    OffsetDateTime.now().plusHours(1));
            Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
            AccessTokenContent result;
            if (cached.isEmpty()) {
                result = content;
                cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
            } else {
                result = cached.get();
            }
            assertNotNull(result);
        }

        // Then - cache should be at capacity
        assertEquals(10, cache.size());
    }

    @Test
    void shouldHandleCacheEvictionProperly() {
        // Given - fill cache to capacity first
        for (int i = 0; i < 10; i++) {
            String token = "token-" + i;
            AccessTokenContent content = createAccessToken("https://example.com",
                    OffsetDateTime.now().plusHours(1));
            Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
            if (cached.isEmpty()) {
                cache.put(token, content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
            }
        }
        assertEquals(10, cache.size());

        // When - add 11th token to trigger eviction
        String overflowToken = "token-10";
        AccessTokenContent overflowContent = createAccessToken("https://example.com",
                OffsetDateTime.now().plusHours(1));
        Optional<AccessTokenContent> cached = cache.get(overflowToken, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        AccessTokenContent result;
        if (cached.isEmpty()) {
            result = overflowContent;
            cache.put(overflowToken, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        } else {
            result = cached.get();
        }

        // Then - should not throw ConcurrentModificationException
        assertNotNull(result);
        assertEquals(overflowContent, result);
        // Cache size should still be 10 (one token was evicted)
        assertEquals(10, cache.size());
    }

    @Test
    void concurrentCacheEviction() throws Exception {
        // Given - smaller cache to make eviction more likely
        cache.shutdown();
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(5)
                .evictionIntervalSeconds(300L)
                .build();
        cache = new AccessTokenCache(config, securityEventCounter);

        int threadCount = 5; // Reduced thread count
        int tokensPerThread = 3; // Reduced tokens per thread
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);

        // When - multiple threads add different tokens concurrently
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                final int threadId = i;
                executor.submit(() -> {
                    try {
                        // Create thread-local performance monitor to avoid contention
                        TokenValidatorMonitor threadMonitor = TokenValidatorMonitorConfig.builder()
                                .measurementTypes(TokenValidatorMonitorConfig.ALL_MEASUREMENT_TYPES)
                                .build()
                                .createMonitor();

                        for (int j = 0; j < tokensPerThread; j++) {
                            String token = "thread-" + threadId + "-token-" + j;
                            AccessTokenContent content = createAccessToken("https://example.com",
                                    OffsetDateTime.now().plusHours(1));
                            Optional<AccessTokenContent> cached = cache.get(token, threadMonitor, OffsetDateTime.now(), KEY_ACTIVE);
                            AccessTokenContent result;
                            if (cached.isEmpty()) {
                                result = content;
                                cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), threadMonitor);
                            } else {
                                result = cached.get();
                            }
                            assertNotNull(result);
                            successCount.incrementAndGet();
                        }
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            // Wait for completion with longer timeout (test may be slow on CI)
            assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "All threads should complete");
            executor.shutdown();
            assertTrue(executor.awaitTermination(1, TimeUnit.SECONDS), "Executor should terminate cleanly");
        }

        // Then - all operations should succeed
        assertEquals(threadCount * tokensPerThread, successCount.get());

        // Cache should be near maxSize - due to lock-free design, it may temporarily exceed during concurrent operations
        // This is acceptable as the cache prioritizes throughput over strict size limits
        int cacheSize = cache.size();
        assertTrue(cacheSize > 0, "Cache should not be empty");
        assertTrue(cacheSize <= 10,
                "Cache size " + cacheSize + " should not exceed 2x maxSize under concurrent load");
    }

    @Test
    void cacheEvictionBatchRemoval() {
        // Given - cache that evicts 10% when full
        cache.shutdown();
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(100)
                .evictionIntervalSeconds(300L)
                .build();
        cache = new AccessTokenCache(config, securityEventCounter);

        // When - fill cache to capacity
        for (int i = 0; i < 100; i++) {
            String token = "token-" + i;
            AccessTokenContent content = createAccessToken("https://example.com",
                    OffsetDateTime.now().plusHours(1));
            Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
            if (cached.isEmpty()) {
                cache.put(token, content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
            }
        }

        assertEquals(100, cache.size());

        // When - add one more token to trigger batch eviction
        Optional<AccessTokenContent> cached = cache.get("overflow-token", performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        if (cached.isEmpty()) {
            AccessTokenContent content = createAccessToken("https://example.com", OffsetDateTime.now().plusHours(1));
            cache.put("overflow-token", content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        }

        // Then - should have evicted ~10% of entries
        assertTrue(cache.size() <= 91); // Should have evicted at least 10 entries
        assertTrue(cache.size() >= 90); // But not too many
    }

    @Test
    void tokenWithoutExpirationThrowsException() {
        // Given a token without expiration claim
        // Note: This scenario should never occur in practice because tokens are validated
        // before caching, and validation requires a valid exp claim. This test verifies
        // that if somehow an invalid token reaches the cache, it fails immediately.
        String token = "token-without-exp";
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        // Remove expiration claim
        tokenHolder.getClaims().remove(ClaimName.EXPIRATION.getName());
        AccessTokenContent contentWithoutExp = tokenHolder.asAccessTokenContent();

        Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        assertTrue(cached.isEmpty(), "Cache should be empty initially");

        // When/Then - cache.put reads getExpirationDateTime() on the request path, so the refusal is
        // the declared TokenValidationException rather than an unchecked exception
        ValidationContext issuerPolicy = defaultIssuerPolicy();
        TokenValidationException exception = assertThrows(TokenValidationException.class, () ->
                cache.put(token, contentWithoutExp, SIGNING_KEY, issuerPolicy, performanceMonitor)
        );

        assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
        assertEquals("ExpirationTime claim not present in token", exception.getMessage());
    }

    @Test
    void cacheDisabledNoEvictionLogic() {
        // Given - cache with size 0 (disabled)
        cache.shutdown();
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(0)
                .evictionIntervalSeconds(300L)
                .build();
        cache = new AccessTokenCache(config, securityEventCounter);

        // When - try to cache tokens
        for (int i = 0; i < 10; i++) {
            String token = "token-" + i;
            AtomicInteger validationCount = new AtomicInteger(0);
            AccessTokenContent content = createAccessToken("https://example.com",
                    OffsetDateTime.now().plusHours(1));

            Optional<AccessTokenContent> cached = cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
            AccessTokenContent result;
            if (cached.isEmpty()) {
                validationCount.incrementAndGet();
                result = content;
                // When cache is disabled, put should be a no-op
                cache.put(token, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
            } else {
                result = cached.get();
            }

            // Then - validation happens every time (no caching)
            assertNotNull(result);
            assertEquals(1, validationCount.get());
        }

        // Cache should remain empty
        assertEquals(0, cache.size());
    }

    @Test
    void evictionExecutorRemovesExpiredTokens() {
        // Given - cache whose eviction task is handed to an injected scheduler, so the test runs the
        // tick itself instead of waiting for a real one
        cache.shutdown();
        try (TickCapturingScheduler scheduler = new TickCapturingScheduler()) {
            AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                    .maxSize(10) // Reduced size
                    .evictionIntervalSeconds(300L)
                    .scheduledExecutorService(scheduler)
                    .build();
            cache = new AccessTokenCache(config, securityEventCounter);

            assertEvictionTickRemovesExpiredTokens(scheduler);
        }
    }

    private void assertEvictionTickRemovesExpiredTokens(TickCapturingScheduler scheduler) {
        // Pre-expire the tokens (TTL already in the past) so one eviction tick removes them
        OffsetDateTime expirationTime = OffsetDateTime.now().minusSeconds(1);
        for (int i = 0; i < 5; i++) {
            String rawToken = "raw-token-" + i;
            AccessTokenContent content = createAccessTokenWithRawToken(
                    "https://example.com",
                    expirationTime,
                    rawToken
            );
            Optional<AccessTokenContent> cached = cache.get(rawToken, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
            if (cached.isEmpty()) {
                cache.put(rawToken, content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
            }
        }

        // Then - verify all 5 tokens are in cache
        assertEquals(5, cache.size());

        // One eviction tick, run by the test: the tokens are already past their TTL
        scheduler.tick();
        assertEquals(0, cache.size(), "All expired tokens should be evicted");

        // Verify we can still add new tokens after eviction
        String newToken = "new-token-after-eviction";
        AccessTokenContent newContent = createAccessToken("https://example.com",
                OffsetDateTime.now().plusHours(1));
        Optional<AccessTokenContent> cached = cache.get(newToken, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE);
        AccessTokenContent result;
        if (cached.isEmpty()) {
            result = newContent;
            cache.put(newToken, result, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);
        } else {
            result = cached.get();
        }

        assertNotNull(result);
        assertEquals(1, cache.size());
    }

    /**
     * A scheduler that keeps the periodic task it is handed instead of running it on a timer, so a test
     * triggers each tick itself.
     */
    private static final class TickCapturingScheduler extends ScheduledThreadPoolExecutor {

        private final AtomicReference<Runnable> periodicTask = new AtomicReference<>();

        TickCapturingScheduler() {
            super(1);
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
            return capture(command);
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long initialDelay, long delay, TimeUnit unit) {
            return capture(command);
        }

        private ScheduledFuture<?> capture(Runnable command) {
            periodicTask.set(command);
            // A placeholder that never fires within a test run, so the cache holds a cancellable future
            return super.schedule(() -> {
            }, 1, TimeUnit.DAYS);
        }

        void tick() {
            Runnable task = periodicTask.get();
            assertNotNull(task, "The cache should have scheduled its eviction task");
            task.run();
        }

        /**
         * Stops the scheduler immediately. The inherited {@code close()} awaits termination, which
         * would block on the one-day placeholder task, so it is replaced by {@code shutdownNow()}.
         */
        @Override
        public void close() {
            shutdownNow();
        }
    }

    @Test
    void shutdownDoesNotStopCallerSuppliedExecutor() {
        ScheduledExecutorService callerExecutor =
                Executors.newSingleThreadScheduledExecutor();
        try {
            AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                    .maxSize(10)
                    .evictionIntervalSeconds(300L)
                    .scheduledExecutorService(callerExecutor)
                    .build();
            AccessTokenCache ownedByCaller = new AccessTokenCache(config, securityEventCounter);

            ownedByCaller.shutdown();

            assertFalse(callerExecutor.isShutdown(),
                    "shutdown() must not stop a caller-supplied executor");
        } finally {
            callerExecutor.shutdownNow();
        }
    }

    @Test
    void sizeLimitNeverEvictsTheTokenJustStored() {
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(2)
                .evictionIntervalSeconds(300L)
                .build();
        AccessTokenCache small = new AccessTokenCache(config, securityEventCounter);
        AccessTokenContent content = createAccessToken("https://example.com", OffsetDateTime.now().plusHours(1));

        // The order of the map is that of the digests, so one of many tokens comes first in it
        for (int i = 0; i < 50; i++) {
            String token = "token-" + i;
            small.put(token, content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);

            assertTrue(small.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE).isPresent(),
                    "the token just stored must stay: " + token);
            assertTrue(small.size() <= 2, "the limit must hold");
        }
        small.shutdown();
    }

    @Test
    void shutdownStopsInternallyCreatedExecutor() {
        AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                .maxSize(10)
                .evictionIntervalSeconds(300L)
                .build();
        AccessTokenCache internallyOwned = new AccessTokenCache(config, securityEventCounter);

        assertFalse(internallyOwned.evictionExecutor().isShutdown());

        internallyOwned.shutdown();

        assertTrue(internallyOwned.evictionExecutor().isShutdown(), "shutdown() must stop the executor it created");
        assertDoesNotThrow(internallyOwned::shutdown, "a second shutdown must do nothing");
    }

    @Test
    void cacheHitRejectsTokenExceedingIssuerMaxTokenAge() {
        // Given - a token stored under an issuer policy with a 300 s maximum token age and no skew
        String token = "too-old-token";
        OffsetDateTime issuedAt = OffsetDateTime.now().minusMinutes(1);
        OffsetDateTime expiration = issuedAt.plusHours(1);
        cache.put(token, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(0, 300), performanceMonitor);
        assertEquals(1, cache.size());

        // When - now is past iat + maxTokenAge + skew, but still before exp
        OffsetDateTime now = issuedAt.plusSeconds(301);
        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> cache.get(token, performanceMonitor, now, KEY_ACTIVE));

        // Then - rejected exactly like the uncached pipeline would, and the entry is gone
        assertEquals(SecurityEventCounter.EventType.TOKEN_AGE_EXCEEDED, exception.getEventType());
        assertEquals(0, cache.size(), "A too-old entry must be removed from the cache");
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_AGE_EXCEEDED));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_EXPIRED));
    }

    @Test
    void cacheHitAppliesEachIssuersOwnClockSkew() {
        // Given - two entries with the same expiry, stored under a strict (0 s) and a lenient (60 s) skew
        String strictToken = "strict-issuer-token";
        String lenientToken = "lenient-issuer-token";
        OffsetDateTime issuedAt = OffsetDateTime.now().minusMinutes(5);
        OffsetDateTime expiration = issuedAt.plusMinutes(10);
        cache.put(strictToken, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(0, null), performanceMonitor);
        cache.put(lenientToken, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(60, null), performanceMonitor);
        assertEquals(2, cache.size());

        // When - now lies between exp + 0 s and exp + 60 s
        OffsetDateTime now = expiration.plusSeconds(30);

        // Then - the strict entry is rejected as expired ...
        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> cache.get(strictToken, performanceMonitor, now, KEY_ACTIVE));
        assertEquals(SecurityEventCounter.EventType.TOKEN_EXPIRED, exception.getEventType());
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_EXPIRED));

        // ... while the lenient entry is still a cache hit under its own issuer's skew
        Optional<AccessTokenContent> lenientHit = cache.get(lenientToken, performanceMonitor, now, KEY_ACTIVE);
        assertTrue(lenientHit.isPresent(), "The lenient issuer's token must still be served");
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
        assertEquals(1, cache.size(), "Only the strict entry must be removed");
    }

    @Test
    void cacheHitAppliesClockSkewToTheMaxTokenAgeBoundary() {
        // Given - an issuer policy with a 30 s clock skew and a 300 s maximum token age; the expiry is
        // far enough out that only the age boundary can decide
        String token = "skewed-max-age-token";
        OffsetDateTime issuedAt = OffsetDateTime.now().minusHours(1).withNano(0);
        OffsetDateTime expiration = issuedAt.plusHours(2);
        cache.put(token, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(30, 300), performanceMonitor);

        // When/Then - at exactly iat + maxTokenAge + skew the token is still served ...
        Optional<AccessTokenContent> lastHit = cache.get(token, performanceMonitor, issuedAt.plusSeconds(330), KEY_ACTIVE);
        assertTrue(lastHit.isPresent(), "At iat + maxTokenAge + skew the token is not yet too old");
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));

        // ... and one second later it is rejected as too old, not as expired
        OffsetDateTime pastLimit = issuedAt.plusSeconds(331);
        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> cache.get(token, performanceMonitor, pastLimit, KEY_ACTIVE));
        assertEquals(SecurityEventCounter.EventType.TOKEN_AGE_EXCEEDED, exception.getEventType());
        assertEquals(0, cache.size(), "A too-old entry must be removed from the cache");
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_EXPIRED));
    }

    @Test
    void cacheHitAppliesClockSkewToTheExpiryBoundaryUnderMaxTokenAge() {
        // Given - the same skewed policy, with an expiry that falls well inside the age limit
        String token = "skewed-expiry-token";
        OffsetDateTime issuedAt = OffsetDateTime.now().minusMinutes(1).withNano(0);
        OffsetDateTime expiration = issuedAt.plusSeconds(120);
        cache.put(token, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(30, 300), performanceMonitor);

        // When/Then - one second before exp + skew the token is still served ...
        Optional<AccessTokenContent> lastHit = cache.get(token, performanceMonitor, expiration.plusSeconds(29), KEY_ACTIVE);
        assertTrue(lastHit.isPresent(), "Before exp + skew the token is not yet expired");

        // ... and at exp + skew (inclusive boundary) it is rejected as expired, not as too old
        OffsetDateTime atLimit = expiration.plusSeconds(30);
        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> cache.get(token, performanceMonitor, atLimit, KEY_ACTIVE));
        assertEquals(SecurityEventCounter.EventType.TOKEN_EXPIRED, exception.getEventType());
        assertEquals(0, cache.size(), "An expired entry must be removed from the cache");
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_AGE_EXCEEDED));
    }

    @Test
    void cacheHitServesOldTokenUntilExpiryWhenAgeCheckDisabled() {
        // Given - a token issued long ago, stored under a policy with token age validation disabled
        String token = "old-token-age-check-disabled";
        OffsetDateTime issuedAt = OffsetDateTime.now().minusDays(1);
        OffsetDateTime expiration = OffsetDateTime.now().plusHours(1);
        cache.put(token, createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(0, null), performanceMonitor);

        // When/Then - the old token is still served before its expiry
        Optional<AccessTokenContent> hit = cache.get(token, performanceMonitor, expiration.minusSeconds(1), KEY_ACTIVE);
        assertTrue(hit.isPresent(), "Without a maximum token age the token must be served until expiry");
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.TOKEN_AGE_EXCEEDED));

        // ... and rejected as expired once past its expiry
        OffsetDateTime afterExpiry = expiration.plusSeconds(1);
        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> cache.get(token, performanceMonitor, afterExpiry, KEY_ACTIVE));
        assertEquals(SecurityEventCounter.EventType.TOKEN_EXPIRED, exception.getEventType());
    }

    @Test
    @SuppressWarnings("java:S2093")
    // try-with-resources is not usable here: ExecutorService.close() waits for termination, and the
    // scheduler's placeholder one-day task would make it block, so shutdownNow() in finally is required
    void evictionExecutorRemovesTooOldTokens() {
        // Given - cache whose eviction tick is driven by the test
        cache.shutdown();
        TickCapturingScheduler scheduler = new TickCapturingScheduler();
        try {
            AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                    .maxSize(10)
                    .evictionIntervalSeconds(300L)
                    .scheduledExecutorService(scheduler)
                    .build();
            cache = new AccessTokenCache(config, securityEventCounter);

            // A not-yet-expired token that exceeds its issuer's 60 s maximum token age ...
            OffsetDateTime issuedAt = OffsetDateTime.now().minusHours(1);
            OffsetDateTime expiration = OffsetDateTime.now().plusHours(1);
            cache.put("too-old-token", createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(0, 60), performanceMonitor);
            // ... and an equally old token whose issuer has token age validation disabled
            cache.put("age-unchecked-token", createAccessToken(issuedAt, expiration), SIGNING_KEY, issuerPolicy(0, null), performanceMonitor);
            assertEquals(2, cache.size());

            // When - one eviction tick runs
            scheduler.tick();

            // Then - only the too-old entry is evicted
            assertEquals(1, cache.size(), "The too-old token must be evicted, the age-unchecked one kept");
            assertTrue(cache.get("age-unchecked-token", performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE).isPresent());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void tokenWithoutIatIsNotCachedUnderMaxTokenAge() {
        // Given - a token without iat, validated under an issuer policy with a maximum token age
        String token = "iat-less-token-max-age";
        AccessTokenContent iatLess = createAccessTokenWithoutIat(OffsetDateTime.now().plusHours(1));

        // When - the token is offered to the cache
        assertDoesNotThrow(() -> cache.put(token, iatLess, SIGNING_KEY, issuerPolicy(0, 300), performanceMonitor));

        // Then - it is not cached, so a lookup cannot throw MISSING_CLAIM and the token stays on the
        // full validation path
        assertEquals(0, cache.size(), "An iat-less token must not be cached under a maximum token age");
        assertTrue(cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE).isEmpty());
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT));
    }

    @Test
    @SuppressWarnings("java:S2093")
    // try-with-resources is not usable here: ExecutorService.close() waits for termination, and the
    // scheduler's placeholder one-day task would make it block, so shutdownNow() in finally is required
    void evictionKeepsRunningAfterIatLessTokenUnderMaxTokenAge() {
        // Given - cache whose eviction tick is driven by the test
        cache.shutdown();
        TickCapturingScheduler scheduler = new TickCapturingScheduler();
        try {
            AccessTokenCacheConfig config = AccessTokenCacheConfig.builder()
                    .maxSize(10)
                    .evictionIntervalSeconds(300L)
                    .scheduledExecutorService(scheduler)
                    .build();
            cache = new AccessTokenCache(config, securityEventCounter);
            cache.put("iat-less-token", createAccessTokenWithoutIat(OffsetDateTime.now().plusHours(1)), SIGNING_KEY,
                    issuerPolicy(0, 60), performanceMonitor);
            OffsetDateTime issuedAt = OffsetDateTime.now().minusHours(1);
            cache.put("too-old-token", createAccessToken(issuedAt, OffsetDateTime.now().plusHours(1)), SIGNING_KEY,
                    issuerPolicy(0, 60), performanceMonitor);
            assertEquals(1, cache.size(), "Only the token carrying iat is cached");

            // When/Then - the eviction tick completes and still evicts the too-old entry
            assertDoesNotThrow(scheduler::tick, "The eviction task must not fail on a cached entry");
            assertEquals(0, cache.size(), "The too-old token must still be evicted");
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void tokenWithoutIatIsCachedWithoutMaxTokenAge() {
        // Given - a token without iat, validated under an issuer policy without a maximum token age
        String token = "iat-less-token-no-max-age";
        AccessTokenContent iatLess = createAccessTokenWithoutIat(OffsetDateTime.now().plusHours(1));

        // When
        cache.put(token, iatLess, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);

        // Then - behaviour is unchanged: the token is cached and served
        assertEquals(1, cache.size());
        assertEquals(Optional.of(iatLess), cache.get(token, performanceMonitor, OffsetDateTime.now(), KEY_ACTIVE));
    }

    private static AccessTokenContent createAccessTokenWithoutIat(OffsetDateTime expiration) {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.EXPIRATION.getName(), ClaimValue.forDateTime(String.valueOf(expiration.toEpochSecond()), expiration));
        tokenHolder.getClaims().remove(ClaimName.ISSUED_AT.getName());
        AccessTokenContent content = tokenHolder.asAccessTokenContent();
        assertTrue(content.getClaimOption(ClaimName.ISSUED_AT).isEmpty(), "the fixture must carry no iat claim");
        return content;
    }

    /**
     * The per-issuer time policy used by tests that do not exercise it: no clock skew,
     * token age validation disabled.
     */
    @Test
    @DisplayName("Should miss and drop an entry whose signing key is not accepted")
    void shouldDropEntryWhoseKeyIsNotAccepted() {
        String token = Generators.nonBlankStrings().next();
        var content = createAccessToken(OffsetDateTime.now(), OffsetDateTime.now().plusHours(1));
        cache.put(token, content, SIGNING_KEY, defaultIssuerPolicy(), performanceMonitor);

        var rejected = cache.get(token, performanceMonitor, OffsetDateTime.now(), entry -> false);

        assertAll(
                () -> assertTrue(rejected.isEmpty(), "the token has to be validated in full"),
                () -> assertEquals(0, cache.size(), "the entry must be gone"),
                () -> assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT)));
    }

    private static ValidationContext defaultIssuerPolicy() {
        return issuerPolicy(0, null);
    }

    /**
     * Builds the per-issuer validation context whose time policy the cache stores with an entry.
     *
     * @param clockSkewSeconds the issuer's clock skew tolerance
     * @param maxTokenAgeSeconds the issuer's maximum token age, or null to disable the age check
     */
    private static ValidationContext issuerPolicy(int clockSkewSeconds, Integer maxTokenAgeSeconds) {
        return new ValidationContext(clockSkewSeconds, maxTokenAgeSeconds);
    }

    private static AccessTokenContent createAccessToken(OffsetDateTime issuedAt, OffsetDateTime expiration) {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString("https://example.com"));
        tokenHolder.withClaim(ClaimName.EXPIRATION.getName(), ClaimValue.forDateTime(String.valueOf(expiration.toEpochSecond()), expiration));
        tokenHolder.withClaim(ClaimName.ISSUED_AT.getName(), ClaimValue.forDateTime(String.valueOf(issuedAt.toEpochSecond()), issuedAt));
        tokenHolder.withClaim(ClaimName.TOKEN_ID.getName(), ClaimValue.forPlainString("jti-" + System.nanoTime()));
        return tokenHolder.asAccessTokenContent();
    }
}
