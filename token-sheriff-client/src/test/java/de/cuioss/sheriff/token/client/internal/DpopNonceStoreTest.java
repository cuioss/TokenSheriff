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
package de.cuioss.sheriff.token.client.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("DpopNonceStore keeps the last echoable nonce of a bounded number of endpoints")
class DpopNonceStoreTest {

    private static final String ENDPOINT = "https://issuer.example.com/token";

    @Test
    @DisplayName("should answer the last nonce of an endpoint and none for another endpoint")
    void shouldKeepTheLastNoncePerEndpoint() {
        var store = new DpopNonceStore();

        store.remember(ENDPOINT, "nonce-1");
        store.remember(ENDPOINT, "nonce-2");

        assertAll(
                () -> assertEquals(Optional.of("nonce-2"), store.lastNonce(ENDPOINT),
                        "a later nonce replaces the earlier one"),
                () -> assertEquals(Optional.empty(), store.lastNonce(ENDPOINT + "/other"),
                        "a nonce belongs to the endpoint that supplied it"));
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {"", "   ", "line\rbreak", "line\nbreak", "nul\u0000byte"})
    @DisplayName("should ignore a value a proof cannot echo and keep the earlier nonce")
    void shouldIgnoreAValueThatCannotBeEchoed(String refused) {
        var store = new DpopNonceStore();
        store.remember(ENDPOINT, "nonce-1");

        store.remember(ENDPOINT, refused);

        assertAll(
                () -> assertFalse(DpopNonceStore.isEchoable(refused)),
                () -> assertEquals(Optional.of("nonce-1"), store.lastNonce(ENDPOINT),
                        "the refused value must not replace the nonce kept before"));
    }

    @Test
    @DisplayName("should forget a nonce only while it is the one kept for the endpoint")
    void shouldForgetOnlyTheKeptNonce() {
        var store = new DpopNonceStore();
        store.remember(ENDPOINT, "nonce-2");

        store.forget(ENDPOINT, "nonce-1");
        Optional<String> afterForgettingAnEarlierOne = store.lastNonce(ENDPOINT);
        store.forget(ENDPOINT, "nonce-2");

        assertAll(
                () -> assertEquals(Optional.of("nonce-2"), afterForgettingAnEarlierOne,
                        "a newer nonce is not dropped for the refusal of an earlier one"),
                () -> assertEquals(Optional.empty(), store.lastNonce(ENDPOINT), "the refused nonce is dropped"));
    }

    /**
     * The store holds {@code kept} before each answer. The columns are the nonce the request carried,
     * whether the answer is a success, the {@code DPoP-Nonce} of the answer, and what is kept afterwards;
     * an empty cell is an absent value.
     */
    @ParameterizedTest(name = "sent {0}, success {1}, supplied {2}: kept {3}")
    @CsvSource(delimiter = '|', value = {
            "kept | true  | next | next",
            "kept | false | next | next",
            "     | false | next | next",
            "kept | false |      |",
            "kept | false | '  ' |",
            "kept | true  |      | kept",
            "kept | true  | '  ' | kept",
            "     | false |      | kept",
            "     | true  |      | kept",
            "old  | false |      | kept"})
    @DisplayName("should keep the nonce an answer names, and forget the one a refused request carried")
    void shouldKeepOrForgetForAnAnswer(String sent, boolean success, String supplied, String expected) {
        var store = new DpopNonceStore();
        store.remember(ENDPOINT, "kept");

        store.keepOrForget(ENDPOINT, sent, success, supplied);

        assertEquals(Optional.ofNullable(expected), store.lastNonce(ENDPOINT));
    }

    @Test
    @DisplayName("should require the endpoint of an answer")
    void shouldRequireTheEndpointOfAnAnswer() {
        var store = new DpopNonceStore();

        assertThrows(NullPointerException.class, () -> store.keepOrForget(null, null, true, null));
    }

    @Test
    @DisplayName("should keep a nonce of the longest length and ignore a longer one")
    void shouldBoundTheLengthOfANonce() {
        var store = new DpopNonceStore();
        String longest = "n".repeat(DpopNonceStore.MAX_NONCE_LENGTH);

        store.remember(ENDPOINT, longest);
        store.remember(ENDPOINT, longest + "n");

        assertEquals(Optional.of(longest), store.lastNonce(ENDPOINT));
    }

    @Test
    @DisplayName("should drop the endpoint used longest ago when one more than the bound arrives")
    void shouldDropTheEndpointUsedLongestAgo() {
        var store = new DpopNonceStore();
        for (int index = 0; index < DpopNonceStore.MAX_ENDPOINTS; index++) {
            store.remember(ENDPOINT + index, "nonce-" + index);
        }
        // Reading endpoint 0 makes endpoint 1 the one used longest ago.
        assertTrue(store.lastNonce(ENDPOINT + 0).isPresent());

        store.remember(ENDPOINT + "new", "nonce-new");

        assertAll(
                () -> assertEquals(Optional.empty(), store.lastNonce(ENDPOINT + 1), "the eldest entry is dropped"),
                () -> assertEquals(Optional.of("nonce-0"), store.lastNonce(ENDPOINT + 0), "a used entry stays"),
                () -> assertEquals(Optional.of("nonce-new"), store.lastNonce(ENDPOINT + "new")));
    }

    @Test
    @DisplayName("should stay consistent when many threads write and read")
    void shouldStayConsistentUnderConcurrentUse() throws Exception {
        var store = new DpopNonceStore();
        int threads = 8;
        int rounds = 2_000;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> workers = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            for (int thread = 0; thread < threads; thread++) {
                String nonce = "n-" + thread;
                workers.add(executor.submit(() -> {
                    start.await();
                    for (int round = 0; round < rounds; round++) {
                        store.remember(ENDPOINT + (round % (2 * DpopNonceStore.MAX_ENDPOINTS)), nonce);
                        store.lastNonce(ENDPOINT + (round % DpopNonceStore.MAX_ENDPOINTS));
                    }
                    return null;
                }));
            }
            start.countDown();
            // get hands a failure of a worker to this thread: a worker that ended early fails the test.
            for (Future<Void> worker : workers) {
                worker.get(30, TimeUnit.SECONDS);
            }
        }

        long kept = 0;
        for (int index = 0; index < 2 * DpopNonceStore.MAX_ENDPOINTS; index++) {
            if (store.lastNonce(ENDPOINT + index).isPresent()) {
                kept++;
            }
        }
        assertEquals(DpopNonceStore.MAX_ENDPOINTS, kept, "the store holds exactly its bound of endpoints");
    }
}
