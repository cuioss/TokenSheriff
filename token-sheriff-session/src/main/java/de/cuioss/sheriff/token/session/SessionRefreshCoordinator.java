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
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.session.internal.SessionLogMessages;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.tools.logging.CuiLogger;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Refreshes a session's tokens near their expiry through the client engine ({@code SESSION-5}).
 * <p>
 * <strong>The engine decides.</strong> {@link #refreshIfDue} calls {@link TokenLifecycleManager#refresh} on the
 * binding's own manager, keyed by the session's internal id, which never leaves the binding. The engine's
 * single-flight collapses concurrent refreshes of one session onto one token request, and its
 * {@code RefreshDisposition} table decides what a refused refresh owes the session's tokens — this class
 * classifies no refusal and revokes nothing of its own. It observes the engine's decision through the token
 * store instead: when the refusal left the session without tokens, the session is ended with cause
 * {@link SessionEndCause#REFRESH} and {@code TokenSheriffSession-3} is logged; otherwise the session is kept
 * and a back-off is recorded. Either way the refusal is rethrown unchanged.
 * <p>
 * <strong>What is not refreshed.</strong> A session whose access token is not inside the engine's
 * proactive-refresh window, a session whose last refusal is younger than {@value #BACK_OFF_SECONDS} seconds,
 * and a session without a refresh token are left alone. A sender-constrained (DPoP) bundle is excluded
 * explicitly (ADR-0033 Q9): the engine's {@code refresh} refreshes plain-bearer sessions only, and the
 * {@code applyRefresh} route a DPoP refresh would take is a second single-flight and disposition path this
 * class does not open.
 * <p>
 * <strong>The record follows a new ID token.</strong> When the refreshed bundle carries an ID token other
 * than the one held before, its claims are read through
 * {@link IdTokenValidationBridge#validateRefreshedIdToken} and the session's record is rebuilt: the
 * {@code groups} come from the token, an absent claim meaning none; {@code sid}, {@code acr}, {@code amr} and
 * {@code auth_time} come from the token when it carries them and are kept otherwise; {@code iss} and
 * {@code sub} are kept, because they are fixed for the session's life. The record is written through
 * {@link SessionBinding#persist} only, so the handle is kept and a session that ended while the refresh was
 * in flight is not brought back. When the claims cannot be read, the session is ended with cause
 * {@link SessionEndCause#REFRESH} and the failure is rethrown. Without a new ID token the record is left as
 * it is.
 * <p>
 * <strong>Bounded back-off.</strong> The back-off map is keyed by the internal session id and holds at most
 * {@value #MAX_BACK_OFF_ENTRIES} entries. At the cap, entries whose back-off has passed are dropped first; a
 * refusal that still finds the map full is not recorded, so the next call may refresh again. A successful
 * refresh, and a refresh that ends the session or finds its tokens removed, drop the session's entry. A
 * session ended on another path keeps its entry: nothing reads it again, and it is dropped with the other
 * passed entries at the cap. The bound check, the purge and the insert run as one step under this
 * coordinator's monitor, so concurrent refusals cannot take the map past its bound.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
public final class SessionRefreshCoordinator {

    private static final CuiLogger LOGGER = new CuiLogger(SessionRefreshCoordinator.class);

    /** How long a session is left alone after a refused refresh that kept it. */
    static final long BACK_OFF_SECONDS = 5;

    /** The most back-off entries the coordinator holds. */
    static final int MAX_BACK_OFF_ENTRIES = 10_000;

    private static final Duration BACK_OFF = Duration.ofSeconds(BACK_OFF_SECONDS);

    private static final String CLAIM_SID = "sid";
    private static final String CLAIM_ACR = "acr";
    private static final String CLAIM_AMR = "amr";
    private static final String CLAIM_AUTH_TIME = "auth_time";

    private final ServerSessionBinding binding;
    private final ProviderMetadata metadata;
    private final RefreshFlow refreshFlow;
    private final RevocationClient revocationClient;
    private final IdTokenValidationBridge idTokenValidationBridge;
    private final ClientAuthentication clientAuthentication;

    /** The instant until which each session is backing off, keyed by internal id; guarded by {@code this}. */
    private final Map<String, Instant> backOffUntil = new HashMap<>();

    /**
     * @param binding                 the binding whose sessions are refreshed, on its own token lifecycle
     *                                manager and clock; never {@code null}
     * @param metadata                the resolved provider metadata, never {@code null}
     * @param refreshFlow             the refresh-token exchange, never {@code null}
     * @param revocationClient        the revocation client the engine uses for the revocations a refused
     *                                refresh owes, never {@code null}
     * @param idTokenValidationBridge the bridge that validates a refreshed ID token, never {@code null}
     * @param clientAuthentication    the client authentication presented to the authorization server, never
     *                                {@code null}
     */
    public SessionRefreshCoordinator(ServerSessionBinding binding, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication) {
        this.binding = Objects.requireNonNull(binding, "binding must not be null");
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        this.refreshFlow = Objects.requireNonNull(refreshFlow, "refreshFlow must not be null");
        this.revocationClient = Objects.requireNonNull(revocationClient, "revocationClient must not be null");
        this.idTokenValidationBridge = Objects.requireNonNull(idTokenValidationBridge,
                "idTokenValidationBridge must not be null");
        this.clientAuthentication = Objects.requireNonNull(clientAuthentication,
                "clientAuthentication must not be null");
    }

    /**
     * Refreshes the session a handle names when its access token is due.
     *
     * @param handle the handle of the session, never {@code null}
     * @return what was done; see {@link SessionRefreshOutcome}
     * @throws RuntimeException the refusal of the refresh, unchanged, after the session was ended (its tokens
     *                          were removed) or a back-off was recorded (it was kept); or the failure to read
     *                          the claims of the refreshed ID token, after the session was ended
     */
    public SessionRefreshOutcome refreshIfDue(SessionHandle handle) {
        Objects.requireNonNull(handle, "handle must not be null");
        Optional<ResolvedSession> resolved = binding.resolve(handle);
        if (resolved.isEmpty()) {
            return SessionRefreshOutcome.GONE;
        }
        ResolvedSession basis = resolved.get();
        Optional<String> internalSessionId = binding.internalSessionIdOf(basis);
        if (internalSessionId.isEmpty()) {
            return SessionRefreshOutcome.GONE;
        }
        String sessionId = internalSessionId.get();
        Optional<StoredToken> held = binding.heldTokens(sessionId);
        if (held.isEmpty() || !isRefreshable(held.get())) {
            return SessionRefreshOutcome.NOT_REFRESHABLE;
        }
        if (!binding.refreshDue(sessionId)) {
            return SessionRefreshOutcome.NOT_DUE;
        }
        if (isBackingOff(sessionId)) {
            return SessionRefreshOutcome.BACKING_OFF;
        }
        Optional<StoredToken> refreshed = refresh(sessionId);
        if (refreshed.isEmpty()) {
            // The engine found no refreshable bundle: the session's tokens were removed in flight, which is
            // what every end of the session does.
            clearBackOff(sessionId);
            return SessionRefreshOutcome.GONE;
        }
        clearBackOff(sessionId);
        return writeRecord(basis, sessionId, held.get(), refreshed.get());
    }

    /** A bundle the engine's {@code refresh} may refresh: a refresh token, and no sender-constraint. */
    private static boolean isRefreshable(StoredToken token) {
        String refreshToken = token.refreshToken();
        return refreshToken != null && !refreshToken.isBlank() && token.constraintBinding() == null;
    }

    /**
     * Runs the engine's refresh and, on a refusal, ends the session when the refusal removed its tokens or
     * records a back-off when it kept them, then rethrows the refusal unchanged.
     */
    private Optional<StoredToken> refresh(String sessionId) {
        try {
            return binding.refreshTokens(sessionId, metadata, refreshFlow, revocationClient,
                    idTokenValidationBridge, clientAuthentication);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException refusal) {
            // Deliberate broad catch: the engine refuses with several unchecked types, and every one of them
            // owes the same observation of the token store before it is rethrown unchanged.
            if (binding.heldTokens(sessionId).isEmpty()) {
                endSession(sessionId);
            } else {
                recordBackOff(sessionId);
            }
            throw refusal;
        }
    }

    /**
     * Writes the record a new ID token carries through {@code persist}; leaves the record as it is when the
     * refresh carried no new ID token.
     */
    private SessionRefreshOutcome writeRecord(ResolvedSession basis, String sessionId, StoredToken before,
            StoredToken after) {
        String newIdToken = after.idToken();
        if (newIdToken == null || newIdToken.equals(before.idToken())) {
            return SessionRefreshOutcome.REFRESHED;
        }
        SessionRecord replacement;
        try {
            replacement = rebuild(basis.sessionRecord(),
                    idTokenValidationBridge.validateRefreshedIdToken(newIdToken));
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException unreadable) {
            // Deliberate broad catch: the engine accepted the ID token, so a failure to read its claims is
            // not a refusal the engine has disposed of; the session cannot be kept on claims nobody read.
            endSession(sessionId);
            throw unreadable;
        }
        if (replacement.equals(basis.sessionRecord())) {
            return SessionRefreshOutcome.REFRESHED;
        }
        return switch (binding.persist(basis, replacement)) {
            case WRITTEN, SUPERSEDED -> SessionRefreshOutcome.REFRESHED;
            case GONE -> SessionRefreshOutcome.GONE;
        };
    }

    /**
     * Rebuilds the record from a refreshed ID token: {@code groups} from the token, {@code sid},
     * {@code acr}, {@code amr} and {@code auth_time} from the token when present, {@code iss} and {@code sub}
     * kept.
     *
     * @throws IllegalStateException if a claim the token carries cannot be read
     */
    static SessionRecord rebuild(SessionRecord current, IdTokenContent idToken) {
        Map<String, ClaimValue> claims = idToken.getClaims();
        return SessionRecord.builder()
                .iss(current.iss())
                .sub(current.sub())
                .sid(stringClaim(claims, CLAIM_SID).orElse(current.sid()))
                .acr(stringClaim(claims, CLAIM_ACR).orElse(current.acr()))
                .amr(listClaim(claims, CLAIM_AMR).orElse(current.amr()))
                .authTime(instantClaim(claims, CLAIM_AUTH_TIME).orElse(current.authTime()))
                .groups(List.copyOf(idToken.getGroups()))
                .build();
    }

    private static Optional<String> stringClaim(Map<String, ClaimValue> claims, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        String value = claim.getOriginalString();
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("refreshed ID token carries an empty '" + name + "' claim");
        }
        return Optional.of(value);
    }

    private static Optional<List<String>> listClaim(Map<String, ClaimValue> claims, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        if (claim.getType() == ClaimValueType.STRING_LIST) {
            return Optional.of(List.copyOf(claim.getAsList()));
        }
        return stringClaim(claims, name).map(List::of);
    }

    private static Optional<Instant> instantClaim(Map<String, ClaimValue> claims, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        OffsetDateTime dateTime = claim.getDateTime();
        if (dateTime != null) {
            return Optional.of(dateTime.toInstant());
        }
        String raw = stringClaim(claims, name).orElseThrow();
        try {
            return Optional.of(Instant.ofEpochSecond(Long.parseLong(raw.strip())));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("refreshed ID token carries a non-numeric '" + name + "' claim", e);
        }
    }

    /** Ends the session with cause {@code REFRESH} and logs it, when this call ended it. */
    private void endSession(String sessionId) {
        clearBackOff(sessionId);
        if (binding.endAfterRefresh(sessionId)) {
            LOGGER.info(SessionLogMessages.INFO.SESSION_ENDED_BY_REFRESH, SessionLogMessages.mask(sessionId));
        }
    }

    private synchronized boolean isBackingOff(String sessionId) {
        Instant until = backOffUntil.get(sessionId);
        if (until == null) {
            return false;
        }
        if (binding.clock().instant().isBefore(until)) {
            return true;
        }
        backOffUntil.remove(sessionId);
        return false;
    }

    /**
     * Records a back-off for the session. At the cap, entries whose back-off has passed are dropped first; a
     * refusal that still finds the map full is not recorded.
     */
    private synchronized void recordBackOff(String sessionId) {
        Instant now = binding.clock().instant();
        if (backOffUntil.size() >= MAX_BACK_OFF_ENTRIES && !backOffUntil.containsKey(sessionId)) {
            backOffUntil.values().removeIf(until -> !now.isBefore(until));
            if (backOffUntil.size() >= MAX_BACK_OFF_ENTRIES) {
                return;
            }
        }
        backOffUntil.put(sessionId, now.plus(BACK_OFF));
    }

    private synchronized void clearBackOff(String sessionId) {
        backOffUntil.remove(sessionId);
    }

    /** The number of back-off entries held; for tests of the bound. */
    synchronized int backOffEntries() {
        return backOffUntil.size();
    }
}
