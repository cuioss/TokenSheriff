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

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a flood of login starts costs {@link InMemoryPendingAuthorizationStore} ({@code CLIENT-37},
 * {@code T-PENDING-EXHAUSTION}): no scan of the stored logins for a refused start, a bounded number of WARN
 * records, a bounded memory for a source key, and no total slot lost to a start that fails.
 */
@EnableTestLogger(rootLevel = TestLogLevel.DEBUG)
@DisplayName("InMemoryPendingAuthorizationStore under a flood of starts")
class InMemoryPendingAuthorizationStoreFloodTest {

    private static final String REDIRECT_URI = "https://app.example.com/callback";
    private static final String BINDING = "browser-binding-value";
    private static final Duration LIFETIME = PendingAuthorizationLimits.DEFAULT_LIFETIME;
    private static final int MAX_TOTAL = PendingAuthorizationLimits.MIN_MAX_TOTAL;
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private static final String SATURATED =
            ClientLogMessages.WARN.PENDING_AUTHORIZATION_STORE_SATURATED.resolveIdentifierString();

    private final InMemoryPendingAuthorizationStoreTest.MutableClock clock =
            new InMemoryPendingAuthorizationStoreTest.MutableClock(T0);
    private final FlowContext context = FlowContext.create(REDIRECT_URI);

    private InMemoryPendingAuthorizationStore store(int maxTotal) {
        return new InMemoryPendingAuthorizationStore(new PendingAuthorizationLimits(LIFETIME, 1, maxTotal), clock);
    }

    private List<String> fill(InMemoryPendingAuthorizationStore store, int count) {
        List<String> references = new ArrayList<>();
        for (int source = 0; source < count; source++) {
            references.add(store.put("source-" + source, BINDING, context));
        }
        return references;
    }

    private void refuse(InMemoryPendingAuthorizationStore store) {
        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("one-more", BINDING, context));
    }

    private static int warnings() {
        return TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, SATURATED).size();
    }

    @Test
    @DisplayName("Should not examine every stored login for each start a full store refuses")
    void shouldRefuseWithoutAScan() {
        int bound = PendingAuthorizationLimits.MAX_MAX_TOTAL;
        var store = store(bound);
        fill(store, bound);
        // Printing a DEBUG record per refusal takes longer than the refusals
        TestLogLevel.INFO.setAsRootLevel();

        // A scan per refusal examines 2,000,000,000 entries here
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            for (int attempt = 0; attempt < 20_000; attempt++) {
                refuse(store);
            }
        });
        clock.advance(LIFETIME);

        assertDoesNotThrow(() -> store.put("one-more", BINDING, context), "expired logins still make room");
    }

    @Test
    @DisplayName("Should warn once a minute while starts are refused, however often a place is freed between them")
    void shouldWarnAtABoundedRate() {
        var store = store(MAX_TOTAL);
        List<String> started = fill(store, MAX_TOTAL);
        for (int round = 0; round < 10; round++) {
            refuse(store);
            store.release(started.get(round));
            started.add(store.put("replacing-" + round, BINDING, context));
        }
        int withinTheMinute = warnings();
        refuse(store);
        clock.advance(InMemoryPendingAuthorizationStore.WARN_INTERVAL);
        refuse(store);
        refuse(store);

        assertAll("a rate that does not follow the traffic",
                () -> assertEquals(1, withinTheMinute),
                () -> assertEquals(2, warnings(), "the next one after the interval"));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "at its total bound");
    }

    @Test
    @DisplayName("Should warn again once a clock that ran ahead is set back")
    void shouldWarnAgainAfterTheClockWasSetBack() {
        var store = store(MAX_TOTAL);
        fill(store, MAX_TOTAL);
        refuse(store);
        clock.advance(InMemoryPendingAuthorizationStore.WARN_INTERVAL.negated());
        refuse(store);

        assertEquals(2, warnings());
    }

    @Test
    @DisplayName("Should not warn again for a start that read the clock a minute before it was refused")
    void shouldNotWarnForADelayedStart() {
        AtomicReference<Runnable> beforeTheAnswer = new AtomicReference<>(() -> {
        });
        Clock delaying = new Clock() {
            @Override
            public ZoneId getZone() {
                return clock.getZone();
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                Instant read = clock.instant();
                beforeTheAnswer.getAndSet(() -> {
                }).run();
                return read;
            }
        };
        var store = new InMemoryPendingAuthorizationStore(new PendingAuthorizationLimits(LIFETIME, 1, MAX_TOTAL),
                delaying);
        fill(store, MAX_TOTAL);

        beforeTheAnswer.set(() -> {
            clock.advance(InMemoryPendingAuthorizationStore.WARN_INTERVAL);
            refuse(store);
        });
        refuse(store);
        refuse(store);

        assertEquals(1, warnings(), "all three starts are refused at one instant");
    }

    @Test
    @DisplayName("Should name the bound in the WARN and no source key or binding")
    void shouldNameNoInputInTheWarning() {
        var store = store(MAX_TOTAL);
        fill(store, MAX_TOTAL);
        refuse(store);

        String warning = TestLoggerFactory.getTestHandler()
                .resolveLogMessagesContaining(TestLogLevel.WARN, SATURATED).getFirst().getMessage();
        assertAll("no input in the record",
                () -> assertTrue(warning.contains(String.valueOf(MAX_TOTAL)), warning),
                () -> assertFalse(warning.contains("one-more"), "names no source key"),
                () -> assertFalse(warning.contains(BINDING), "names no binding"));
    }

    @Test
    @DisplayName("Should keep no source key as it was given, and still tell long keys apart")
    void shouldBoundTheSourceKey() throws Exception {
        var store = store(MAX_TOTAL);
        String longKey = "k".repeat(1_000_000);

        String first = store.put(longKey + "a", BINDING, context);
        String second = store.put(longKey + "b", BINDING, context);

        Field sources = InMemoryPendingAuthorizationStore.class.getDeclaredField("sources");
        sources.setAccessible(true);
        Map<?, ?> kept = (Map<?, ?>) sources.get(store);
        assertAll("the per-source bound of 1 applies to each key by itself",
                () -> assertEquals(2, kept.size()),
                () -> assertTrue(kept.keySet().stream().allMatch(key -> key.toString().length() <= 64),
                        "a source key costs a bounded memory"),
                () -> assertTrue(store.take(first, BINDING).isPresent()),
                () -> assertTrue(store.take(second, BINDING).isPresent()));
    }

    @Test
    @DisplayName("Should give the total slot back when storing a login fails, and keep the login it would replace")
    void shouldGiveTheSlotBackWhenStoringFails() {
        AtomicInteger references = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        var store = new InMemoryPendingAuthorizationStore(new PendingAuthorizationLimits(LIFETIME, 1, MAX_TOTAL),
                clock, () -> {
                    if (failures.getAndDecrement() > 0) {
                        throw new IllegalStateException("no entropy");
                    }
                    return "reference-" + references.getAndIncrement();
                });
        String kept = store.put("source-0", BINDING, context);

        failures.set(MAX_TOTAL + 1);
        assertThrows(IllegalStateException.class, () -> store.put("source-0", BINDING, context));
        for (int attempt = 0; attempt < MAX_TOTAL; attempt++) {
            String source = "failing-" + attempt;
            assertThrows(IllegalStateException.class, () -> store.put(source, BINDING, context));
        }

        assertDoesNotThrow(() -> {
            for (int source = 1; source < MAX_TOTAL; source++) {
                store.put("source-" + source, BINDING, context);
            }
        }, "every other slot is still free");
        assertTrue(store.take(kept, BINDING).isPresent(), "a failed start replaces no login");
    }
}
