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
package de.cuioss.sheriff.token.client.pending;

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The bounds of {@link InMemoryPendingAuthorizationStore} ({@code CLIENT-37}, {@code T-PENDING-EXHAUSTION}):
 * per-source eviction of the source's own oldest entry, the visible refusal at the total bound that keeps
 * every started login, expiry purge before a bound applies, release after a failed start and the
 * once-per-episode saturation WARN. The limits sit at their floors so the bounds are reached with few
 * entries.
 */
@EnableTestLogger(rootLevel = TestLogLevel.DEBUG)
@DisplayName("InMemoryPendingAuthorizationStore bounds")
class InMemoryPendingAuthorizationStoreBoundsTest {

    private static final String REDIRECT_URI = "https://app.example.com/callback";
    private static final String BINDING = "browser-binding-value";
    private static final Duration LIFETIME = PendingAuthorizationLimits.MIN_LIFETIME;
    private static final int MAX_PER_SOURCE = 3;
    private static final int MAX_TOTAL = PendingAuthorizationLimits.MIN_MAX_TOTAL;
    private static final String SATURATED =
            ClientLogMessages.WARN.PENDING_AUTHORIZATION_STORE_SATURATED.resolveIdentifierString();

    private final InMemoryPendingAuthorizationStoreTest.MutableClock clock =
            new InMemoryPendingAuthorizationStoreTest.MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    private InMemoryPendingAuthorizationStore store(int maxPerSource) {
        return new InMemoryPendingAuthorizationStore(
                new PendingAuthorizationLimits(LIFETIME, maxPerSource, MAX_TOTAL), clock);
    }

    private static List<String> fill(InMemoryPendingAuthorizationStore store, String source, int count) {
        List<String> references = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            references.add(store.put(source, BINDING, FlowContext.create(REDIRECT_URI)));
        }
        return references;
    }

    @Test
    @DisplayName("Should evict the source's own oldest entry at the per-source bound and leave other sources alone")
    void shouldEvictOwnOldestAtPerSourceBound() {
        var store = store(MAX_PER_SOURCE);
        List<String> other = fill(store, "source-b", MAX_PER_SOURCE);
        List<String> own = fill(store, "source-a", MAX_PER_SOURCE);

        String newest = store.put("source-a", BINDING, FlowContext.create(REDIRECT_URI));
        String newer = store.put("source-a", BINDING, FlowContext.create(REDIRECT_URI));

        assertAll("per-source eviction order",
                () -> assertTrue(store.take(own.getFirst(), BINDING).isEmpty(), "the oldest entry is evicted first"),
                () -> assertTrue(store.take(own.get(1), BINDING).isEmpty(), "then the next oldest"),
                () -> assertTrue(store.take(own.get(2), BINDING).isPresent(), "the youngest older entry is kept"),
                () -> assertTrue(store.take(newest, BINDING).isPresent(), "the first new entry is stored"),
                () -> assertTrue(store.take(newer, BINDING).isPresent(), "the second new entry is stored"),
                () -> other.forEach(reference -> assertTrue(store.take(reference, BINDING).isPresent(),
                        "another source's entries are untouched")));
    }

    @Test
    @DisplayName("Should refuse a new start at the total bound and keep every started login")
    void shouldRefuseAtTotalBoundAndKeepRecords() {
        var store = store(MAX_TOTAL);
        List<String> started = fill(store, "source-a", MAX_TOTAL);
        var context = FlowContext.create(REDIRECT_URI);

        var refusal = assertThrows(PendingAuthorizationStoreSaturatedException.class,
                () -> store.put("source-b", BINDING, context));

        assertAll("refusal at the total bound",
                () -> assertTrue(refusal.getMessage().contains(String.valueOf(MAX_TOTAL)), "names the total bound"),
                () -> assertFalse(refusal.getMessage().contains(BINDING), "echoes no binding"),
                () -> assertFalse(refusal.getMessage().contains("source-b"), "echoes no source key"),
                () -> started.forEach(reference -> assertTrue(store.take(reference, BINDING).isPresent(),
                        "every started login is kept")));
    }

    @Test
    @DisplayName("Should purge expired entries store-wide before the total bound applies")
    void shouldPurgeExpiredBeforeTotalBound() {
        var store = store(MAX_TOTAL);
        fill(store, "source-a", MAX_TOTAL);
        clock.advance(LIFETIME);
        var context = FlowContext.create(REDIRECT_URI);

        String reference = store.put("source-b", BINDING, context);

        assertSame(context, store.take(reference, BINDING).orElseThrow(),
                "a full store of expired entries accepts a put from another source");
    }

    @Test
    @DisplayName("Should purge every expired entry of the source before the per-source bound applies")
    void shouldPurgeExpiredBeforePerSourceBound() {
        var store = store(MAX_PER_SOURCE);
        List<String> expired = fill(store, "source-a", MAX_PER_SOURCE);
        clock.advance(LIFETIME);
        var context = FlowContext.create(REDIRECT_URI);

        String fresh = store.put("source-a", BINDING, context);

        assertAll("every expired entry is purged, not only the one eviction would remove",
                () -> expired.forEach(reference -> assertFalse(store.release(reference),
                        "an expired entry is gone after the next put")),
                () -> assertSame(context, store.take(fresh, BINDING).orElseThrow(), "the new entry is stored"));
    }

    @Test
    @DisplayName("Should purge an expired entry behind a live one after the clock stepped back")
    void shouldPurgeExpiredBehindALiveEntry() {
        var store = store(MAX_PER_SOURCE);
        var context = FlowContext.create(REDIRECT_URI);
        Duration step = Duration.ofSeconds(60);
        String live = store.put("source-a", BINDING, context);
        clock.advance(step.negated());
        List<String> expired = fill(store, "source-a", MAX_PER_SOURCE - 1);
        clock.advance(LIFETIME.plus(step.dividedBy(2)));

        String fresh = store.put("source-a", BINDING, context);

        assertAll("expiry, not insertion order, decides what is purged",
                () -> expired.forEach(reference -> assertFalse(store.release(reference),
                        "an expired entry is gone after the next put")),
                () -> assertTrue(store.take(live, BINDING).isPresent(), "the live login is not evicted"),
                () -> assertTrue(store.take(fresh, BINDING).isPresent(), "the new entry is stored"));
    }

    @Test
    @DisplayName("Should leave the store unchanged when the expiry of a new login cannot be represented")
    void shouldLeaveStoreUnchangedWhenExpiryOverflows() {
        var nearEnd = new InMemoryPendingAuthorizationStoreTest.MutableClock(Instant.MAX.minusSeconds(60));
        var store = new InMemoryPendingAuthorizationStore(new PendingAuthorizationLimits(LIFETIME, 1, MAX_TOTAL),
                nearEnd);
        var context = FlowContext.create(REDIRECT_URI);
        String first = store.put("source-a", BINDING, context);
        nearEnd.advance(Duration.ofSeconds(59));

        assertAll("a put whose expiry overflows fails",
                () -> assertThrows(DateTimeException.class, () -> store.put("source-a", BINDING, context),
                        "at the per-source bound"),
                () -> assertThrows(DateTimeException.class, () -> store.put("source-b", BINDING, context),
                        "below the per-source bound"));

        assertSame(context, store.take(first, BINDING).orElseThrow(), "the live login is not evicted");
        nearEnd.advance(Duration.ofSeconds(-60));
        assertDoesNotThrow(() -> fillDistinctSources(store, MAX_TOTAL),
                "the failed puts left no total slot reserved, so the whole total bound is still free");
    }

    private static void fillDistinctSources(InMemoryPendingAuthorizationStore store, int sources) {
        for (int i = 0; i < sources; i++) {
            store.put("source-" + i, BINDING, FlowContext.create(REDIRECT_URI));
        }
    }

    @Test
    @DisplayName("Should free a total slot when a failed start is released")
    void shouldFreeSlotOnRelease() {
        var store = store(MAX_TOTAL);
        List<String> started = fill(store, "source-a", MAX_TOTAL);
        var context = FlowContext.create(REDIRECT_URI);
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-b", BINDING, context),
                "the store is saturated before the release");

        assertTrue(store.release(started.getFirst()), "the failed start is released");
        String reference = store.put("source-b", BINDING, context);

        assertSame(context, store.take(reference, BINDING).orElseThrow(), "the freed slot takes a new start");
    }

    @Test
    @DisplayName("Should free a total slot when a login is taken")
    void shouldFreeSlotOnTake() {
        var store = store(MAX_TOTAL);
        List<String> started = fill(store, "source-a", MAX_TOTAL);

        assertTrue(store.take(started.getFirst(), BINDING).isPresent(), "the login is taken");

        assertDoesNotThrow(() -> store.put("source-b", BINDING, FlowContext.create(REDIRECT_URI)),
                "the freed slot takes a new start");
    }

    @Test
    @DisplayName("Should log the saturation WARN once per episode and again after a successful put ends it")
    void shouldWarnOncePerSaturationEpisode() {
        var store = store(MAX_TOTAL);
        List<String> started = fill(store, "source-a", MAX_TOTAL);
        var context = FlowContext.create(REDIRECT_URI);

        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-b", BINDING, context));
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-b", BINDING, context));
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-c", BINDING, context));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, SATURATED);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "still at its total bound");

        store.release(started.getFirst());
        store.put("source-b", BINDING, context);
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-c", BINDING, context));

        var warnings = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, SATURATED);
        assertAll("saturation WARN",
                () -> assertEquals(2, warnings.size(), "one WARN per episode"),
                () -> warnings.forEach(warning -> assertAll("no input in the record",
                        () -> assertTrue(warning.getMessage().contains(String.valueOf(MAX_TOTAL)),
                                "names the total bound: " + warning.getMessage()),
                        () -> assertFalse(warning.getMessage().contains("source-"), "names no source key"),
                        () -> assertFalse(warning.getMessage().contains(BINDING), "names no binding"))));
    }

    @Test
    @DisplayName("Should keep one saturation episode while a source only replaces its own entries")
    void shouldNotEndSaturationByEviction() {
        var store = store(MAX_TOTAL);
        fill(store, "source-a", MAX_TOTAL);
        var context = FlowContext.create(REDIRECT_URI);
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-b", BINDING, context));

        store.put("source-a", BINDING, context);
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("source-b", BINDING, context));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, SATURATED);
    }
}
