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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@link SessionRefresher}: when the refresh coordinator is kept, when it is rebuilt, and what a request gets
 * while the identity provider's metadata cannot be resolved ({@code BFF-10}).
 */
@EnableTestLogger
@DisplayName("Session refresher")
class SessionRefresherTest {

    private static final String ISSUER = "https://idp.example.com";

    private final ProducedBff bff = new ProducedBff(ISSUER, Map.of());
    private final List<ProviderMetadata> built = new ArrayList<>();
    private final AtomicReference<Supplier<ProviderMetadata>> metadata = new AtomicReference<>();
    private final AtomicLong nanoTime = new AtomicLong(Long.MAX_VALUE - 5);
    private final SessionRefresher refresher = new SessionRefresher(() -> metadata.get().get(), instance -> {
        built.add(instance);
        return bff.coordinators.apply(instance);
    }, nanoTime::get);

    /** A session without a refresh token: the coordinator answers for it without a token request. */
    private SessionHandle handle() {
        SessionRecord sessionRecord = SessionRecord.builder().iss(ISSUER).sub("sub-alice")
                .amr(List.of()).groups(List.of()).build();
        String cookie = GateFixture.cookieOf(bff.sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, "sub-alice")).orElseThrow().setCookieHeaders());
        return bff.sessions.handle(cookie).orElseThrow();
    }

    private static ProviderMetadata metadataInstance() {
        ProviderMetadata instance = new ProviderMetadata();
        instance.issuer = ISSUER;
        instance.tokenEndpoint = ISSUER + "/token";
        return instance;
    }

    @Test
    @DisplayName("keeps one coordinator while the metadata instance stays the same")
    void shouldKeepCoordinator() {
        ProviderMetadata instance = metadataInstance();
        metadata.set(() -> instance);
        SessionHandle handle = handle();

        SessionRefreshOutcome first = refresher.refreshIfDue(handle);
        SessionRefreshOutcome second = refresher.refreshIfDue(handle);

        assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, first);
        assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, second);
        assertEquals(1, built.size());
        assertSame(instance, built.getFirst());
    }

    @Test
    @DisplayName("keeps the coordinator, and with it the back-off, while the cache hands out copies of one document")
    void shouldKeepCoordinatorForEqualCopies() {
        ProviderMetadata cached = metadataInstance();
        metadata.set(cached::copy);
        SessionHandle handle = handle();

        refresher.refreshIfDue(handle);
        refresher.refreshIfDue(handle);

        assertEquals(1, built.size());
    }

    @Test
    @DisplayName("builds a new coordinator when the metadata changed")
    void shouldRebuildCoordinatorForChangedMetadata() {
        ProviderMetadata first = metadataInstance();
        ProviderMetadata second = first.copy();
        second.tokenEndpoint = ISSUER + "/token-v2";
        SessionHandle handle = handle();

        metadata.set(() -> first);
        refresher.refreshIfDue(handle);
        metadata.set(() -> second);
        refresher.refreshIfDue(handle);
        refresher.refreshIfDue(handle);

        assertEquals(2, built.size());
        assertSame(second, built.getLast());
    }

    @Test
    @DisplayName("reports the session as not refreshable while the metadata cannot be resolved, and logs it once a minute")
    void shouldSkipWithoutMetadata() {
        SessionHandle handle = handle();
        metadata.set(() -> {
            throw new TransportException("discovery failed for https://idp.example.com?secret=1");
        });

        SessionRefreshOutcome first = refresher.refreshIfDue(handle);
        nanoTime.addAndGet(TimeUnit.MINUTES.toNanos(1) - 1);
        SessionRefreshOutcome second = refresher.refreshIfDue(handle);

        assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, first);
        assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, second);
        assertEquals(List.of(), built);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "TokenSheriffBff-110: Token refresh of a session skipped, the identity provider's metadata is"
                        + " unavailable: TransportException");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "secret=1");
    }

    @Test
    @DisplayName("logs the unavailable metadata again once a minute has passed, across an overflow of the clock")
    void shouldLogAgainAfterInterval() {
        SessionHandle handle = handle();
        metadata.set(() -> {
            throw new IllegalStateException("no token endpoint");
        });

        refresher.refreshIfDue(handle);
        // The monotonic clock wraps here: the bound is measured by a difference, which survives it.
        nanoTime.addAndGet(TimeUnit.MINUTES.toNanos(1));
        refresher.refreshIfDue(handle);

        assertEquals(2, TestLoggerFactory.getTestHandler()
                .resolveLogMessagesContaining(TestLogLevel.WARN, "TokenSheriffBff-110:").size());
    }

    @Test
    @DisplayName("refreshes again on the new coordinator once the metadata resolves")
    void shouldRecoverWhenMetadataResolves() {
        SessionHandle handle = handle();
        metadata.set(() -> {
            throw new IllegalStateException("no token endpoint");
        });
        refresher.refreshIfDue(handle);

        metadata.set(SessionRefresherTest::metadataInstance);
        SessionRefreshOutcome outcome = refresher.refreshIfDue(handle);

        assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, outcome);
        assertEquals(1, built.size());
    }
}
