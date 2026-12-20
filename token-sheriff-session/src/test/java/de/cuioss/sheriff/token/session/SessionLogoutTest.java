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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.EndSessionFlow;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.token;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins {@link SessionLogout} ({@code SESSION-6}): an RP-initiated logout ends the session before the
 * {@link LogoutStep} runs — asserted from inside a recording {@link RevocationClient}, which sees the handle
 * resolve nothing, the token store empty and the {@link SessionEndCause#LOGOUT} event already published —
 * and the refresh token is revoked before the access token; the post-logout redirect URI and the state reach
 * the end-session redirect; a handle that names no live session, and a live session that holds no tokens,
 * call no revocation and yield neither redirect nor state; and a failed clear surfaces as the
 * {@link IllegalStateException} of {@link SessionBinding#end} after the session has ended, for a live and
 * for an expired session alike, with nothing revoked.
 */
@EnableTestLogger
@DisplayName("SessionLogout")
class SessionLogoutTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    private static final String HINT_REFRESH_TOKEN = "refresh_token";
    private static final String HINT_ACCESS_TOKEN = "access_token";
    private static final String REGISTERED_REDIRECT = "https://rp.example.com/postlogout";

    private static final ClientConfiguration CLIENT_CONFIGURATION = ClientConfiguration.builder()
            .issuer("https://issuer.example.com")
            .clientId("session-logout-client")
            .clientSecret("session-logout-secret")
            .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
            .build();

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final SessionEndedListener recordingListener = events::add;
    private final ProviderMetadata metadata = new ProviderMetadata();
    private final ClientAuthentication auth = new ClientSecretBasicAuth(CLIENT_CONFIGURATION.getClientId(),
            CLIENT_CONFIGURATION.getClientSecret());

    private ServerSessionBinding binding(InMemoryTokenStore store) {
        return new ServerSessionBinding(SessionConfiguration.builder()
                        .lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
                new TokenLifecycleManager(store, new RefreshScheduler()), clock, List.of(recordingListener));
    }

    private static LogoutStep logoutStep(RevocationClient revocationClient) {
        return new LogoutStep(revocationClient,
                new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(REGISTERED_REDIRECT))));
    }

    private static SessionLogout logout(SessionBinding binding, RevocationClient revocationClient) {
        return new SessionLogout(binding, logoutStep(revocationClient));
    }

    private static InMemoryTokenStore failingStore() {
        return new InMemoryTokenStore() {
            @Override
            public Optional<StoredToken> remove(String sessionId) {
                throw new IllegalStateException("store failure");
            }
        };
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    @Test
    @DisplayName("Should end the session before the logout step revokes, refresh token first")
    void shouldEndSessionBeforeRevoking() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(
                () -> binding.resolve(handle).isEmpty() && tokenStore.heldCount() == 0
                        && causes().equals(List.of(SessionEndCause.LOGOUT)));

        LogoutResult result = logout(binding, revocationClient).logout(handle, metadata, auth, null, null);

        assertAll("end first, then revoke",
                () -> assertEquals(List.of(
                                new Revocation(HINT_REFRESH_TOKEN, "refresh-at1", true),
                                new Revocation(HINT_ACCESS_TOKEN, "at1", true)), revocationClient.revocations(),
                        "both tokens revoked, refresh token first, each after the session had ended"),
                () -> assertEquals(new LogoutResult(null, null), result, "no redirect was asked for"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "the session ended once, by logout"));
    }

    @Test
    @DisplayName("Should pass the post-logout redirect URI and the state through to the end-session redirect")
    void shouldPassRedirectUriAndStateThrough() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, new StoredToken("at1", "refresh-at1", "id-token-1", null, null, null)));
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);
        ProviderMetadata withEndSession = new ProviderMetadata();
        withEndSession.endSessionEndpoint = "https://issuer.example.com/logout";
        String state = "logout-state-1";

        LogoutResult result = logout(binding, revocationClient)
                .logout(handle, withEndSession, auth, REGISTERED_REDIRECT, state);

        String redirect = result.redirect();
        assertAll("the redirect carries what the caller passed",
                () -> assertEquals(state, result.state(), "the supplied state is the one used"),
                () -> assertNotNull(redirect, "a redirect was built"),
                () -> assertTrue(redirect.startsWith("https://issuer.example.com/logout?"), "to the end-session endpoint"),
                () -> assertTrue(redirect.contains("state=" + state), "the redirect carries the state"),
                () -> assertTrue(redirect.contains("post_logout_redirect_uri="
                                + URLEncoder.encode(REGISTERED_REDIRECT, StandardCharsets.UTF_8)),
                        "the redirect carries the post-logout redirect URI"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "the session ended once, by logout"));
    }

    @Test
    @DisplayName("Should call no revocation for a session that has already ended")
    void shouldRevokeNothingForEndedSession() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        binding.end(handle);
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);

        LogoutResult result = logout(binding, revocationClient).logout(handle, metadata, auth, null, null);

        assertAll("nothing to revoke",
                () -> assertEquals(List.of(), revocationClient.revocations(), "no revocation is called"),
                () -> assertEquals(new LogoutResult(null, null), result, "neither redirect nor state"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "the second logout ends nothing"));
    }

    @Test
    @DisplayName("Should call no revocation for a handle that names no session")
    void shouldRevokeNothingForUnknownHandle() {
        ServerSessionBinding binding = binding(tokenStore);
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);

        LogoutResult result = logout(binding, revocationClient)
                .logout(SessionHandle.generate(new SecureRandom()), metadata, auth, null, null);

        assertAll("nothing to revoke",
                () -> assertEquals(List.of(), revocationClient.revocations(), "no revocation is called"),
                () -> assertEquals(new LogoutResult(null, null), result, "neither redirect nor state"),
                () -> assertEquals(List.of(), causes(), "no session ended"));
    }

    @Test
    @DisplayName("Should end a live session that holds no tokens, call no revocation and build no redirect")
    void shouldEndLiveSessionWithoutTokens() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);
        ProviderMetadata withEndSession = new ProviderMetadata();
        withEndSession.endSessionEndpoint = "https://issuer.example.com/logout";

        LogoutResult result = logout(binding, revocationClient)
                .logout(handle, withEndSession, auth, REGISTERED_REDIRECT, "logout-state-1");

        assertAll("a live session without tokens",
                () -> assertEquals(List.of(), revocationClient.revocations(), "no revocation is called"),
                () -> assertEquals(new LogoutResult(null, null), result,
                        "neither redirect nor state, although both were asked for"),
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "the session ended once, by logout"));
    }

    @Test
    @DisplayName("Should call no revocation for an expired session and clear its tokens by the eviction")
    void shouldRevokeNothingForExpiredSession() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        clock.advance(IDLE_TIMEOUT);
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);

        LogoutResult result = logout(binding, revocationClient).logout(handle, metadata, auth, null, null);

        assertAll("expired session",
                () -> assertEquals(List.of(), revocationClient.revocations(), "no revocation is called"),
                () -> assertEquals(new LogoutResult(null, null), result, "neither redirect nor state"),
                () -> assertEquals(List.of(SessionEndCause.EXPIRY), causes(), "the session ended by expiry"),
                () -> assertEquals(0, tokenStore.heldCount(), "the eviction cleared its tokens"));
    }

    @Test
    @DisplayName("Should surface a failed clear after the session ended, and revoke nothing")
    void shouldSurfaceFailedClear() {
        ServerSessionBinding binding = binding(failingStore());
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);
        SessionLogout sessionLogout = logout(binding, revocationClient);

        assertThrows(IllegalStateException.class, () -> sessionLogout.logout(handle, metadata, auth, null, null),
                "the failed clear is surfaced as SessionBinding#end reports it");

        assertAll("ended, not revoked",
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended all the same"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "its event was published"),
                () -> assertEquals(List.of(), revocationClient.revocations(), "nothing is revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
    }

    @Test
    @DisplayName("Should surface a failed clear of an expired session after its eviction, and revoke nothing")
    void shouldSurfaceFailedClearOfExpiredSession() {
        ServerSessionBinding binding = binding(failingStore());
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        clock.advance(IDLE_TIMEOUT);
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);
        SessionLogout sessionLogout = logout(binding, revocationClient);

        assertThrows(IllegalStateException.class, () -> sessionLogout.logout(handle, metadata, auth, null, null),
                "the failed clear of the evicted session is surfaced");

        assertAll("evicted, not revoked",
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended all the same"),
                () -> assertEquals(List.of(SessionEndCause.EXPIRY), causes(), "it ended by expiry"),
                () -> assertEquals(List.of(), revocationClient.revocations(), "nothing is revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
    }

    @Test
    @DisplayName("Should reject absent constructor and logout arguments")
    void shouldRejectAbsentArguments() {
        ServerSessionBinding binding = binding(tokenStore);
        SessionHandle handle = binding.bind(sessionRecord("sub1", null));
        RecordingRevocationClient revocationClient = new RecordingRevocationClient(() -> true);
        LogoutStep logoutStep = logoutStep(revocationClient);
        SessionLogout sessionLogout = new SessionLogout(binding, logoutStep);

        assertAll("null arguments",
                () -> assertThrows(NullPointerException.class, () -> new SessionLogout(null, logoutStep)),
                () -> assertThrows(NullPointerException.class, () -> new SessionLogout(binding, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> sessionLogout.logout(null, metadata, auth, null, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> sessionLogout.logout(handle, null, auth, null, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> sessionLogout.logout(handle, metadata, null, null, null)),
                () -> assertTrue(binding.resolve(handle).isPresent(), "a refused logout ends nothing"));
    }

    /**
     * One revocation the logout step asked for.
     *
     * @param tokenTypeHint the RFC 7009 hint it carried
     * @param token         the token it named
     * @param sessionEnded  whether the session had ended, its tokens were cleared and its event published when
     *                      the revocation was asked for
     */
    private record Revocation(@Nullable String tokenTypeHint, String token, boolean sessionEnded) {
    }

    /**
     * A revocation client that sends nothing: it records each revocation in order, together with what the
     * observer reports about the session at that moment.
     */
    private static final class RecordingRevocationClient extends RevocationClient {

        private final BooleanSupplier sessionEnded;
        private final List<Revocation> revocations = Collections.synchronizedList(new ArrayList<>());

        RecordingRevocationClient(BooleanSupplier sessionEnded) {
            super(CLIENT_CONFIGURATION);
            this.sessionEnded = sessionEnded;
        }

        @Override
        public boolean revokeIfSupported(ProviderMetadata metadata, String token, @Nullable String tokenTypeHint,
                ClientAuthentication clientAuthentication) {
            revocations.add(new Revocation(tokenTypeHint, token, sessionEnded.getAsBoolean()));
            return true;
        }

        List<Revocation> revocations() {
            synchronized (revocations) {
                return List.copyOf(revocations);
            }
        }
    }
}
