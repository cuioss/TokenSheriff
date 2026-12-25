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
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Refreshes a session's tokens near their expiry through the client engine ({@code SESSION-5}).
 * <p>
 * <strong>The engine decides.</strong> {@link #refreshIfDue} calls {@link TokenLifecycleManager#refreshBearer}
 * on the binding's own manager, keyed by the session's internal id, which never leaves the binding. The
 * engine's single-flight collapses concurrent refreshes of one session onto one token request, and its
 * {@code RefreshDisposition} table decides what a refused refresh owes the session's tokens — this class
 * classifies no refusal and revokes nothing of its own. It observes the engine's decision through the token
 * store instead, under the session's lock, which every token write of a new grant takes: when the token store
 * still holds no entry for the session, the session is ended with cause {@link SessionEndCause#REFRESH} and
 * {@code TokenSheriffSession-3} is logged; when it holds one — the refusal kept the tokens, or a grant was
 * stored since — or cannot be read, whose failure is then attached to the refusal as suppressed, the session
 * is kept and a back-off is recorded. Either way the refusal itself is rethrown.
 * <p>
 * <strong>A handle a re-issue retired.</strong> A request can carry the handle a step-up has just replaced:
 * the browser sent it before it received the new cookie. Such a handle resolves no session, yet its session
 * lives. Wherever this class finds that the handle resolves nothing — when it looks the session up, when it
 * reads the tokens through the handle check, and when the engine returned no bundle — it asks the binding
 * whether one of the last five re-issues of a live session retired the handle, and answers
 * {@link SessionRefreshOutcome#HANDLE_RETIRED} then and {@link SessionRefreshOutcome#GONE} otherwise. A caller
 * that clears the session cookie on {@code GONE} therefore does not clear the cookie the step-up has set.
 * <p>
 * <strong>What is not refreshed.</strong> A session whose {@code iss} is not the issuer of the provider
 * metadata, a session whose access token is not inside the engine's proactive-refresh window, a session whose
 * last refusal is younger than {@value #BACK_OFF_SECONDS} seconds, and a session without a refresh token are
 * left alone. So is a grant that a step-up installed after the coordinator read the session's bundle: the engine
 * is told which refresh token was read, presents no other, and the call is answered as one whose handle a
 * re-issue retired. A call that finds a refresh of the session in flight joins it before that comparison and is
 * answered with the result of that refresh, whichever grant it read. A sender-constrained (DPoP) bundle is not
 * refreshed either, and no token request is sent for it: the coordinator reports one it reads as
 * {@link SessionRefreshOutcome#NOT_REFRESHABLE}, and {@code refreshBearer} declines one on the very read whose
 * refresh token it would present, so a DPoP bundle stored after the coordinator's read is declined too. The
 * {@code applyRefresh} route a DPoP refresh would take is a second single-flight and disposition path this
 * class does not open.
 * <p>
 * <strong>The record follows a new ID token.</strong> The engine returns the refreshed bundle or, when a
 * newer grant was stored while the exchange was in flight, that grant's bundle, whose ID token this refresh
 * did not carry. When the returned bundle carries an ID token other than the one held before, its claims are
 * read through
 * {@link IdTokenValidationBridge#validateRefreshedIdToken} and the session's record is rebuilt: the
 * {@code groups} come from the token, an absent claim meaning none; {@code sid}, {@code acr}, {@code amr} and
 * {@code auth_time} come from the token when it carries them and are kept otherwise; {@code iss} and
 * {@code sub} are kept, because they are fixed for the session's life. The record is written in one step
 * with the read of the one the session holds, under the session's lock and only while the token store still holds that ID token, so the handle is kept, a session that ended while the refresh
 * was in flight is not brought back, and the claims of a token the session no longer holds are not written.
 * When another write replaced the record since the session was resolved, the token's {@code groups}, and its
 * {@code sid} when it carries one, are applied to the record that write left — its {@code iss}, {@code sub},
 * {@code acr}, {@code amr} and {@code auth_time} kept — on the same terms, so a group the provider has removed
 * does not stay, however many writes there were. In a signed ID token, a {@code sid} or {@code acr} that is not a JSON
 * string, and an {@code amr} that is neither a JSON string, read as a one-element list, nor an array of
 * strings, cannot be read; their JSON type is read from the body of the already validated token, because the
 * validation pipeline keeps an unmapped claim as the text of its value. That body is read under limits the
 * token cannot reach, so a token validated under larger configured parser limits is not refused for its
 * size. The body of an encrypted ID token
 * (JWE) is not readable here, so its claims are taken as the pipeline mapped them and their JSON type is not
 * checked. When the claims cannot be read, or the token lacks {@code iss} or
 * {@code sub} or names another issuer or subject than the session (OIDC Core 1.0, section 12.2), nothing is
 * written and the failure is rethrown, naming no claim value. The session is then ended with cause
 * {@link SessionEndCause#REFRESH} if, under its lock, its handle generation is still the one it was resolved
 * under and its token store still holds that ID token or cannot be read; a token store that cannot be read
 * attaches its failure to the rethrown one as suppressed. A session re-issued since, or holding another ID
 * token, is kept. Without a new ID token, and when the record to write equals the one held, nothing is
 * written, but for claims an earlier write missed.
 * <p>
 * <strong>A record write that failed.</strong> When the token store cannot be read before the write, the
 * failure reaches the caller while the refreshed bundle stays stored. The claims are kept with a SHA-256
 * fingerprint of the ID token, not the token itself, and the next refresh that returns the same ID token
 * writes them without validating that token again: all of them while the record is the one they were read
 * for, otherwise {@code sid} and {@code groups}. A session keeps the claims of its last
 * {@value #MAX_UNWRITTEN_PER_SESSION} ID tokens whose write failed, so the failure of an older ID token that
 * finishes last does not replace the claims of a newer one. At most {@value #MAX_BACK_OFF_ENTRIES} sessions
 * are kept, the oldest dropped first; a session ended on another path keeps its entries until then.
 * <p>
 * <strong>What the session lock does not order.</strong> The engine writes a refreshed bundle, and clears a
 * session's tokens after a refused refresh, without the session lock. A token write or clear of another
 * refresh of the same session can therefore land between the check of the held ID token and the record
 * write or the end that follows it: the record then holds this refresh's claims until that refresh writes
 * its own, and a session ended after unreadable claims may have held that refresh's tokens. A login that
 * re-issues the handle or replaces the record before it stores its tokens leaves this refresh's ID token held
 * in between, so this refresh's {@code sid} and {@code groups} can be written onto that login's record.
 * <p>
 * <strong>Bounded back-off.</strong> The back-off map is keyed by the internal session id and holds at most
 * {@value #MAX_BACK_OFF_ENTRIES} entries. At the cap, entries whose back-off has passed are dropped first; a
 * refusal that still finds the map full is not recorded, so the next call may refresh again. A successful
 * refresh and a refresh the engine answers with no bundle drop the entry of the grant they presented, and a
 * refused refresh after which the token store holds no entry for the session drops the session's entry. A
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

    /** The most back-off entries, and the most sessions with claims owed to their record, held at once. */
    static final int MAX_BACK_OFF_ENTRIES = 10_000;

    /** The most ID tokens whose claims one session keeps for a retry; the oldest is dropped first. */
    static final int MAX_UNWRITTEN_PER_SESSION = 2;

    private static final Duration BACK_OFF = Duration.ofSeconds(BACK_OFF_SECONDS);

    private final ServerSessionBinding binding;
    private final ProviderMetadata metadata;
    private final RefreshFlow refreshFlow;
    private final RevocationClient revocationClient;
    private final IdTokenValidationBridge idTokenValidationBridge;
    private final ClientAuthentication clientAuthentication;

    /** The instant until which each session is backing off, keyed by internal id; guarded by {@code this}. */
    private final Map<String, BackOff> backOffUntil = new HashMap<>();

    /**
     * The claims whose record write failed, per internal id, sessions oldest first and each session's entries
     * oldest first; guarded by {@code this}.
     */
    private final Map<String, List<UnwrittenClaims>> unwritten = new LinkedHashMap<>();

    /**
     * @param binding                 the binding whose sessions are refreshed, on its own token lifecycle
     *                                manager and clock; never {@code null}
     * @param metadata                the resolved provider metadata, never {@code null}; only sessions whose
     *                                {@code iss} equals its issuer are refreshed
     * @param refreshFlow            the refresh-token exchange, never {@code null}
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
     * @throws RuntimeException the refusal of the refresh itself, after the session was ended (its token
     *                          store held no entry for it) or a back-off was recorded (an entry is held, or the
     *                          token store could not be read, whose failure the refusal carries as
     *                          suppressed); or the failure to read the claims of the refreshed ID token, or its
     *                          refusal for naming another issuer or subject than the session, after the session
     *                          was ended or kept as the class documentation states; or the failure of the token
     *                          store when it cannot be read before any token request is sent, while the held
     *                          tokens and the refresh window are looked up, after which the session is kept and
     *                          no back-off is recorded; or the failure of the token store when it cannot be read
     *                          before a record write, after which nothing is written, the refreshed tokens stay
     *                          stored and the claims are kept for the next refresh
     */
    public SessionRefreshOutcome refreshIfDue(SessionHandle handle) {
        Objects.requireNonNull(handle, "handle must not be null");
        Optional<ResolvedSession> resolved = binding.resolve(handle);
        if (resolved.isEmpty()) {
            return withoutSession(handle);
        }
        ResolvedSession basis = resolved.get();
        // A binding may hold sessions of several providers: a refresh token goes only to the one that
        // issued the session, and to none when the metadata names no issuer
        if (metadata.getIssuer().filter(basis.sessionRecord().iss()::equals).isEmpty()) {
            return SessionRefreshOutcome.NOT_REFRESHABLE;
        }
        Optional<String> internalSessionId = binding.internalSessionIdOf(basis);
        if (internalSessionId.isEmpty()) {
            return SessionRefreshOutcome.GONE;
        }
        String sessionId = internalSessionId.get();
        // Read through the handle check: a request whose handle a step-up has retired by the instant of this
        // read starts no refresh. The engine is told which grant was read here: one that a step-up installs
        // between this read and the engine's own is left alone, and the call ends without a token request.
        Optional<StoredToken> held = binding.tokens(basis);
        if (held.isEmpty()) {
            return withoutBundle(handle);
        }
        if (!isRefreshable(held.get())) {
            return SessionRefreshOutcome.NOT_REFRESHABLE;
        }
        if (!binding.refreshDue(sessionId)) {
            return SessionRefreshOutcome.NOT_DUE;
        }
        if (isBackingOff(sessionId, held.get())) {
            return SessionRefreshOutcome.BACKING_OFF;
        }
        Optional<StoredToken> refreshed = refresh(sessionId, held.get());
        if (refreshed.isEmpty()) {
            // The engine found no refreshable bundle, before its exchange or when it came to write the result.
            // Every end of the session causes that, but so does another grant stored, or a token store that
            // dropped its entry, since the read above: only a handle that no longer resolves, and that no
            // re-issue of a live session retired, makes the session gone.
            clearBackOffOf(sessionId, held.get());
            return withoutBundle(handle);
        }
        clearBackOffOf(sessionId, held.get());
        return writeRecord(basis, sessionId, held.get(), refreshed.get());
    }

    /**
     * The outcome of a call that found no bundle to refresh, or got none back: the session is not refreshable
     * while the handle still names it, and otherwise what {@link #withoutSession} finds.
     */
    private SessionRefreshOutcome withoutBundle(SessionHandle handle) {
        return binding.resolve(handle).isPresent() ? SessionRefreshOutcome.NOT_REFRESHABLE
                : withoutSession(handle);
    }

    /**
     * The outcome for a handle that resolves no session: {@link SessionRefreshOutcome#HANDLE_RETIRED} when the
     * last re-issues of a live session retired it — the session lives under a newer handle, so the caller must
     * not clear the cookie — and {@link SessionRefreshOutcome#GONE} otherwise.
     */
    private SessionRefreshOutcome withoutSession(SessionHandle handle) {
        return binding.retiredByReissue(handle) ? SessionRefreshOutcome.HANDLE_RETIRED
                : SessionRefreshOutcome.GONE;
    }

    /** A bundle the engine's {@code refreshBearer} refreshes: a refresh token, and no sender-constraint. */
    private static boolean isRefreshable(StoredToken token) {
        String refreshToken = token.refreshToken();
        return refreshToken != null && !refreshToken.isBlank() && token.constraintBinding() == null;
    }

    /**
     * Runs the engine's refresh and, on a refusal, ends the session when its token store still holds no entry
     * for it, or records a back-off when it holds one or cannot be read, then rethrows the refusal. The
     * back-off is recorded against the bundle this call read as {@code held}.
     */
    private Optional<StoredToken> refresh(String sessionId, StoredToken held) {
        try {
            return binding.refreshTokens(sessionId, metadata, refreshFlow, revocationClient,
                    idTokenValidationBridge, clientAuthentication, refreshTokenOf(held));
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException refusal) {
            // Deliberate broad catch, the open-SPI form: the engine's refresh runs consumer code that declares
            // no throws — the TokenStore, and the RefreshFlow and IdTokenValidationBridge, both public
            // non-final classes a consumer may subclass — so the set of unchecked refusals is open, and each
            // one owes the same observation of the token store. Nothing is swallowed: the refusal is rethrown.
            switch (binding.endIfTokensRemoved(sessionId, refusal)) {
                case ENDED -> {
                    clearBackOff(sessionId);
                    logEnded(sessionId);
                }
                case ALREADY_ENDED -> clearBackOff(sessionId);
                case KEPT -> recordBackOff(sessionId, held);
            }
            throw refusal;
        }
    }

    /**
     * Writes the claims of the ID token of the bundle the engine returned into the session's record. That
     * bundle is the refreshed one, or the bundle of a newer grant stored while the exchange was in flight.
     * Writes nothing when the bundle carries no ID token, or the one held before and no earlier write
     * missed its claims. The record is rebuilt from the basis; when another write replaced the
     * record since, {@code sid} and {@code groups} are applied to the record it left.
     * The write is made only while the token store still holds this ID token.
     */
    private SessionRefreshOutcome writeRecord(ResolvedSession basis, String sessionId, StoredToken before,
            StoredToken after) {
        String newIdToken = after.idToken();
        if (newIdToken == null) {
            return SessionRefreshOutcome.REFRESHED;
        }
        SessionRecord held = basis.sessionRecord();
        if (newIdToken.equals(before.idToken())) {
            // Claims an earlier write missed are written now; the ID token may have expired since, so it
            // is not validated again
            Optional<UnwrittenClaims> missed = unwrittenClaims(sessionId, fingerprint(newIdToken));
            if (missed.isEmpty()) {
                return SessionRefreshOutcome.REFRESHED;
            }
            return writeClaims(sessionId, newIdToken, missed.get(), before.idToken());
        }
        RefreshedClaims claims;
        try {
            claims = RefreshedClaims.read(basis.sessionRecord(),
                    idTokenValidationBridge.validateRefreshedIdToken(newIdToken));
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException unreadable) {
            // Deliberate broad catch, the open-SPI form: validateRefreshedIdToken is public on the non-final
            // IdTokenValidationBridge and declares no throws, so a consumer's subclass can fail with any
            // unchecked exception, beside the IllegalStateException of the claim rules. None of them is a
            // refusal the engine has disposed of: the ID token is the one the engine validated for this
            // exchange, or that of a newer grant the engine returned instead, which this refresh did not
            // carry. The session cannot be kept on claims nobody read or on claims of somebody else, unless
            // it no longer holds that token or was re-issued meanwhile. Nothing is swallowed: the failure is
            // rethrown.
            if (binding.endIfClaimsUnchanged(sessionId, basis, newIdToken, unreadable)) {
                logEnded(sessionId);
            }
            throw unreadable;
        }
        return writeClaims(sessionId, newIdToken, new UnwrittenClaims(fingerprint(newIdToken), held, claims),
                before.idToken());
    }

    /**
     * Writes the claims into the session's record and, when the write fails, keeps them for the
     * next refresh that returns the same ID token.
     */
    private SessionRefreshOutcome writeClaims(String sessionId, String idToken, UnwrittenClaims pending,
            @Nullable String previousIdToken) {
        boolean completed = false;
        try {
            SessionRefreshOutcome outcome =
                    switch (binding.writeRefreshedRecord(sessionId, pending.basis(), pending::onto, idToken)) {
                        case WRITTEN, NOT_HELD -> SessionRefreshOutcome.REFRESHED;
                        case GONE -> SessionRefreshOutcome.GONE;
                    };
            completed = true;
            return outcome;
        } finally {
            if (completed) {
                dropUnwritten(sessionId, pending.idTokenFingerprint(), previousIdToken);
            } else {
                keepUnwritten(sessionId, pending);
            }
        }
    }

    /**
     * Claims still owed to a record, the fingerprint of the ID token they were read from, and the record they
     * were for.
     */
    private record UnwrittenClaims(String idTokenFingerprint, SessionRecord basis, RefreshedClaims claims) {

        /**
         * All claims while the record is still the one they were read for. On the record another write left,
         * {@code sid} and {@code groups} only: that write may state a newer authentication.
         */
        SessionRecord onto(SessionRecord current) {
            return current.equals(basis) ? claims.onto(current) : claims.sidAndGroupsOnto(current);
        }
    }

    /** Logs {@code TokenSheriffSession-3} for a session this coordinator ended. */
    private static void logEnded(String sessionId) {
        LOGGER.info(SessionLogMessages.INFO.SESSION_ENDED_BY_REFRESH, SessionLogMessages.mask(sessionId));
    }

    /** The SHA-256 of an ID token, so claims owed to a record are matched without keeping the token. */
    private static String fingerprint(String idToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(idToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private synchronized Optional<UnwrittenClaims> unwrittenClaims(String sessionId, String idTokenFingerprint) {
        return unwritten.getOrDefault(sessionId, List.of()).stream()
                .filter(entry -> entry.idTokenFingerprint().equals(idTokenFingerprint))
                .findFirst();
    }

    /**
     * Keeps {@code pending} beside the entries the session already holds, or only the entry already held for
     * the same ID token, which names the earlier record. A session holds at most
     * {@value #MAX_UNWRITTEN_PER_SESSION} entries, the oldest dropped first, so the failure of an older ID
     * token that finishes after a newer one's does not take the newer one's claims; a retry finds the entry
     * of the ID token the bundle holds. A full map drops its oldest session, so a failure is never left
     * without a retry in favour of an older one.
     */
    private synchronized void keepUnwritten(String sessionId, UnwrittenClaims pending) {
        if (unwrittenClaims(sessionId, pending.idTokenFingerprint()).isPresent()) {
            return;
        }
        List<UnwrittenClaims> held = unwritten.remove(sessionId);
        List<UnwrittenClaims> kept = held == null ? new ArrayList<>() : new ArrayList<>(held);
        if (kept.size() >= MAX_UNWRITTEN_PER_SESSION) {
            kept.removeFirst();
        }
        kept.add(pending);
        if (unwritten.size() >= MAX_BACK_OFF_ENTRIES) {
            unwritten.remove(unwritten.keySet().iterator().next());
        }
        unwritten.put(sessionId, kept);
    }

    /** Drops what a completed write settles: claims of the written ID token or of the one it replaced. */
    private synchronized void dropUnwritten(String sessionId, String writtenFingerprint,
            @Nullable String previousIdToken) {
        List<UnwrittenClaims> held = unwritten.get(sessionId);
        if (held == null) {
            return;
        }
        String previousFingerprint = previousIdToken == null ? null : fingerprint(previousIdToken);
        List<UnwrittenClaims> remaining = held.stream()
                .filter(entry -> !entry.idTokenFingerprint().equals(writtenFingerprint)
                        && !entry.idTokenFingerprint().equals(previousFingerprint))
                .toList();
        if (remaining.isEmpty()) {
            unwritten.remove(sessionId);
        } else if (remaining.size() != held.size()) {
            unwritten.put(sessionId, new ArrayList<>(remaining));
        }
    }

    /**
     * A refusal holds back the grant that was refused, not the session: a back-off recorded for another refresh
     * token than the one {@code held} carries does not hold {@code held} back. That entry stays until its
     * interval has passed: a call made with a bundle read before a step-up must not drop the entry of the
     * grant that step-up installed.
     * <p>
     * The engine presents the bundle this coordinator read or none, so an entry names the grant that was
     * refused. The one exception is a caller that joined a refresh another caller leads: it records the
     * refusal against the grant it read itself, which waits one interval without having been refused.
     */
    private synchronized boolean isBackingOff(String sessionId, StoredToken held) {
        BackOff backOff = backOffUntil.get(sessionId);
        if (backOff == null) {
            return false;
        }
        if (!binding.clock().instant().isBefore(backOff.until())) {
            backOffUntil.remove(sessionId);
            return false;
        }
        return backOff.refreshTokenFingerprint().equals(refreshTokenFingerprint(held));
    }

    /**
     * Records a back-off for the session. At the cap, entries whose back-off has passed are dropped first; a
     * refusal that still finds the map full is not recorded.
     */
    private synchronized void recordBackOff(String sessionId, StoredToken refused) {
        Instant now = binding.clock().instant();
        if (backOffUntil.size() >= MAX_BACK_OFF_ENTRIES && !backOffUntil.containsKey(sessionId)) {
            backOffUntil.values().removeIf(backOff -> !now.isBefore(backOff.until()));
            if (backOffUntil.size() >= MAX_BACK_OFF_ENTRIES) {
                return;
            }
        }
        backOffUntil.put(sessionId, new BackOff(now.plus(BACK_OFF), refreshTokenFingerprint(refused)));
    }

    /** The fingerprint of a refreshable bundle's refresh token; the token itself is not kept. */
    private static String refreshTokenFingerprint(StoredToken token) {
        return fingerprint(refreshTokenOf(token));
    }

    private static String refreshTokenOf(StoredToken refreshable) {
        return Objects.requireNonNull(refreshable.refreshToken(), "a refreshable bundle carries a refresh token");
    }

    /** Until when a session's refresh is held back, and the fingerprint of the refresh token that was refused. */
    private record BackOff(Instant until, String refreshTokenFingerprint) {
    }

    /** Drops the back-off of a session that has ended, whichever grant it holds back. */
    private synchronized void clearBackOff(String sessionId) {
        backOffUntil.remove(sessionId);
    }

    /** Drops the back-off recorded for the grant of {@code held}; one recorded for another grant stays. */
    private synchronized void clearBackOffOf(String sessionId, StoredToken held) {
        BackOff backOff = backOffUntil.get(sessionId);
        if (backOff != null && backOff.refreshTokenFingerprint().equals(refreshTokenFingerprint(held))) {
            backOffUntil.remove(sessionId);
        }
    }

    /** The number of back-off entries held; for tests of the bound. */
    synchronized int backOffEntries() {
        return backOffUntil.size();
    }
}
