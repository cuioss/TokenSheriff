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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Shared fixture for the wired test classes that pin how {@link TokenLifecycleManager} carries out the
 * published {@link de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition} table: one session holding
 * a presented refresh token, a generated successor the mock token endpoint can rotate to, and a recording
 * revocation client. A subclass initializes it from its own {@code @BeforeEach} via
 * {@link #initDispositionFixture(URIBuilder)}.
 *
 * @since 1.0
 */
abstract class RefreshDispositionTestSupport extends RefreshTestSupport {

    protected ClientConfiguration config;
    protected ProviderMetadata metadata;
    protected RefreshFlow flow;
    protected RecordingRevocationClient revocationClient;
    protected String session;
    protected String presented;
    protected String successor;

    /** Initializes the refresh fixture and the session, presented token and successor of one case. */
    protected void initDispositionFixture(URIBuilder uriBuilder) {
        initRefreshFixture();
        config = config();
        metadata = metadata(uriBuilder);
        flow = refreshFlow(config);
        revocationClient = new RecordingRevocationClient(config);
        session = Generators.letterStrings(10, 20).next();
        presented = Generators.letterStrings(20, 30).next();
        successor = Generators.letterStrings(31, 40).next();
    }

    /** A manager over {@code store} holding a plain bearer bundle with the presented refresh token. */
    protected TokenLifecycleManager managerHolding(ScriptedTokenStore store) {
        var manager = new TokenLifecycleManager(store, new RefreshScheduler());
        manager.store(session, bearerBundle(presented, null));
        return manager;
    }

    /** Drives the wired refresh of the fixture session. */
    protected Optional<StoredToken> refresh(TokenLifecycleManager manager) {
        return manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth(config));
    }

    /** The token endpoint answers with a valid access token, rotating to {@code refreshToken} when given. */
    protected void respondRotating(@Nullable String refreshToken) {
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), refreshToken, null, 300));
    }

    /** The session still holds the presented token, nothing is revoked, no WARN and no token is logged. */
    protected void assertKeptUntouched(TokenLifecycleManager manager) {
        assertAll(
                () -> assertEquals(presented, manager.get(session).orElseThrow().refreshToken(),
                        "the still-valid presented token is kept"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, TokenLifecycleManager.class);
        assertNoTokenLogged();
    }

    /** Exactly one WARN record carries {@code identifier}. */
    protected static void assertWarn(String identifier) {
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, identifier);
    }

    /** No captured record carries {@code identifier}, at any level. */
    protected static void assertNotLogged(String identifier, String reason) {
        assertFalse(TestLoggerFactory.getTestHandler().getRecords().stream()
                .anyMatch(logRecord -> String.valueOf(logRecord.getMessage()).contains(identifier)), reason);
    }

    /** No captured record, at any level, carries the presented token or the successor. */
    protected void assertNoTokenLogged() {
        for (LogRecord logRecord : TestLoggerFactory.getTestHandler().getRecords()) {
            String message = String.valueOf(logRecord.getMessage());
            assertFalse(message.contains(presented), "the presented token must not be logged: " + message);
            assertFalse(message.contains(successor), "the successor must not be logged: " + message);
        }
    }
}
