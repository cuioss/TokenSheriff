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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The store contract of {@link InMemoryPendingAuthorizationStore} ({@code CLIENT-37}): the opaque
 * reference, the single-use browser-bound {@code take} (RFC 9700 §4.7, {@code T-LOGIN-CSRF}),
 * {@code release}, expiry and argument checks. Time is driven by a mutable test clock; no case sleeps.
 */
@DisplayName("InMemoryPendingAuthorizationStore")
class InMemoryPendingAuthorizationStoreTest {

    private static final String REDIRECT_URI = "https://app.example.com/callback";
    private static final String SOURCE = "source-a";
    private static final String BINDING = "browser-binding-value";
    private static final Duration LIFETIME = PendingAuthorizationLimits.MIN_LIFETIME;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final InMemoryPendingAuthorizationStore store = new InMemoryPendingAuthorizationStore(
            new PendingAuthorizationLimits(LIFETIME, 3, PendingAuthorizationLimits.MIN_MAX_TOTAL), clock);

    @Test
    @DisplayName("Should return a URL-safe reference of at least 128 bits, different for every put")
    void shouldReturnUrlSafeRandomReference() {
        String first = store.put(SOURCE, BINDING, FlowContext.create(REDIRECT_URI));
        String second = store.put(SOURCE, BINDING, FlowContext.create(REDIRECT_URI));

        assertAll("reference",
                () -> assertTrue(first.matches("[A-Za-z0-9_-]+"), "base64url without padding: " + first),
                () -> assertTrue(Base64.getUrlDecoder().decode(first).length >= 16, "at least 128 bits"),
                () -> assertNotEquals(first, second, "every put gets its own reference"));
    }

    @Test
    @DisplayName("Should hand out the stored context exactly once for the matching binding")
    void shouldTakeOnceWithMatchingBinding() {
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put(SOURCE, BINDING, context);

        Optional<FlowContext> first = store.take(reference, BINDING);
        Optional<FlowContext> second = store.take(reference, BINDING);

        assertAll("single use",
                () -> assertSame(context, first.orElseThrow(), "the stored context is returned"),
                () -> assertTrue(second.isEmpty(), "a second take finds nothing"));
    }

    @ParameterizedTest(name = "binding ''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "other-binding", "browser-binding-valuE", "browser-binding-value "})
    @DisplayName("Should refuse a wrong, blank or missing binding without consuming the record")
    void shouldRefuseWrongBindingAndKeepRecord(String presented) {
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put(SOURCE, BINDING, context);

        Optional<FlowContext> refused = store.take(reference, presented);
        Optional<FlowContext> taken = store.take(reference, BINDING);

        assertAll("binding",
                () -> assertTrue(refused.isEmpty(), "the wrong binding is refused"),
                () -> assertSame(context, taken.orElseThrow(), "the record survives the refusal"));
    }

    @Test
    @DisplayName("Should tell apart bindings that differ only in an unpaired surrogate")
    void shouldRefuseBindingWithDifferentUnpairedSurrogate() {
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put(SOURCE, "\uD800", context);

        Optional<FlowContext> otherSurrogate = store.take(reference, "\uD801");
        Optional<FlowContext> replacement = store.take(reference, "?");
        Optional<FlowContext> taken = store.take(reference, "\uD800");

        assertAll("unpaired surrogates",
                () -> assertTrue(otherSurrogate.isEmpty(), "another unpaired surrogate is refused"),
                () -> assertTrue(replacement.isEmpty(), "the encoder's replacement character is refused"),
                () -> assertSame(context, taken.orElseThrow(), "the same unpaired surrogate is accepted"));
    }

    @ParameterizedTest(name = "value ''{0}''")
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("Should refuse a put with a blank source key or binding")
    void shouldRefuseBlankPutArguments(String blank) {
        FlowContext context = FlowContext.create(REDIRECT_URI);

        assertAll("blank arguments",
                () -> assertThrows(IllegalArgumentException.class, () -> store.put(blank, BINDING, context),
                        "a blank source key is refused"),
                () -> assertThrows(IllegalArgumentException.class, () -> store.put(SOURCE, blank, context),
                        "a blank binding is refused"));
    }

    @Test
    @DisplayName("Should refuse a put with a null source key, binding or context")
    @SuppressWarnings("DataFlowIssue")
    void shouldRefuseNullPutArguments() {
        FlowContext context = FlowContext.create(REDIRECT_URI);

        assertAll("null arguments",
                () -> assertThrows(NullPointerException.class, () -> store.put(null, BINDING, context),
                        "a null source key is refused"),
                () -> assertThrows(NullPointerException.class, () -> store.put(SOURCE, null, context),
                        "a null binding is refused"),
                () -> assertThrows(NullPointerException.class, () -> store.put(SOURCE, BINDING, null),
                        "a null context is refused"));
    }

    @Test
    @DisplayName("Should free the record on release, so a later take finds nothing")
    void shouldReleaseRecord() {
        String reference = store.put(SOURCE, BINDING, FlowContext.create(REDIRECT_URI));

        boolean released = store.release(reference);

        assertAll("release",
                () -> assertTrue(released, "the record was removed"),
                () -> assertTrue(store.take(reference, BINDING).isEmpty(), "a released record is gone"),
                () -> assertFalse(store.release(reference), "a second release finds nothing"));
    }

    @Test
    @DisplayName("Should find nothing to release for an unknown or null reference")
    void shouldNotReleaseUnknownReference() {
        assertAll("unknown release",
                () -> assertFalse(store.release("unknown-reference"), "an unknown reference releases nothing"),
                () -> assertFalse(store.release(null), "a null reference releases nothing"));
    }

    @Test
    @DisplayName("Should refuse a take once the lifetime has passed")
    void shouldExpireRecord() {
        String reference = store.put(SOURCE, BINDING, FlowContext.create(REDIRECT_URI));
        clock.advance(LIFETIME);

        Optional<FlowContext> taken = store.take(reference, BINDING);

        assertAll("expiry",
                () -> assertTrue(taken.isEmpty(), "an expired record is refused"),
                () -> assertFalse(store.release(reference), "the expired record was removed"));
    }

    @Test
    @DisplayName("Should still hand out a record just before its lifetime ends")
    void shouldTakeBeforeExpiry() {
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put(SOURCE, BINDING, context);
        clock.advance(LIFETIME.minusMillis(1));

        Optional<FlowContext> taken = store.take(reference, BINDING);

        assertSame(context, taken.orElseThrow(), "a record within its lifetime is handed out");
    }

    @Test
    @DisplayName("Should find nothing for an unknown or null reference")
    void shouldFindNothingForUnknownReference() {
        store.put(SOURCE, BINDING, FlowContext.create(REDIRECT_URI));

        assertAll("unknown reference",
                () -> assertTrue(store.take("unknown-reference", BINDING).isEmpty(), "an unknown reference is empty"),
                () -> assertTrue(store.take(null, BINDING).isEmpty(), "a null reference is empty"));
    }

    @Test
    @DisplayName("Should apply the default per-source and total bounds when constructed without limits")
    void shouldWorkWithDefaults() {
        var defaultStore = new InMemoryPendingAuthorizationStore();
        FlowContext context = FlowContext.create(REDIRECT_URI);

        String oldest = defaultStore.put(SOURCE, BINDING, context);
        String second = defaultStore.put(SOURCE, BINDING, context);
        // 255 more make 257 starts of one source against its default bound of 256
        IntStream.range(0, 255).forEach(start -> defaultStore.put(SOURCE, BINDING, context));
        // 9,744 starts of other sources fill the default total bound of 10,000
        IntStream.range(0, 9_744).forEach(start -> defaultStore.put("other-" + start % 100, BINDING, context));

        assertAll("default limits",
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> defaultStore.put("late-source", BINDING, context), "refused at the default total bound"),
                () -> assertTrue(defaultStore.take(oldest, BINDING).isEmpty(),
                        "evicted at the default per-source bound"),
                () -> assertSame(context, defaultStore.take(second, BINDING).orElseThrow(),
                        "the second record is still held"));
    }

    @Test
    @DisplayName("Should refuse null constructor arguments")
    @SuppressWarnings("DataFlowIssue")
    void shouldRefuseNullConstructorArguments() {
        var limits = PendingAuthorizationLimits.defaults();

        assertAll("null constructor arguments",
                () -> assertThrows(NullPointerException.class, () -> new InMemoryPendingAuthorizationStore(null, clock),
                        "null limits are refused"),
                () -> assertThrows(NullPointerException.class, () -> new InMemoryPendingAuthorizationStore(limits, null),
                        "a null clock is refused"));
    }

    /** A clock whose instant the test moves forward explicitly. */
    static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
