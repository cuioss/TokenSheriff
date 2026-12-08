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

import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.NonNull;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Counting mock JWKS endpoint for the unknown-kid refresh tests.
 * <p>
 * Counts every request on the server side, so a test asserts how many fetches actually reached the
 * endpoint rather than what the loader believes it did. The served key set can be switched between the
 * default key ({@link InMemoryJWKSFactory#DEFAULT_KEY_ID}), a rotated key ({@link #ROTATED_KEY_ID}),
 * the default and the rotated key together, a third key ({@link #THIRD_KEY_ID}), changed key material
 * under the default key id, a key whose key id member is missing (dropped by the parser, so the set yields no
 * usable key) and a usable key whose key id is blank (so the set yields no key id). Failure responses can be injected as well: an
 * HTTP 500, a delayed response that runs into the read timeout, an oversized body, malformed JSON and an
 * empty key set. An optional gate holds a response back until the test releases it, and signals when a
 * request has arrived.
 */
class UnknownKidJwksDispatcher implements ModuleDispatcherElement {

    static final String LOCAL_PATH = "/unknown-kid/jwks.json";
    static final String ROTATED_KEY_ID = "alternative-key-id";
    static final String THIRD_KEY_ID = "third-key-id";

    /** Longest time a gated response waits for its release. */
    private static final int GATE_TIMEOUT_SECONDS = 10;

    /** Size of the oversized body, well above any JWKS a parser accepts. */
    private static final int OVERSIZED_BODY_LENGTH = 4 * 1024 * 1024;

    /** Key id of the key whose {@code kid} member is removed before it is served. */
    private static final String KID_LESS_KEY_LABEL = "kid-less-key";

    /**
     * The served response. The first five modes and {@code BLANK_KEY_ID} serve a usable key set;
     * {@code NO_KEY_ID} serves a key set whose only key is dropped for its missing {@code kid}, so it yields
     * no usable key; the others are failing or hostile responses.
     */
    enum Mode {
        DEFAULT_KEY(false), ROTATED_KEY(false), DEFAULT_AND_ROTATED_KEYS(false), THIRD_KEY(false),
        DEFAULT_KEY_CHANGED_MATERIAL(false), NO_KEY_ID(true), BLANK_KEY_ID(true), SERVER_ERROR(true), SLOW(true),
        OVERSIZED(true), MALFORMED(true), EMPTY_KEY_SET(true);

        private final boolean yieldsNoKeyId;

        Mode(boolean yieldsNoKeyId) {
            this.yieldsNoKeyId = yieldsNoKeyId;
        }

        /**
         * Whether the response yields no key id at all, whatever key set is installed: it fails, is hostile,
         * or yields no usable key or only a key with a blank key id. The unknown-kid refresh can never install
         * such a response.
         */
        boolean yieldsNoKeyId() {
            return yieldsNoKeyId;
        }
    }

    private final AtomicInteger requestCount = new AtomicInteger();
    private volatile Mode mode = Mode.DEFAULT_KEY;
    private volatile int slowResponseSeconds = 3;
    private volatile CountDownLatch requestArrived;
    private volatile CountDownLatch responseGate;

    int getRequestCount() {
        return requestCount.get();
    }

    void serve(Mode newMode) {
        this.mode = newMode;
    }

    void setSlowResponseSeconds(int seconds) {
        this.slowResponseSeconds = seconds;
    }

    /**
     * Holds the next responses back until {@code gate} is released, counting {@code arrived} down when a
     * request has reached the endpoint.
     */
    void holdResponses(CountDownLatch arrived, CountDownLatch gate) {
        this.requestArrived = arrived;
        this.responseGate = gate;
    }

    @Override
    public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
        requestCount.incrementAndGet();
        CountDownLatch arrived = requestArrived;
        if (arrived != null) {
            arrived.countDown();
        }
        awaitGate();
        Headers json = Headers.of("Content-Type", "application/json");
        return Optional.of(switch (mode) {
            case DEFAULT_KEY -> new MockResponse(200, json, InMemoryJWKSFactory.createDefaultJwks());
            case ROTATED_KEY -> new MockResponse(200, json,
                    InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS384, ROTATED_KEY_ID));
            case DEFAULT_AND_ROTATED_KEYS -> new MockResponse(200, json, combinedJwks(
                    InMemoryJWKSFactory.createDefaultJwks(),
                    InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS384, ROTATED_KEY_ID)));
            case THIRD_KEY -> new MockResponse(200, json,
                    InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS512, THIRD_KEY_ID));
            case DEFAULT_KEY_CHANGED_MATERIAL -> new MockResponse(200, json, InMemoryKeyMaterialHandler.createJwks(
                    InMemoryKeyMaterialHandler.Algorithm.RS384, InMemoryJWKSFactory.DEFAULT_KEY_ID));
            case NO_KEY_ID -> new MockResponse(200, json,
                    InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS384, KID_LESS_KEY_LABEL)
                            .replace("\"kid\":\"" + KID_LESS_KEY_LABEL + "\",", ""));
            case BLANK_KEY_ID -> new MockResponse(200, json,
                    InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS384, KID_LESS_KEY_LABEL)
                            .replace("\"kid\":\"" + KID_LESS_KEY_LABEL + "\"", "\"kid\":\"\""));
            case SERVER_ERROR -> new MockResponse(500, Headers.of(), "");
            case SLOW -> new MockResponse.Builder()
                    .code(200)
                    .headers(json)
                    .body(InMemoryJWKSFactory.createDefaultJwks())
                    .headersDelay(slowResponseSeconds, TimeUnit.SECONDS)
                    .build();
            case OVERSIZED -> new MockResponse(200, json,
                    "{\"keys\":[],\"padding\":\"" + "x".repeat(OVERSIZED_BODY_LENGTH) + "\"}");
            case MALFORMED -> new MockResponse(200, json, InMemoryJWKSFactory.createInvalidJson());
            case EMPTY_KEY_SET -> new MockResponse(200, json, InMemoryJWKSFactory.createEmptyJwks());
        });
    }

    /**
     * Joins the keys of several JWKS documents into one JWKS document.
     */
    private static String combinedJwks(String... jwks) {
        return Arrays.stream(jwks)
                .map(document -> document.substring(document.indexOf('[') + 1, document.lastIndexOf(']')))
                .collect(Collectors.joining(",", "{\"keys\":[", "]}"));
    }

    private void awaitGate() {
        CountDownLatch gate = responseGate;
        if (gate == null) {
            return;
        }
        try {
            if (!gate.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The response gate was not released in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the response gate", e);
        }
    }

    @Override
    public String getBaseUrl() {
        return LOCAL_PATH;
    }

    @Override
    public @NonNull Set<HttpMethodMapper> supportedMethods() {
        return Set.of(HttpMethodMapper.GET);
    }
}
