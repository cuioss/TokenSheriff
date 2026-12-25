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
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.AuthorizationRequestOptions;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.ParClient;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.StepUpCompletion.ReplacedGrant;
import de.cuioss.sheriff.token.session.internal.StepUpTransactionStore;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Step-up into the same session ({@code SESSION-8}): a stronger or fresher authentication of the session's
 * own user is merged into the live session, and the action that needed it is handed back to the consumer.
 * <p>
 * <strong>Two calls.</strong> {@link #begin} is called when the consumer finds that an action needs an
 * authentication the session may not have — it supplies the challenge ({@code acr_values} and
 * {@code max_age}, RFC 9470) and the action as opaque text. {@link #complete} is called when the browser
 * returns from the identity provider.
 * <p>
 * <strong>Already satisfied first.</strong> {@link #begin} checks the session's stored {@code acr} and
 * {@code auth_time} against the challenge through the client engine's
 * {@link StepUpResultVerifier#verifyStoredSession}, with its fail-closed rules. A session that satisfies
 * the challenge owes no redirect: the action comes back at once. Otherwise the client engine starts the
 * authorization request through the {@link Initiation} — front-channel or pushed (PAR), whichever the login
 * uses — and the transaction is stored until the callback.
 * <p>
 * <strong>The transaction.</strong> It holds the engine's {@link FlowContext}, the challenge, the pending
 * action and the instant the step-up was started at. It is single-use, lives for the {@link SessionStepUpLimits#getLifetime() configured lifetime},
 * like a pending login, and is bound to the session that started it: {@link #complete} hands it out only to
 * a request whose cookie resolves to that very session, so the session cookie is the browser binding and
 * no further cookie is needed. A callback under another session takes nothing and leaves the transaction in
 * place. The transactions are bounded in total and per end-user: a user at the bound loses the oldest
 * transaction of their own sessions, so logging in again and again fills nothing, and a start the total
 * bound refuses is refused before the authorization request is built or pushed.
 * <p>
 * <strong>The pending action is opaque.</strong> It is stored and returned unchanged, bounded in length,
 * never parsed, never logged. It comes back with the verified values, and the consumer re-checks it itself.
 * <p>
 * <strong>Merge, never create.</strong> {@link #complete} lets the consumer redeem the code through the
 * {@link Exchange}, then checks that the returned ID token carries the {@code nonce} of this transaction's
 * authorization request — the engine's code exchange has checked it already; the module checks it again so
 * that a token of another flow is never merged, whatever the exchange did — and verifies it through
 * {@link StepUpResultVerifier#verify(StepUpChallenge, IdTokenContent, String, String, Instant)}: it must
 * name the session's own {@code iss} and {@code sub} and satisfy the challenge. A result for another user or
 * issuer, or one that does not meet the challenge, is refused with the engine's exception and nothing is
 * written.
 * The exception is the record of a refused step-up: the module logs none, and the consumer that answers the
 * callback records it.
 * A verified result is written through {@link SessionCookieBinding#reissue}: the session keeps its identity,
 * takes the {@code acr}, {@code amr} and {@code auth_time} of the new authentication as the new ID token
 * states them — one it omits is cleared, not kept from the earlier login — with its {@code groups}, and its
 * {@code sid} when it carries one, takes the tokens of the step-up's grant, and gets a new cookie; the
 * previous cookie names no session from then on.
 * <p>
 * <strong>What {@code max_age} measures.</strong> {@link #begin} measures the age of the authentication the
 * session holds, at the instant of the verifier's clock. {@link #complete} measures a {@code max_age} above
 * {@code 0} as the age of the new authentication at the completion. A {@code max_age} of {@code 0} asks for
 * a new authentication, which is always some seconds old by the time the callback arrives: it is satisfied
 * when the {@code auth_time} of the new ID token is not older than the instant {@link #begin} started the
 * step-up at, read from this class's clock before the authorization request is built and kept in the
 * transaction, less the verifier's clock-skew allowance.
 * <p>
 * <strong>A logout during the step-up wins.</strong> The write is a compare-and-set that never creates a
 * session. A session that ended — before the return, or while the code was redeemed — is not brought back:
 * the outcome says so and nothing is written. When another write replaced the record meanwhile — a refresh,
 * for one — the step-up is applied to the record that write left, at most {@value #WRITE_ATTEMPTS} writes
 * in all.
 * <p>
 * <strong>Of two step-ups of one session, the one that completes last states its authentication.</strong>
 * A transaction is bound to the session, not to the cookie that started it. A callback that arrives under
 * the cookie another completion answered is therefore completed as well, and the session takes the
 * {@code acr}, {@code amr}, {@code auth_time} and tokens of that grant, also when its authentication is the
 * older of the two. Each completion is verified against its own challenge and releases its own pending
 * action only; the record always states the ID token the session holds, so a later action whose challenge
 * that record does not satisfy owes another step-up.
 * <p>
 * <strong>{@code amr} is not checked.</strong> A challenge names {@code acr_values} and {@code max_age}
 * only, and the engine's verifier checks {@code acr} and {@code auth_time}. The session takes the new
 * {@code amr}, and {@link VerifiedStepUp#amr()} reports it; a consumer whose policy names an authentication
 * method checks it on that result.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
public final class SessionStepUp {

    private static final CuiLogger LOGGER = new CuiLogger(SessionStepUp.class);

    /**
     * The most writes one completion attempts: the first on the session as the callback's request resolved
     * it, then one on the record of each write that superseded the last attempt.
     */
    static final int WRITE_ATTEMPTS = 3;

    private static final String NONCE_CLAIM = "nonce";

    private static final String SID_CLAIM = "sid";

    private final SessionCookieBinding sessionCookieBinding;
    private final String issuer;
    private final Initiation initiation;
    private final StepUpResultVerifier stepUpResultVerifier;
    private final SessionStepUpLimits limits;
    private final Clock clock;
    private final StepUpTransactionStore<Transaction> transactions;

    /**
     * Creates a step-up with the engine's default verifier — the system clock, no clock skew — the default
     * limits and the UTC system clock.
     *
     * @param sessionCookieBinding the binding whose sessions are stepped up, never {@code null}
     * @param issuer               the issuer the step-up is driven at, never {@code null}; only sessions of
     *                             this issuer are stepped up
     * @param initiation           how the client engine starts the authorization request, never {@code null}
     */
    public SessionStepUp(SessionCookieBinding sessionCookieBinding, String issuer, Initiation initiation) {
        this(sessionCookieBinding, issuer, initiation, new StepUpResultVerifier(), SessionStepUpLimits.defaults(),
                Clock.systemUTC());
    }

    /**
     * Creates a step-up.
     *
     * @param sessionCookieBinding the binding whose sessions are stepped up, never {@code null}
     * @param issuer               the issuer the step-up is driven at, never {@code null}; only sessions of
     *                             this issuer are stepped up, so a user is never sent to another provider
     *                             than the one that authenticated the session
     * @param initiation           how the client engine starts the authorization request, never {@code null}
     * @param stepUpResultVerifier the engine's verifier for the stored-session check and for the result,
     *                             never {@code null}
     * @param limits               the limits of the step-up transactions, never {@code null}
     * @param clock                the clock a transaction's lifetime is evaluated against and the start of
     *                             a step-up is read from, never {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    public SessionStepUp(SessionCookieBinding sessionCookieBinding, String issuer, Initiation initiation,
            StepUpResultVerifier stepUpResultVerifier, SessionStepUpLimits limits, Clock clock) {
        this.sessionCookieBinding = Objects.requireNonNull(sessionCookieBinding,
                "sessionCookieBinding must not be null");
        this.issuer = Objects.requireNonNull(issuer, "issuer must not be null");
        this.initiation = Objects.requireNonNull(initiation, "initiation must not be null");
        this.stepUpResultVerifier = Objects.requireNonNull(stepUpResultVerifier,
                "stepUpResultVerifier must not be null");
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.transactions = new StepUpTransactionStore<>(limits.getLifetime(), limits.getMaxTransactions(),
                limits.getMaxTransactionsPerSubject());
    }

    /**
     * Begins a step-up for the session a request carries.
     *
     * @param cookieHeader  the raw request {@code Cookie} header, may be absent
     * @param challenge     the authentication the action needs, never {@code null}; it names
     *                      {@code acr_values}, {@code max_age} or both
     * @param pendingAction the action that needs it, as opaque text the consumer can re-check on return,
     *                      never {@code null}; at most
     *                      {@link SessionStepUpLimits#getMaxPendingActionLength()} {@code char} units
     * @return what was found; see {@link StepUpStart.Kind}
     * @throws NullPointerException     if {@code challenge} or {@code pendingAction} is {@code null}
     * @throws IllegalArgumentException if {@code pendingAction} is longer than the limit; the message names
     *                                  both lengths and nothing of the action. Also if {@code challenge}
     *                                  constrains nothing — every session would satisfy it — or cannot be
     *                                  evaluated: blank {@code acr_values} or a negative {@code max_age}
     * @throws de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException
     *                                  if the total bound of step-up transactions is reached; every
     *                                  transaction already stored is kept, and the {@link Initiation} is
     *                                  not called
     * @throws IllegalStateException    if the {@link Initiation} answers a {@code state} a started step-up
     *                                  already holds; that step-up is kept
     * @throws RuntimeException         whatever the {@link Initiation} throws — a refused pushed
     *                                  authorization request, for one; nothing is stored then
     */
    public StepUpStart begin(@Nullable String cookieHeader, StepUpChallenge challenge, String pendingAction) {
        Objects.requireNonNull(challenge, "challenge must not be null");
        Objects.requireNonNull(pendingAction, "pendingAction must not be null");
        requireEvaluable(challenge);
        if (pendingAction.length() > limits.getMaxPendingActionLength()) {
            throw new IllegalArgumentException("pendingAction must not be longer than %s char units, but was %s"
                    .formatted(limits.getMaxPendingActionLength(), pendingAction.length()));
        }
        Optional<ResolvedSession> resolved = sessionCookieBinding.resolve(cookieHeader);
        if (resolved.isEmpty()) {
            return StepUpStart.of(StepUpStart.Kind.NO_SESSION);
        }
        ResolvedSession session = resolved.get();
        SessionRecord held = session.sessionRecord();
        if (!issuer.equals(held.iss())) {
            return StepUpStart.of(StepUpStart.Kind.OTHER_ISSUER);
        }
        if (satisfies(held, challenge)) {
            LOGGER.debug("Step-up challenge already satisfied by the session: no redirect owed");
            return StepUpStart.satisfied(VerifiedStepUp.of(pendingAction, held));
        }
        // Only sessions of the configured issuer come this far, so the subject alone names the end-user
        // the per-user bound counts by.
        String owner = held.sub();
        Instant now = clock.instant();
        // The slot is reserved before the request is built: a saturated store pushes nothing to the
        // identity provider, also when several starts arrive at once.
        transactions.reserve(owner, now);
        boolean stored = false;
        try {
            // The request is built, and for a pushed request sent, before anything is stored: a refused
            // push leaves no transaction behind, and its slot is released.
            StepUpHandler.StepUpRequest request = Objects.requireNonNull(initiation.initiate(challenge),
                    "initiation must not return null");
            transactions.put(request.context().state(), owner, session.sessionReference(),
                    new Transaction(request.context(), challenge, pendingAction, now), clock.instant());
            stored = true;
            return StepUpStart.redirect(request.authorizationUrl());
        } finally {
            if (!stored) {
                transactions.release(owner);
            }
        }
    }

    /**
     * Completes a step-up when the browser returns from the identity provider.
     *
     * @param cookieHeader the raw {@code Cookie} header of the returning request, may be absent
     * @param state        the {@code state} the callback carries, may be absent
     * @param exchange     how the consumer redeems the callback's code on the transaction's
     *                     {@link FlowContext}, never {@code null}; called at most once, and only for a
     *                     transaction of the request's own session
     * @return what was found and done; see {@link StepUpCompletion.Kind}
     * @throws NullPointerException    if {@code exchange} is {@code null} or returns {@code null}
     * @throws de.cuioss.sheriff.token.client.flow.StepUpSubjectMismatchException
     *                                 if the returned ID token names another issuer or subject than the
     *                                 session; nothing is written
     * @throws ClientProtocolException if the returned ID token does not carry the {@code nonce} of the
     *                                 transaction's authorization request, does not satisfy the
     *                                 challenge — for a {@code max_age} of {@code 0}, when its
     *                                 {@code auth_time} is older than the start of the step-up — or has a
     *                                 claim that cannot be read into the session's record, with a message
     *                                 that carries no claim value; nothing is written
     * @throws IllegalStateException   if the session was re-issued but clearing or writing its
     *                                 tokens failed, as {@link SessionCookieBinding#reissue} reports it: a
     *                                 failure of this side, never of the returned ID token
     * @throws RuntimeException        whatever {@code exchange} throws — a refused code, a token that does
     *                                 not validate; the transaction is used up all the same, and nothing is
     *                                 written
     */
    public StepUpCompletion complete(@Nullable String cookieHeader, @Nullable String state, Exchange exchange) {
        Objects.requireNonNull(exchange, "exchange must not be null");
        Optional<ResolvedSession> resolved = sessionCookieBinding.resolve(cookieHeader);
        if (resolved.isEmpty()) {
            return StepUpCompletion.of(StepUpCompletion.Kind.NO_SESSION);
        }
        ResolvedSession basis = resolved.get();
        long sessionReference = basis.sessionReference();
        Optional<Transaction> taken = state == null ? Optional.empty()
                : transactions.take(state, sessionReference, clock.instant());
        if (taken.isEmpty()) {
            return StepUpCompletion.of(StepUpCompletion.Kind.UNKNOWN_TRANSACTION);
        }
        Transaction transaction = taken.get();
        Grant grant = Objects.requireNonNull(exchange.exchange(transaction.context()),
                "exchange must not return null");
        SessionRecord held = basis.sessionRecord();
        requireNonceOf(transaction.context(), grant.idToken());
        stepUpResultVerifier.verify(transaction.challenge(), grant.idToken(), held.iss(), held.sub(),
                transaction.startedAt());
        for (int attempt = 1;;attempt++) {
            SessionRecord replacement = rebuilt(basis.sessionRecord(), grant.idToken());
            // A compare-and-set that never creates: a session that ended, a record another write replaced
            // and a cookie another re-issue retired all come back empty, with nothing written.
            Optional<BoundSession> reissued = sessionCookieBinding.reissue(basis, replacement, grant.tokens());
            if (reissued.isPresent()) {
                return StepUpCompletion.completed(VerifiedStepUp.of(transaction.pendingAction(), replacement),
                        reissued.get().setCookieHeaders(),
                        replacedGrant(reissued.get(), basis.sessionRecord(), grant.idToken()));
            }
            Optional<ResolvedSession> current = sessionCookieBinding.resolve(cookieHeader)
                    .filter(found -> found.sessionReference() == sessionReference);
            if (current.isEmpty()) {
                LOGGER.debug("Step-up verified, but its session is gone: nothing written");
                return StepUpCompletion.of(StepUpCompletion.Kind.SESSION_GONE);
            }
            if (attempt == WRITE_ATTEMPTS) {
                return StepUpCompletion.of(StepUpCompletion.Kind.SUPERSEDED);
            }
            basis = current.get();
        }
    }

    /**
     * Refuses a challenge the stored-session check cannot decide. One without a constraint would be
     * satisfied by every session, so an action whose policy entry is missing would pass without any
     * authentication; one with blank {@code acr_values} or a negative {@code max_age} can be satisfied by
     * none, so its step-up could never complete.
     */
    private static void requireEvaluable(StepUpChallenge challenge) {
        String acrValues = challenge.acrValues();
        Integer maxAge = challenge.maxAge();
        if (acrValues == null && maxAge == null) {
            throw new IllegalArgumentException("challenge must name acr_values or max_age");
        }
        if (acrValues != null && acrValues.isBlank()) {
            throw new IllegalArgumentException("challenge acr_values must not be blank");
        }
        if (maxAge != null && maxAge < 0) {
            throw new IllegalArgumentException("challenge max_age must not be negative");
        }
    }

    /**
     * Refuses an ID token that does not carry the {@code nonce} of the transaction's authorization request,
     * compared in constant time.
     */
    private static void requireNonceOf(FlowContext context, IdTokenContent idToken) {
        ClaimValue nonceClaim = idToken.getClaims().get(NONCE_CLAIM);
        String carried = nonceClaim == null ? null : nonceClaim.getOriginalString();
        if (carried == null || !MessageDigest.isEqual(carried.getBytes(StandardCharsets.UTF_8),
                context.nonce().getBytes(StandardCharsets.UTF_8))) {
            throw new ClientProtocolException(
                    "step-up ID token does not carry the nonce of its authorization request");
        }
    }

    /**
     * The grant the re-issue replaced. It belongs to another session at the provider only when the {@code sid} of
     * the new ID token is known and differs from both sources of the replaced one: the record the re-issue
     * replaced, and the ID token of the replaced bundle. The two can disagree, because a refresh stores its tokens
     * before it writes their {@code sid} to the record.
     */
    private static @Nullable ReplacedGrant replacedGrant(BoundSession reissued, SessionRecord replacedRecord,
            IdTokenContent idToken) {
        StoredToken tokens = reissued.replacedTokens();
        if (tokens == null) {
            return null;
        }
        String recordedSid = replacedRecord.sid();
        ClaimValue sidClaim = idToken.getClaims().get(SID_CLAIM);
        String sid = sidClaim == null ? null : sidClaim.getOriginalString();
        boolean another = sid != null && recordedSid != null && !recordedSid.equals(sid)
                && !RefreshedClaims.mayNameSid(tokens.idToken(), sid);
        return new ReplacedGrant(tokens, !another);
    }

    /** The held record with the claims of the new authentication; an unreadable claim is the provider's fault. */
    private static SessionRecord rebuilt(SessionRecord held, IdTokenContent idToken) {
        try {
            return RefreshedClaims.rebuildAfterStepUp(held, idToken);
        } catch (IllegalStateException e) {
            throw new ClientProtocolException(
                    "a claim of the step-up ID token cannot be read into the session's record", e);
        }
    }

    /** Whether the session's stored values satisfy the challenge, by the engine's fail-closed rules. */
    private boolean satisfies(SessionRecord held, StepUpChallenge challenge) {
        try {
            stepUpResultVerifier.verifyStoredSession(challenge, held.acr(), held.authTime());
            return true;
        } catch (ClientProtocolException _) {
            return false;
        }
    }

    /**
     * What a started step-up keeps until its callback; {@code startedAt} is the instant {@link #begin} read
     * before it built the authorization request.
     */
    private record Transaction(FlowContext context, StepUpChallenge challenge, String pendingAction,
    Instant startedAt) {

        @Override
        public String toString() {
            return "Transaction[values redacted]";
        }
    }

    /**
     * How the client engine starts the authorization request of a step-up. The module builds no request
     * itself: both shipped forms call the engine's {@link StepUpHandler}.
     *
     * @since 1.0
     */
    @FunctionalInterface
    public interface Initiation {

        /**
         * Starts the authorization request for a challenge.
         *
         * @param challenge the authentication the step-up asks for, never {@code null}
         * @return the address to redirect the browser to and the engine's flow context, never {@code null}
         */
        StepUpHandler.StepUpRequest initiate(StepUpChallenge challenge);

        /**
         * A front-channel initiation through {@link StepUpHandler#initiate(ClientConfiguration,
         * ProviderMetadata, StepUpChallenge, AuthorizationRequestOptions)}: the authorization address carries
         * the request's parameters.
         * <p>
         * <strong>The response mode must suit the session cookie.</strong> {@code options} go to the engine
         * unchanged, and their default response mode is {@code form_post}: the callback is then a
         * cross-site {@code POST}, with which a browser sends neither a {@code SameSite=Lax} nor a
         * {@code SameSite=Strict} cookie, so {@link SessionStepUp#complete} answers {@code NO_SESSION}. A
         * consumer over {@link ServerSessionCookieBinding} either selects the {@code query} response mode
         * — with a {@code SameSite=Lax} cookie only: its callback is a cross-site top-level navigation, which
         * carries a {@code Lax} cookie and no {@code Strict} one — or answers the callback with a same-origin
         * page that navigates on to the completion, the only way with a {@code Strict} cookie. A callback that arrives
         * without the cookie uses nothing up: the transaction stays until its lifetime passes.
         *
         * @param stepUpHandler the engine's step-up handler, never {@code null}
         * @param configuration the client configuration, never {@code null}
         * @param metadata      the resolved provider metadata, never {@code null}
         * @param options       the per-call options of the authorization request, never {@code null}
         * @return the initiation
         * @throws NullPointerException if an argument is {@code null}
         */
        static Initiation frontChannel(StepUpHandler stepUpHandler, ClientConfiguration configuration,
                ProviderMetadata metadata, AuthorizationRequestOptions options) {
            Objects.requireNonNull(stepUpHandler, "stepUpHandler must not be null");
            Objects.requireNonNull(configuration, "configuration must not be null");
            Objects.requireNonNull(metadata, "metadata must not be null");
            Objects.requireNonNull(options, "options must not be null");
            return challenge -> stepUpHandler.initiate(configuration, metadata, challenge, options);
        }

        /**
         * A pushed initiation (PAR, RFC 9126) through {@link StepUpHandler#initiatePushed}: the parameters
         * go to the authorization server over the authenticated back channel, and the authorization address
         * carries {@code client_id} and {@code request_uri} only. A consumer whose login uses PAR uses this
         * form for its step-up too. There is no fallback to the front channel: a provider without a PAR
         * endpoint is refused by the engine. The response mode of {@code options} must suit the session
         * cookie, as for {@link #frontChannel}.
         *
         * @param stepUpHandler        the engine's step-up handler, never {@code null}
         * @param configuration        the client configuration, never {@code null}
         * @param metadata             the resolved provider metadata, never {@code null}
         * @param parClient            the client the request is pushed with, never {@code null}; the consumer
         *                             creates it once and passes the same one for every step-up, because it
         *                             holds the connections to the provider
         * @param clientAuthentication the client authentication presented at the PAR endpoint, never
         *                             {@code null}
         * @param options              the per-call options of the authorization request, never {@code null}
         * @return the initiation
         * @throws NullPointerException if an argument is {@code null}
         */
        static Initiation pushed(StepUpHandler stepUpHandler, ClientConfiguration configuration,
                ProviderMetadata metadata, ParClient parClient, ClientAuthentication clientAuthentication,
                AuthorizationRequestOptions options) {
            Objects.requireNonNull(stepUpHandler, "stepUpHandler must not be null");
            Objects.requireNonNull(configuration, "configuration must not be null");
            Objects.requireNonNull(metadata, "metadata must not be null");
            Objects.requireNonNull(parClient, "parClient must not be null");
            Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");
            Objects.requireNonNull(options, "options must not be null");
            return challenge -> stepUpHandler.initiatePushed(configuration, metadata, challenge, parClient,
                    clientAuthentication, options);
        }
    }

    /**
     * How the consumer redeems the code of a step-up callback. The consumer owns the callback's parameters
     * and its token bundle; it runs the client engine's code exchange — which checks {@code state}, the
     * {@code iss} of the response and the ID token's {@code nonce} against the context — and hands back
     * what the exchange produced.
     *
     * @since 1.0
     */
    @FunctionalInterface
    public interface Exchange {

        /**
         * Redeems the callback's code.
         *
         * @param context the flow context the step-up was started with, never {@code null}; single-use
         * @return the validated ID token and the token bundle of the grant, never {@code null}
         */
        Grant exchange(FlowContext context);
    }

    /**
     * What the code exchange of a step-up produced.
     *
     * @param idToken the validated ID token of the step-up, never {@code null}
     * @param tokens  the token bundle of the step-up's grant, never {@code null}; its ID token is the raw
     *                token of {@code idToken}
     * @since 1.0
     */
    public record Grant(IdTokenContent idToken, StoredToken tokens) {

        /**
         * @throws NullPointerException     if a component is {@code null}
         * @throws IllegalArgumentException if the bundle does not carry the raw token of {@code idToken}:
         *                                  the session must hold the very ID token that was verified
         */
        public Grant {
            Objects.requireNonNull(idToken, "idToken must not be null");
            Objects.requireNonNull(tokens, "tokens must not be null");
            if (!idToken.getRawToken().equals(tokens.idToken())) {
                throw new IllegalArgumentException("tokens must carry the raw token of idToken");
            }
        }

        /**
         * @return a representation that carries no token and no claim value
         */
        @Override
        public String toString() {
            return "Grant[tokens redacted]";
        }
    }
}
