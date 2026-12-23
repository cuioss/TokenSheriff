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

import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.groups.UniAwait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link BffIdentityProvider}: the {@code SecurityIdentity} of a session ({@code BFF-5}), and that the work
 * that builds it is handed to the worker thread ({@code BFF-10}).
 */
@DisplayName("Identity provider")
class BffIdentityProviderTest {

    private final GateFixture fixture = new GateFixture();
    private final List<String> order = new ArrayList<>();
    private final AtomicBoolean insideRunBlocking = new AtomicBoolean();

    /** Runs the supplier inline and records that the gate's work ran inside {@code runBlocking} only. */
    private final AuthenticationRequestContext context = function -> Uni.createFrom().item(() -> {
        insideRunBlocking.set(true);
        try {
            return function.get();
        } finally {
            insideRunBlocking.set(false);
        }
    });

    private BffIdentityProvider provider(boolean augmented) {
        SessionGate gate = new SessionGate(fixture.sessions, _ -> {
            order.add(insideRunBlocking.get() ? "refresh inside runBlocking" : "refresh on the caller's thread");
            return SessionRefreshOutcome.NOT_DUE;
        }, fixture.sideTable, augmented);
        return new BffIdentityProvider(new FixedInstance<>(gate));
    }

    @Test
    @DisplayName("names the subject as principal, the groups as roles and the identity values as attributes")
    void shouldBuildIdentity() {
        String cookie = fixture.login("g-readers", "g-signers");
        SessionAuthenticationRequest request = new SessionAuthenticationRequest(cookie);

        SecurityIdentity identity = provider(false).authenticate(request, context).await().indefinitely();

        assertAll(
                () -> assertEquals(GateFixture.SUBJECT, identity.getPrincipal().getName()),
                () -> assertFalse(identity.isAnonymous()),
                () -> assertEquals(Set.of("g-readers", "g-signers"), identity.getRoles()),
                () -> assertEquals(Map.of("iss", GateFixture.ISSUER, "sub", GateFixture.SUBJECT, "sid", "sid-1",
                                "acr", "acr-1", "amr", List.of("pwd"), "auth_time", Instant.parse("2025-12-31T23:50:00Z")),
                        identity.getAttributes()),
                () -> assertEquals(BffIdentityProvider.SESSION_ATTRIBUTES, identity.getAttributes().keySet(),
                        "every attribute the session supplies is a name the application cannot use"),
                () -> assertEquals(Set.of(), identity.getCredentials(), "no token is among what the identity holds"));
    }

    @Test
    @DisplayName("adds the values of the application's augmentors, which never replace an identity value")
    void shouldAddAugmentedValues() {
        String cookie = fixture.login();
        fixture.sideTable.remember(fixture.resolved(cookie).sessionReference(), Map.of("tenant", "t-1", "sub", "forged"));

        SecurityIdentity identity = provider(true)
                .authenticate(new SessionAuthenticationRequest(cookie), context).await().indefinitely();

        assertEquals("t-1", identity.getAttribute("tenant"));
        assertEquals(GateFixture.SUBJECT, identity.getAttribute("sub"));
    }

    @Test
    @DisplayName("passes on no value of an augmentor under a name of the session's, also when the session has none")
    void shouldNotPassOnApplicationValueUnderSessionName() {
        SecurityIdentity identity = BffIdentityProvider.identityOf(SessionRecord.builder()
                        .iss(GateFixture.ISSUER).sub(GateFixture.SUBJECT).amr(List.of()).groups(List.of()).build(),
                Map.of("acr", "urn:acr:forged", "auth_time", 1L, "sid", "forged", "tenant", "t-1"));

        assertEquals(Set.of("iss", "sub", "amr", "tenant"), identity.getAttributes().keySet(),
                "an absent acr, auth_time or sid reads as absent, not as what the application stored");
    }

    @Test
    @DisplayName("leaves out the identity values the session does not hold")
    void shouldLeaveOutAbsentValues() {
        SecurityIdentity identity = BffIdentityProvider.identityOf(SessionRecord.builder()
                .iss(GateFixture.ISSUER).sub(GateFixture.SUBJECT).amr(List.of()).groups(List.of()).build(), Map.of());

        assertEquals(Set.of("iss", "sub", "amr"), identity.getAttributes().keySet());
        assertEquals(Set.of(), identity.getRoles());
    }

    @Test
    @DisplayName("runs the gate, and with it the token refresh, inside runBlocking only")
    void shouldRunOffTheEventLoop() {
        String cookie = fixture.login();
        BffIdentityProvider provider = provider(false);

        Uni<SecurityIdentity> pending = provider.authenticate(new SessionAuthenticationRequest(cookie), context);
        List<String> beforeSubscription = List.copyOf(order);
        pending.await().indefinitely();

        assertEquals(List.of(), beforeSubscription, "authenticate itself does no work on the calling thread");
        assertEquals(List.of("refresh inside runBlocking"), order);
    }

    @Test
    @DisplayName("fails the authentication of a request without a live session, with no message")
    void shouldFailWithoutSession() {
        SessionAuthenticationRequest request = new SessionAuthenticationRequest("__Host-sheriff-session=unknown");
        Uni<SecurityIdentity> pending = provider(false).authenticate(request, context);

        UniAwait<SecurityIdentity> awaited = pending.await();

        AuthenticationFailedException failure = assertThrows(AuthenticationFailedException.class,
                awaited::indefinitely);

        assertNull(failure.getMessage());
        assertEquals(List.of(), request.setCookieHeaders());
    }

    @Test
    @DisplayName("leaves the clearing cookies of a session that is gone with the request")
    void shouldLeaveClearingCookies() {
        String cookie = fixture.login();
        SessionGate gate = new SessionGate(fixture.sessions, _ -> SessionRefreshOutcome.GONE, fixture.sideTable, false);
        SessionAuthenticationRequest request = new SessionAuthenticationRequest(cookie);
        Uni<SecurityIdentity> pending = new BffIdentityProvider(new FixedInstance<>(gate)).authenticate(request, context);

        UniAwait<SecurityIdentity> awaited = pending.await();

        assertThrows(AuthenticationFailedException.class, awaited::indefinitely);

        assertEquals(fixture.sessions.clearingSetCookieHeaders(), request.setCookieHeaders());
        assertEquals(SessionAuthenticationRequest.class, new BffIdentityProvider(new FixedInstance<>(gate)).getRequestType());
    }
}
