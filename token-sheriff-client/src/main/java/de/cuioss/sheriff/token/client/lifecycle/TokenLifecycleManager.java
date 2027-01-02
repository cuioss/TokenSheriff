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
package de.cuioss.sheriff.token.client.lifecycle;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.client.flow.RedeemedIdentityRefusalException;
import de.cuioss.sheriff.token.client.flow.RedeemedValidationRefusalException;
import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.RefreshResultVerifier;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.RefreshTokenFamily;
import de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException;
import de.cuioss.sheriff.token.client.token.RotationResult;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orchestrates the server-side token lifecycle over a {@link TokenStore}: store, retrieve, proactive
 * refresh, and revoke-and-clear on logout ({@code CLIENT-22} / {@code CLIENT-23} / {@code CLIENT-24}).
 * <p>
 * Refresh is sender-constraint aware but proof-driven, not metadata-only: {@link #applyRefresh} takes
 * the {@code cnf} binding actually confirmed on the refreshed token and verifies it against the stored
 * {@link StoredToken#binding() ConstraintBinding} (via {@link StoredToken#refreshed}), so a
 * proactively-refreshed token that came back as a plain bearer — or bound to a different key — is
 * rejected as a downgrade rather than silently keeping the stale binding ({@code CLIENT-23}).
 * <p>
 * <strong>Refresh is identity-bound as well as constraint-bound.</strong> Alongside that downgrade
 * refusal, {@link #applyRefresh} carries the principal the refreshed access token names and
 * {@link StoredToken#refreshed} refuses the refresh when a session already bound to a subject is handed
 * a different one — so a refresh rotates credentials but never re-points a live session at another
 * user. Both checks run inside the same atomic transform, so neither opens a check-then-act window.
 * When the transform refuses a redemption the authorization server already <em>rotated</em>,
 * {@link #doRefresh} fails the session closed: the presented token has been burned at the AS, so
 * there is nothing left to keep using. Revoking the AS-issued successor is attempted best-effort
 * (RFC 7009; only when the provider advertises a revocation endpoint, and the request may fail), and a
 * clear of the store entry and the session's
 * {@link de.cuioss.sheriff.token.client.token.RefreshTokenFamily} is attempted, forcing re-authentication
 * unless the clear spares a stored bundle with a different refresh token, typically a newer grant (see
 * {@link #clearUnlessNewerGrant}). Restoring the presented
 * token instead would leave the client holding a
 * credential the AS has already invalidated, turning a local refusal into a remote failure on the very
 * next refresh. A refusal on a <em>non-rotated</em> redemption needs none of this: the AS answered
 * without naming a successor and the family was never advanced, so the client keeps the store entry it
 * already holds.
 * <p>
 * <strong>The same fail-closed rule covers refusals raised inside the exchange itself.</strong>
 * {@link RefreshFlow#refresh} can refuse after the authorization server has already answered — the
 * freshly issued access token fails client-side validation, the granted scope is broader than
 * requested under the opt-in strict posture, or the successful response cannot be parsed at all — and
 * every one of those reaches {@link #refresh} before any {@link RotationResult} exists, so rotation
 * cannot be read off a result. The discriminator is instead
 * {@link RefreshFlow#classify(Throwable)}, which sorts every refusal into one of four kinds; this class
 * does not decide what a kind owes the session itself but reads the row of the published
 * {@link RefreshDisposition} table — whether the session is kept or ended, which token is revoked and
 * what is logged — and carries it out:
 * <ul>
 *   <li>{@link RefreshFailureClassification.Kind#REDEEMED} — the server consumed the grant. The
 *       carried {@link de.cuioss.sheriff.token.client.flow.RefreshRedemption} says whether the
 *       presented token was burned; when it was, the session is quarantined: revoking the known successor
 *       is attempted best-effort (only when the provider advertises a revocation endpoint) and a clear
 *       is attempted. When it was not (the server redeemed without rotating), nothing is revoked or
 *       cleared. A success response that could not be read, or that the token endpoint client parsed and
 *       refused and that names no refresh token, leaves rotation not computable at all; it is presumed
 *       rotated and a clear is attempted, without inventing a successor to revoke.</li>
 *   <li>{@link RefreshFailureClassification.Kind#CREDENTIAL_REJECTED} — the server declared the
 *       presented refresh token invalid (RFC 6749 §5.2 {@code invalid_grant}) without redeeming it.
 *       A clear is attempted, but no revocation is attempted: there is no successor, and the
 *       presented token is exactly what the server just refused.</li>
 *   <li>{@link RefreshFailureClassification.Kind#PRE_REDEMPTION} — the client has no evidence the
 *       server processed the grant (a connection failure, a DNS failure, a {@code 5xx}), so it keeps the
 *       presented token locally and the session is deliberately left intact rather than destroyed over
 *       a transient fault. Keeping it is not server-side validity: after a connection failure or a
 *       {@code 5xx} the server may already have rotated the token, and the next refresh is then
 *       refused.</li>
 *   <li>{@link RefreshFailureClassification.Kind#SCOPE_REFUSED} — the server refused the requested
 *       scope (RFC 6749 §5.2 {@code invalid_scope}) or a requested resource indicator (RFC 8707
 *       {@code invalid_target}) before applying any grant. No new token was issued
 *       and the client has no evidence that the presented token was rotated, so the session is kept;
 *       nothing is revoked or cleared, no retry is scheduled and no
 *       {@code WARN} is logged, because repeating the request would get the same answer.</li>
 * </ul>
 * <p>
 * <strong>A successful exchange whose result cannot be written is dispatched through the same
 * table</strong> ({@link RefreshDisposition.WriteOutcome}):
 * <ul>
 *   <li><em>The session was removed while the exchange was in flight</em> — {@link #applyRefresh} found no
 *       bundle and returned empty. The session is over, so the live refresh token the exchange left
 *       behind is revoked best effort — the successor when the authorization server rotated, the
 *       presented token when it did not — and a fail-closed clear is attempted, which still spares a newer
 *       grant. A newer grant the compare-and-set yielded to is not a terminated session: it keeps the
 *       orphaned-successor path. A caller that moves a bundle to a new session id by removing and
 *       re-storing it while a refresh of the old id is in flight therefore sees that token revoked.
 *       {@link #refresh} returns empty here, to a joining caller as well, even when this cleanup fails:
 *       an unchecked exception from {@link TokenStore#remove} or from an overriding
 *       {@link RevocationClient#revoke} is contained on this path only. It, and a revocation the
 *       authorization server refused or did not answer, is logged as {@code TokenSheriffClient-120} with the
 *       masked session id and the exception class name, never its message: a live refresh token may be left
 *       at the authorization server, and no session holds it any more.</li>
 *   <li><em>Saving the refreshed bundle failed</em> — {@link #applyRefresh} threw an unchecked exception
 *       other than the identity or sender-constraint binding refusal of {@link StoredToken#refreshed} and
 *       {@link RefreshTokenFamilyRevokedException}, which is reuse and is handled as such. An
 *       {@link IllegalStateException} the {@link TokenStore} throws itself is a failed save too. When the
 *       authorization server rotated, the presented
 *       token is burned and the successor was not kept, so {@code TokenSheriffClient-118} is logged, the
 *       successor is revoked best effort and a clear is attempted that also removes a bundle holding the
 *       successor (a save that partly landed) while still sparing one holding any other token. When it did
 *       not rotate, the stored bundle is still usable and nothing is revoked or cleared. The original
 *       exception is rethrown unless the cleanup throws; the cleanup failure then propagates carrying the
 *       save failure as {@linkplain Throwable#getSuppressed() suppressed}, and a store that also fails on
 *       removal keeps its entry. A caller that joined the in-flight refresh receives a
 *       {@link JoinedRefreshException} of its own whose cause is that exception.</li>
 * </ul>
 * <p>
 * <strong>Logout is fail-closed with no stale-read window.</strong> {@link #revokeAndClear} performs a
 * single atomic take-and-clear via {@link TokenStore#remove(String)}: after it returns, the session's
 * tokens are already gone from the store, so any concurrent {@link #get} sees nothing and a stale
 * token can no longer be used through the store. The returned bundle is handed back so the relying
 * party revokes it at the authorization server (RFC 7009, via
 * {@link RevocationClient}) — the store clear (client-side fail-closed) and the AS revocation
 * (server-side invalidation) together defend {@code T-LOGOUT} / {@code T-REFRESH-THEFT}.
 * <p>
 * <strong>Refresh is reuse-detecting, single-flight, and ID-token-consistent.</strong>
 * {@link #refresh} drives the whole rotation for a session: it presents the stored refresh token
 * through {@link RefreshFlow}, routes the rotation through the session's
 * {@link RefreshTokenFamily}, and on a detected reuse of a superseded token revokes the replayed token
 * and the successor the authorization server issued on that exchange (RFC 7009, best-effort: attempted
 * only when the provider advertises a revocation endpoint, and a request may fail; a server that
 * revokes family-wide drops the whole family on the first) and attempts to clear the store
 * fail-closed ({@code CLIENT-22}). A
 * per-session single-flight collapses a concurrent proactive refresh onto one in-flight rotation, so
 * a benign race never redeems the same token twice and self-classifies as reuse. A refreshed ID token
 * is checked by the public {@link RefreshResultVerifier} — validated through the token-validation
 * pipeline (signature, {@code iss}, {@code aud}, {@code exp} / {@code iat}) and verified for OIDC Core
 * §12.2 {@code iss}/{@code sub} consistency against the refreshed access token — and carried forward,
 * rather than silently preserving the pre-refresh ID token. A refreshed ID token that fails the pipeline ({@link TokenValidationException}) or is
 * inconsistent ({@link IllegalStateException}) is refused like a binding mismatch: when the
 * authorization server rotated the refresh token the session is quarantined (revoking the rotated
 * successor is attempted best-effort and a clear is attempted), and when it did not rotate nothing is
 * revoked or cleared.
 * <p>
 * <strong>The family follows every legitimate grant.</strong> {@link #store} reseeds the session's
 * family when it is handed a new grant (a re-login or step-up), and the public {@link #applyRefresh}
 * overloads advance it when a refresh is applied, from {@link #refresh} or from outside it. Every apply
 * names the refresh token its result was derived from and is a compare-and-set against it: when the store
 * no longer holds that base token — a re-login stored a newer grant meanwhile — nothing is written, the
 * family is not advanced, and the newer bundle is returned unchanged. {@link #applyRefresh} neither stores
 * nor revokes a refresh token the authorization server rotated into that late result: when it equals the
 * refresh token of the returned bundle, the store already holds it and it must not be revoked; otherwise
 * it is orphaned ({@link #refresh} attempts to revoke it best-effort after that comparison, only when the
 * provider advertises a revocation endpoint; an external caller must revoke it itself). A late result
 * derived from an older
 * grant therefore never overwrites a newer one, and {@link #refresh} yields to a re-login that lands while
 * its exchange is in flight instead of reading the newer grant as reuse. A token the family knows — its
 * current token or a remembered superseded one — never reseeds it, so a stale re-store or a replay is
 * still reuse.
 * <p>
 * The session&rarr;family mapping is held in-memory (matching the default {@link InMemoryTokenStore}
 * posture); a relying party that runs a persistent, shared {@link TokenStore} across instances would
 * pair it with a persistent family store — that SPI is not yet provided. Superseded refresh tokens are
 * remembered only as digests.
 * <p>
 * <strong>Accepted residual risk — family eviction.</strong> The family map is a bounded LRU (see
 * {@link #MAX_TRACKED_FAMILIES}). Once a session's family is evicted, the next refresh re-creates it
 * from whatever refresh token the store holds, so client-side reuse detection is lost for that session:
 * a replay of a token superseded before the eviction is no longer recognised here, and only the
 * authorization server's own reuse detection remains.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7009">RFC 7009 - OAuth 2.0 Token Revocation</a>
 * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#RefreshTokenResponse">OIDC Core §12.2</a>
 */
public class TokenLifecycleManager {

    private static final CuiLogger LOGGER = new CuiLogger(TokenLifecycleManager.class);

    private static final String REFRESH_TOKEN_TYPE_HINT = "refresh_token";

    /**
     * Upper bound on the number of tracked rotation families. A session that ends without a call of
     * {@link #revokeAndClear} leaves its family entry behind: the user never logs out, or the caller removes
     * the entry from the {@link TokenStore} directly. The default {@link InMemoryTokenStore} never removes
     * an entry on its own; it has no bound and no expiry. The bounded
     * LRU below evicts the least-recently-used family once this cap is exceeded, so {@link #families}
     * cannot grow without limit. The cap is deliberately generous (well above any realistic
     * concurrent-session count for an in-memory posture) so eviction only ever reclaims families
     * whose sessions are long dead.
     * <p>
     * <em>Accepted residual risk:</em> should a live session's family be evicted all the same, it is
     * re-created from whatever refresh token the store holds on the next refresh, so client-side reuse
     * detection is lost for that session and only the authorization server's own detection remains.
     */
    private static final int MAX_TRACKED_FAMILIES = 10_000;

    /** Number of stripes in {@link #grantLocks}; a fixed bound, so the lock array never grows. */
    private static final int GRANT_LOCK_STRIPES = 64;

    /**
     * Striped per-session locks that make the two writes of {@link #store} — the token slot in the store
     * and the family slot in {@link #families} — one unit with respect to other {@code store} calls, to
     * {@link #captureHeldRefresh}, to {@link #applyRefresh}, and to {@link #revokeAndClear}. Without them, two concurrent grants for
     * the same session can interleave so that the store ends up holding one grant while the family has
     * the other as current, and the next refresh of the held, legitimate grant is read as reuse.
     * {@code applyRefresh} compares the held refresh token against its base token inside the store's
     * atomic update, so a grant {@code store} writes is either seen by that compare or written after the
     * apply completed. It holds the stripe across its atomic update <em>and</em> its fail-closed reuse
     * teardown, because the store releases its key lock before that teardown runs: without the stripe a
     * concurrent {@code store} could write a new grant in between, and the teardown would clear it. The
     * fail-closed teardown of a refused {@link #refresh} exchange ({@link #clearUnlessNewerGrant}) holds the
     * stripe for the same reason, around its compare against the presented token and its clear.
     * {@link #revokeAndClear} holds the stripe around its two removals, of the token slot and of the family
     * slot: without it a {@code store} that lands between them keeps its bundle and loses the family it just
     * brought in line.
     * <p>
     * A fixed array indexed by the session id's hash, rather than a per-session map, keeps memory
     * bounded and needs no cleanup; two sessions sharing a stripe only serialize, never conflict.
     * <p>
     * <strong>Lock order.</strong> A caller takes exactly one stripe and never nests two, so stripes
     * cannot deadlock with each other. The order is <em>stripe &rarr; store key &rarr; families</em> on
     * every path that takes a stripe — {@code store}, the capture, {@code applyRefresh}, the refused
     * exchange's teardown, and {@code revokeAndClear}. The stripe is always taken before the store's atomic update is entered and is
     * never taken inside it, so no path acquires a stripe while holding a store key or the family map. The
     * teardown takes the stripe only after the exchange's revocation calls have returned, and
     * {@code revokeAndClear} makes no HTTP call at all (the caller revokes the returned bundle afterwards), so
     * no HTTP call is made while a stripe is held. The capture must never call
     * {@code applyRefresh} while holding the stripe — {@link #doRefresh} releases it before the exchange
     * and the apply — so an overridden {@code applyRefresh} that hands the call to another thread cannot
     * block on a stripe its caller holds. Keeping both rules leaves the order acyclic.
     */
    private final ReentrantLock[] grantLocks = newGrantLocks();

    private final TokenStore tokenStore;
    private final RefreshScheduler refreshScheduler;

    /** The family-map bound the LRU below enforces; {@link #MAX_TRACKED_FAMILIES} unless injected. */
    private final int maxTrackedFamilies;

    /**
     * Per-session refresh-token rotation families. Seeded on {@link #store} when a refresh token is
     * present and removed on {@link #revokeAndClear}, so a superseded-token replay against a
     * still-live session is detected as reuse.
     * <p>
     * Backed by an access-ordered, size-capped LRU (a {@link LinkedHashMap} in {@code accessOrder}
     * mode wrapped for thread-safety) rather than an unbounded map: a session that expires without an
     * explicit logout never removes its family via {@link #revokeAndClear}, so an unbounded map would
     * leak those entries forever. Capping at {@link #maxTrackedFamilies} evicts the least-recently
     * used family — one whose session has been idle longest — without touching the reuse-detection or
     * single-flight semantics, which continue to key off the per-session entry while it is live.
     */
    private final Map<String, RefreshTokenFamily> families;

    /**
     * Per-session in-flight rotations, shared by {@link #refresh} and {@link #refreshBearer}. The first
     * caller of either to start a refresh for a session installs its future here; a concurrent caller of
     * either shares that single result instead of redeeming the same token again (one
     * single-flight that spans redeem and apply).
     */
    private final ConcurrentMap<String, CompletableFuture<Optional<StoredToken>>> inFlight =
            new ConcurrentHashMap<>();

    /**
     * How often {@link #captureHeldRefresh} re-reads the store when the family it captured no longer holds
     * the read token as current — a re-login reseeded the family after the read. Each re-read only
     * follows a store write by another caller, so the bound is a guard against a pathological writer,
     * not a tuning knob.
     */
    private static final int MAX_CAPTURE_ATTEMPTS = 3;

    /**
     * The refresh token a {@link #doRefresh} presents, paired with the rotation family captured for it and the
     * resource list its session was authorized for, {@code null} when none was recorded.
     */
    private record HeldRefresh(String presentedRefreshToken, RefreshTokenFamily family,
    @Nullable List<String> resources) {
    }

    /**
     * Which held bundle a refresh may present; any other is declined in the capture step, before a request.
     *
     * @param bearerOnly           whether a sender-constrained bundle is declined
     * @param expectedRefreshToken the only refresh token to present, or {@code null} for whichever is held
     */
    private record Presentable(boolean bearerOnly, @Nullable String expectedRefreshToken) {

        static final Presentable ANY = new Presentable(false, null);
        static final Presentable BEARER = new Presentable(true, null);

        boolean admits(StoredToken held) {
            return (!bearerOnly || held.constraintBinding() == null)
                    && (expectedRefreshToken == null || expectedRefreshToken.equals(held.refreshToken()));
        }
    }

    /**
     * @param tokenStore       the backing token store; must not be {@code null}
     * @param refreshScheduler the proactive-refresh policy; must not be {@code null}
     */
    public TokenLifecycleManager(TokenStore tokenStore, RefreshScheduler refreshScheduler) {
        this(tokenStore, refreshScheduler, MAX_TRACKED_FAMILIES);
    }

    /**
     * Creates a manager with an explicit bound on the number of tracked rotation families.
     *
     * @param tokenStore         the backing token store; must not be {@code null}
     * @param refreshScheduler   the proactive-refresh policy; must not be {@code null}
     * @param maxTrackedFamilies the family-map bound; must be positive
     * @throws IllegalArgumentException if {@code maxTrackedFamilies} is not positive
     */
    TokenLifecycleManager(TokenStore tokenStore, RefreshScheduler refreshScheduler, int maxTrackedFamilies) {
        this.tokenStore = Objects.requireNonNull(tokenStore, "tokenStore must not be null");
        this.refreshScheduler = Objects.requireNonNull(refreshScheduler, "refreshScheduler must not be null");
        if (maxTrackedFamilies <= 0) {
            throw new IllegalArgumentException("maxTrackedFamilies must be positive");
        }
        this.maxTrackedFamilies = maxTrackedFamilies;
        this.families = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Serial
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, RefreshTokenFamily> eldest) {
                return size() > TokenLifecycleManager.this.maxTrackedFamilies;
            }
        });
    }

    /**
     * Stores (or replaces) the token bundle for a session.
     * <p>
     * When the bundle carries a refresh token, the session's rotation family is brought in line with it.
     * The token write and the family update run under the session's grant lock, so they are atomic per
     * session with respect to other {@code store} calls, to the refresh's read of the held token, to
     * {@link #revokeAndClear}, and to
     * {@link #applyRefresh}, which takes the same lock around its update and its fail-closed reuse
     * teardown. The fail-closed teardown of a refused {@link #refresh} exchange takes it as well, and
     * spares a stored bundle whose refresh token differs from the one that exchange presented. Two
     * concurrent grants can therefore never leave the store holding one and the family tracking the other,
     * and neither a reuse refusal nor any other refused refresh clears a grant this method stored while the
     * refusal was in flight. Writers that bypass this manager, such as a {@link TokenStore} shared with
     * another node, take no such lock; the refresh path's capture covers them by adopting and re-reading, and a refused
     * exchange's teardown still spares a grant such a writer stored before its compare, but not one written
     * between that compare and the clear.
     * <ul>
     *   <li>no family tracks the session — a family is seeded with that token;</li>
     *   <li>the token is the family's current token or one it remembers as superseded — the family is
     *       kept unchanged, so re-storing an <em>older</em> bundle never rolls the family back and the
     *       stale refresh token is still reuse on the next refresh;</li>
     *   <li>otherwise the token is a new grant (a re-login or step-up) — the family is replaced by its
     *       {@linkplain RefreshTokenFamily#reseededWith(String) reseeded successor}, which starts at the
     *       new token and remembers as superseded the old family's current token and the superseded tokens
     *       it still holds, up to the fixed number of digests {@link RefreshTokenFamily} keeps — a token
     *       already aged out of the old family's history is not carried over. A revoked family is
     *       replaced the same way, so a fresh login recovers a session a detected reuse had ended.</li>
     * </ul>
     *
     * <strong>The replaced grant is handed back.</strong> It is still valid at the authorization server and
     * nothing in this process holds it any more, so the caller decides whether to revoke it. Revoking its
     * <em>refresh token</em> is not always safe: RFC 7009 §2.1 lets a server end everything issued for the same
     * authorization, and some end the client's whole provider session. When the new grant belongs to the same
     * provider session (the same {@code sid}), as after a step-up, that would end the new grant too. A bundle of
     * the same grant is not handed back, although its access token may be another one: §2.1 also lets a server
     * revoke the respective refresh token with an access token, and the session still uses that one.
     *
     * @param sessionId the opaque session identifier; must not be {@code null} or blank
     * @param token     the token bundle; must not be {@code null}
     * @return the bundle of the grant this call replaced; {@link Optional#empty()} when the session held none,
     *         or held the same grant: a bundle with the same refresh token or, without one, the same access
     *         token
     */
    public Optional<StoredToken> store(String sessionId, StoredToken token) {
        ReentrantLock grantLock = grantLockFor(sessionId);
        grantLock.lock();
        try {
            Optional<StoredToken> previous = tokenStore.store(sessionId, token);
            String refreshToken = token.refreshToken();
            if (refreshToken != null && !refreshToken.isBlank()) {
                // One atomic compute, never a read followed by a put: a concurrent rotation of the same
                // family cannot slip between the reseed decision and the install.
                families.compute(sessionId, (key, existing) -> familyForGrant(existing, refreshToken));
            }
            return previous.filter(replaced -> !isSameGrant(replaced, token));
        } finally {
            grantLock.unlock();
        }
    }

    /** Whether two bundles carry one grant: the same refresh token or, without one, the same access token. */
    private static boolean isSameGrant(StoredToken previous, StoredToken current) {
        return Objects.equals(previous.refreshToken(), current.refreshToken())
                && (current.refreshToken() != null || previous.accessToken().equals(current.accessToken()));
    }

    /** The stripe of {@link #grantLocks} guarding {@code sessionId}. */
    private ReentrantLock grantLockFor(String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        return grantLocks[Math.floorMod(sessionId.hashCode(), GRANT_LOCK_STRIPES)];
    }

    private static ReentrantLock[] newGrantLocks() {
        ReentrantLock[] locks = new ReentrantLock[GRANT_LOCK_STRIPES];
        for (int stripe = 0; stripe < locks.length; stripe++) {
            locks[stripe] = new ReentrantLock();
        }
        return locks;
    }

    /**
     * The family a session must track once {@code refreshToken} is its stored grant: a fresh family when
     * none exists, the existing one when it already knows the token, and its reseeded successor
     * otherwise.
     */
    private static RefreshTokenFamily familyForGrant(@Nullable RefreshTokenFamily existing, String refreshToken) {
        if (existing == null) {
            return new RefreshTokenFamily(refreshToken);
        }
        if (existing.isCurrent(refreshToken) || existing.isSuperseded(refreshToken)) {
            return existing;
        }
        return existing.reseededWith(refreshToken);
    }

    /**
     * @param sessionId the opaque session identifier; must not be {@code null} or blank
     * @return the stored bundle, or {@link Optional#empty()} when none is held
     */
    public Optional<StoredToken> get(String sessionId) {
        return tokenStore.retrieve(sessionId);
    }

    /**
     * @param sessionId the opaque session identifier; must not be {@code null} or blank
     * @param now       the reference instant; must not be {@code null}
     * @return whether the session's access token is inside its proactive-refresh window; {@code false}
     *         when no token is held and for a held token whose expiry lies beyond the window. A held token whose expiry is unknown ({@link StoredToken#expiresAt()} is
     *         {@code null}) always needs a refresh, as {@link RefreshScheduler#needsRefresh} states, so a
     *         session of a provider that omits {@code expires_in} is refreshed at each check
     */
    public boolean needsRefresh(String sessionId, Instant now) {
        return get(sessionId).map(token -> refreshScheduler.needsRefresh(token, now)).orElse(false);
    }

    /**
     * Applies refreshed token material to a stored session, carrying the ID token forward and
     * verifying the refreshed token's sender-constraint and principal against the stored ones
     * ({@code CLIENT-23}). Does nothing and returns empty when no bundle is held. When the stored
     * bundle was sender-constrained but {@code refreshedBinding} no longer confirms the same key, or
     * when the stored bundle is bound to a subject that {@code refreshedSubject} does not match, the
     * transform throws {@link IllegalStateException} rather than writing a mismatched bundle.
     * <p>
     * The apply is a compare-and-set against {@code baseRefreshToken}, and a rotated
     * {@code newRefreshToken} advances the session's rotation family, both exactly as the eight-argument
     * overload documents, including its fail-closed reuse refusal.
     *
     * @param sessionId        the opaque session identifier; must not be {@code null} or blank
     * @param baseRefreshToken the refresh token the refreshed material was derived from, or {@code null}
     *                         when it was derived from a bundle that held no refresh token; the apply
     *                         writes only while the store still holds exactly this token
     * @param newAccessToken   the refreshed access token; must not be {@code null} or blank
     * @param newRefreshToken  the refreshed refresh token, or {@code null} or blank to keep the current one
     * @param newExpiresAt     the refreshed access-token expiry, or {@code null} when unknown
     * @param refreshedBinding the {@code cnf} binding confirmed on the refreshed token, or {@code null}
     *                         when the refreshed token is a plain bearer token
     * @param refreshedSubject the principal the refreshed access token names, or {@code null} when it
     *                         carries no subject
     * @return the updated stored bundle, the unchanged newer bundle when the store no longer holds
     *         {@code baseRefreshToken}, or {@link Optional#empty()} when no bundle was held
     * @throws de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException if the family
     *                         refuses the advance as reuse; the session has been cleared first
     */
    public Optional<StoredToken> applyRefresh(String sessionId, @Nullable String baseRefreshToken,
            String newAccessToken, @Nullable String newRefreshToken, @Nullable Instant newExpiresAt,
            @Nullable ConstraintBinding refreshedBinding, @Nullable String refreshedSubject) {
        return applyRefresh(sessionId, baseRefreshToken, newAccessToken, newRefreshToken, newExpiresAt,
                refreshedBinding, refreshedSubject, null);
    }

    /**
     * Applies refreshed token material to a stored session, carrying the supplied refreshed ID token
     * (OIDC Core §12.2) and verifying the refreshed token's sender-constraint and principal against the
     * stored ones ({@code CLIENT-23}). Does nothing and returns empty when no bundle is held.
     * <p>
     * <strong>The rotation family advances with the applied refresh.</strong> When
     * {@code newRefreshToken} is {@code null} or blank the stored refresh token is kept; when it is
     * non-blank and differs from the refresh token the store held, the
     * session's {@link RefreshTokenFamily} is rotated from that held token to {@code newRefreshToken}
     * inside the same atomic update (a family is seeded when none is tracked), so the next refresh of
     * {@code newRefreshToken} is not mistaken for reuse. The advance is idempotent: when the family
     * already has {@code newRefreshToken} as its current token — the {@link #refresh} path rotates it
     * before applying — nothing is rotated again. When the family refuses the advance as reuse, the
     * write is aborted and the session fails closed: the store entry and the family are cleared (this
     * method has no revocation client, so nothing is revoked) and the refusal is rethrown, unless
     * {@link TokenStore#remove} itself throws an unchecked exception, which replaces it. The
     * authorization server issued {@code newRefreshToken} on the exchange being applied, so it is still
     * a live credential there: the caller must revoke it (RFC 7009) — it is carried on the refusal as
     * {@link RefreshTokenFamilyRevokedException#getRotatedRefreshToken()}.
     * <p>
     * <strong>The apply is a compare-and-set against {@code baseRefreshToken}</strong>, the refresh token
     * the refreshed material was derived from. Inside the same atomic update, before any check or write,
     * the refresh token the store holds is compared with it ({@link Objects#equals}, so a {@code null} base
     * matches a bundle that held no refresh token). When they differ — typically because a re-login or
     * another refresh stored a newer grant after the material was derived — nothing is written, the family is not
     * advanced, and the newer bundle is returned unchanged. This holds for every caller: {@link #refresh}
     * passes the refresh token its exchange presented, and an external caller passes the token its own
     * refresh presented, so a late result derived from an older grant never overwrites a newer one.
     * This method neither stores nor revokes a rotated {@code newRefreshToken} in such a late result.
     * Before revoking it, compare it with the refresh token of the returned bundle: when the two are
     * equal the stored bundle already holds it — the same result was applied again after it had been
     * stored — so it is the live credential and must not be revoked. Otherwise it is orphaned, and an
     * external caller that wants it out of circulation must revoke it itself (RFC 7009);
     * {@link #refresh} makes that comparison and attempts to revoke it best-effort after the apply (only
     * when the provider advertises a revocation endpoint).
     *
     * @param sessionId        the opaque session identifier; must not be {@code null} or blank
     * @param baseRefreshToken the refresh token the refreshed material was derived from, or {@code null}
     *                         when it was derived from a bundle that held no refresh token; the apply
     *                         writes only while the store still holds exactly this token
     * @param newAccessToken   the refreshed access token; must not be {@code null} or blank
     * @param newRefreshToken  the refreshed refresh token, or {@code null} or blank to keep the current one
     * @param newExpiresAt     the refreshed access-token expiry, or {@code null} when unknown
     * @param refreshedBinding the {@code cnf} binding confirmed on the refreshed token, or {@code null}
     *                         when the refreshed token is a plain bearer token
     * @param refreshedSubject the principal the refreshed access token names, or {@code null} when it
     *                         carries no subject
     * @param newIdToken       the refreshed, consistency-checked ID token, or {@code null} to keep the
     *                         current one when the AS omitted it on the refresh
     * @return the updated stored bundle, the unchanged newer bundle when the store no longer holds
     *         {@code baseRefreshToken}, or {@link Optional#empty()} when no bundle was held
     * @throws de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException if the family
     *                         refuses the advance as reuse; the session has been cleared first
     */
    @SuppressWarnings("java:S107") // public compare-and-set contract: the refreshed material is passed field by field
    public Optional<StoredToken> applyRefresh(String sessionId, @Nullable String baseRefreshToken,
            String newAccessToken, @Nullable String newRefreshToken, @Nullable Instant newExpiresAt,
            @Nullable ConstraintBinding refreshedBinding, @Nullable String refreshedSubject,
            @Nullable String newIdToken) {
        // Atomic retrieve-transform-store: a concurrent revokeAndClear (logout) can no longer slip
        // between the read and the write and resurrect a just-revoked session, so a refresh applied
        // after logout is a no-op rather than a stale-token write (CLIENT-29). The subject binding and
        // the family advance are checked inside the same transform for the same reason: doing either
        // before the update would reopen the check-then-act window the atomic update exists to close.
        // The base-token compare runs first, so a result derived from an older grant is neither checked
        // nor written; the binding check runs next, so a refused binding never advances the family.
        //
        // The session's grant stripe is held across the update AND the reuse teardown below. The store
        // releases its key lock when the transform throws, before the catch runs; without the stripe a
        // concurrent store() could write a new grant in that window and the teardown would clear it.
        // The stripe is taken before the update is entered and never inside the transform, so the
        // stripe -> store key -> families order store() uses holds here too.
        ReentrantLock grantLock = grantLockFor(sessionId);
        grantLock.lock();
        try {
            return tokenStore.update(sessionId, current -> {
                if (!Objects.equals(current.refreshToken(), baseRefreshToken)) {
                    // A newer grant replaced the one this result was derived from: keep it untouched.
                    return current;
                }
                StoredToken successor = current.refreshed(newAccessToken, newRefreshToken, newExpiresAt,
                        refreshedBinding, refreshedSubject, newIdToken);
                advanceFamily(sessionId, current.refreshToken(), newRefreshToken);
                return successor;
            });
        } catch (RefreshTokenFamilyRevokedException reuse) {
            // The advance threw inside the transform, so nothing was written; fail the session closed.
            tokenStore.remove(sessionId);
            families.remove(sessionId);
            throw reuse;
        } finally {
            grantLock.unlock();
        }
    }

    /**
     * Advances the session's rotation family from {@code previousRefreshToken} (the token the store
     * held) to {@code newRefreshToken}; idempotent when the family already has it as current. Runs
     * inside the store's atomic update, which {@link #applyRefresh} enters holding the session's grant
     * stripe, so the stripe &rarr; store key &rarr; families lock order holds.
     *
     * @throws RefreshTokenFamilyRevokedException if the family refuses the advance as reuse
     */
    private void advanceFamily(String sessionId, @Nullable String previousRefreshToken,
            @Nullable String newRefreshToken) {
        if (newRefreshToken == null || newRefreshToken.isBlank() || newRefreshToken.equals(previousRefreshToken)) {
            return;
        }
        if (previousRefreshToken == null || previousRefreshToken.isBlank()) {
            // Nothing was held to rotate from, so the new token is a grant in its own right.
            families.compute(sessionId, (key, existing) -> familyForGrant(existing, newRefreshToken));
            return;
        }
        // A previous token the family has never seen is a grant that store() has written to the
        // token store but not reseeded yet; it is adopted exactly as store() is about to adopt it, so the
        // rotation below starts from a token the family knows. A superseded previous token is kept as
        // it is and still reads as reuse.
        RefreshTokenFamily family = families.compute(sessionId,
                (key, existing) -> familyForGrant(existing, previousRefreshToken));
        if (!family.isCurrent(newRefreshToken)) {
            family.rotate(previousRefreshToken, newRefreshToken);
        }
    }

    /**
     * Drives a full, reuse-detecting, single-flight refresh for a session ({@code CLIENT-22} /
     * {@code CLIENT-29}, OIDC Core §12.2).
     * <p>
     * The stored refresh token is presented through {@code refreshFlow}; when the AS rotates it, the
     * rotation is routed through the session's {@link RefreshTokenFamily}. A presented token the
     * family knows to be superseded is a reuse: revoking the replayed token and the successor the
     * authorization server issued on that exchange at the authorization server via
     * {@code revocationClient} is attempted (RFC 7009, best-effort: only when the provider advertises a
     * revocation endpoint, and a request may fail), a fail-closed clear of the store is attempted, and
     * the reuse is re-thrown, unless the cleanup itself throws an unchecked exception (see the
     * {@code @throws} tags below). A concurrent proactive refresh for the same session shares the single
     * in-flight rotation rather than redeeming the token twice, so a benign race never self-classifies as
     * reuse.
     * <p>
     * <strong>A joined caller waits as long as the leading one.</strong> A caller that joins an in-flight
     * refresh blocks until the caller that leads it has finished its exchange and its cleanup. The wait has
     * no time bound of its own, and an interrupt of the joined thread does not end it. What bounds it is
     * the bound of the leading caller: every request this engine sends has a deadline of twice the
     * configured read timeout for the whole exchange, so a token response that stalls after its headers
     * ends the leading caller and every joined caller at that deadline, and the next refresh of the session
     * starts an exchange of its own. A {@link TokenStore} or a {@link RevocationClient} of the application
     * that blocks has no such deadline and holds the joined callers as long as it holds the leading one.
     * <p>
     * A refreshed ID token is validated through the token-validation pipeline and verified for §12.2
     * {@code iss}/{@code sub} consistency against the refreshed access token by
     * {@link RefreshResultVerifier} before it is carried forward; a refusal reaches the caller as the
     * original exception the verifier carried, not as its carrier.
     * <p>
     * <strong>A refresh yields to a re-login that lands while it is in flight.</strong> The family is
     * captured before the exchange and rotated on that captured instance, and the refreshed bundle is
     * applied as a compare-and-set against the presented refresh token. When {@link #store} installed a
     * newer grant in the meantime and the exchange succeeds, the in-flight result is discarded — no reuse
     * is raised and nothing is cleared — the newer bundle is returned, and the orphaned rotated successor
     * is revoked best-effort (RFC 7009). When the exchange is refused instead, the refusal still
     * propagates (subject to the cleanup bound stated in the {@code @throws} tags below), but no single
     * rule decides what else happens: each path revokes and clears on its own terms.
     * <ul>
     *   <li>A server rejection of the presented token ({@code invalid_grant}) has no revocation target,
     *       since nothing was redeemed and nothing rotated; it revokes nothing and a clear is attempted.</li>
     *   <li>A quarantined redemption revokes the successor when the response named one, and a clear is
     *       attempted; a redemption that did not burn the presented token revokes and clears nothing.</li>
     *   <li>A refreshed ID token that fails pipeline validation, an inconsistent refreshed ID token, or a
     *       refused binding check revokes the rotated successor and attempts a clear only when the
     *       authorization server rotated the refresh token; when it did not, nothing is revoked and the
     *       session is left untouched.</li>
     *   <li>A detected reuse revokes the replayed token and then the successor, and a clear is
     *       attempted.</li>
     *   <li>A failure without evidence that the server processed the grant, or a refusal of the requested scope
     *       ({@code invalid_scope}) or of a requested resource ({@code invalid_target}) before any grant was
     *       applied, leaves the session untouched.</li>
     * </ul>
     * The refusals raised inside the exchange are dispatched through the published
     * {@link RefreshDisposition} table rather than a switch of this class's own. The same table decides
     * what a successful exchange owes the session when its result cannot be written:
     * <ul>
     *   <li>The session was removed while the exchange was in flight (the apply found no bundle): the
     *       successor is revoked when the server rotated, otherwise the presented token, and a clear is
     *       attempted; the method then returns empty, and so does it for a joining caller. It returns empty
     *       even when that cleanup fails: an unchecked exception from {@link TokenStore#remove} or from
     *       {@code revocationClient} is contained on this path and logged as {@code TokenSheriffClient-120}, as
     *       a refused revocation is, with the masked session id and the exception class name only, never its
     *       message. A caller that moves a bundle to
     *       a new session id by removing and re-storing it during the refresh sees that token revoked.</li>
     *   <li>The save failed with an unchecked exception other than the binding refusal of
     *       {@link StoredToken#refreshed} (handled as above) and {@link RefreshTokenFamilyRevokedException}
     *       (reuse, handled as above); an {@link IllegalStateException} the {@link TokenStore} throws itself
     *       is such a failure: after a
     *       rotation the successor is revoked, {@code TokenSheriffClient-118} is logged and a clear is
     *       attempted that also removes a stored bundle holding the successor; without a rotation nothing
     *       is revoked or cleared. The save failure is rethrown, subject to the cleanup bound below; when
     *       the cleanup throws, its exception carries the save failure as
     *       {@linkplain Throwable#getSuppressed() suppressed}.</li>
     * </ul>
     * A caller that joined the in-flight refresh receives a {@link JoinedRefreshException} of its own when that
     * refresh failed. Its cause is what the leading caller received, an {@link Error} included;
     * {@link RefreshFlow#classify(Throwable)} answers for that cause.
     * <p>
     * The request names the resource list the session was authorized for
     * ({@link StoredToken#resources()}, {@code CLIENT-36}), and the configured one when none was recorded. This
     * method refreshes the session's own token: a token for a single other resource is obtained through
     * {@link RefreshFlow} by the caller, which must then hand a rotated refresh token back through
     * {@link #applyRefresh} together with an access token the session is to hold.
     * Every revocation is best-effort and is attempted only when the provider advertises a revocation
     * endpoint. A token response that could not be read, or that the token endpoint client refused and that
     * names no refresh token, has no known successor, so its quarantine revokes nothing.
     * What the paths that revoke or clear share is the disposition: the revocations are attempted, then a
     * clear is attempted through the single fail-closed clear. That clear
     * spares a stored bundle whose refresh token is none of this exchange's own, with no recency check:
     * such a bundle, typically a newer grant stored in the meantime, is left in place together with its
     * family. The exchange's own token is the one this refresh presented; the cleanup after a failed save
     * also counts the rotated successor as its own, so a stored bundle holding that successor, left by a
     * save that partly landed, is not spared. For an empty store, or one that cannot be read, a clear is
     * attempted. The compare runs under the session's grant lock, so it is exact against {@link #store}.
     * <p>
     * The refusal or the save failure reaches the caller unchanged only when that cleanup completes. A
     * transport failure of a revocation is swallowed (logged at debug level) and stops neither the next
     * revocation nor the clear, but an unchecked exception from a revocation call, or from
     * {@link TokenStore#remove}, propagates in place of the refusal or the save failure: the clear still runs
     * after the former, while after the latter the bundle and its family stay stored. A refusal that
     * triggers no revocation and no clear is unaffected. The one exception is a session removed while the
     * exchange was in flight: there is no refusal to replace, so such a cleanup failure is contained and the
     * method returns empty, as stated above.
     * <p>
     * This coordinator refreshes plain-bearer sessions; it applies the refreshed material with no
     * {@code cnf} binding, so a sender-constrained stored bundle fails closed (a downgrade rather than
     * a silent bearer refresh) after its token request was sent — sender-constrained refresh is applied
     * through
     * {@link #applyRefresh(String, String, String, String, Instant, ConstraintBinding, String, String)}
     * with the confirmed binding and the refresh token the exchange presented as the base.
     * {@link #refreshBearer} sends no request for such a bundle, and shares this method's single-flight.
     * <p>
     * The refreshed principal is read from the validated refreshed access token and handed to the
     * transform, so a session already bound to a subject refuses a refresh naming a different one.
     *
     * @param sessionId               the opaque session identifier; must not be {@code null} or blank
     * @param metadata                the resolved provider metadata (token + revocation endpoints);
     *                                must not be {@code null}
     * @param refreshFlow             the refresh-token exchange; must not be {@code null}
     * @param revocationClient        the RFC 7009 revocation client used for the best-effort revocations a
     *                                refresh makes when it fails — after a refused exchange (the replayed
     *                                token and successor on reuse, the rotated successor on a quarantine)
     *                                and after a successful exchange whose result could not be written
     *                                (the successor after a failed save, the live token when the session
     *                                was removed in flight). An unchecked exception it throws propagates,
     *                                except on the removed-session path, where it is contained and the
     *                                method returns empty; must not be {@code null}
     * @param idTokenValidationBridge the ID-token validation bridge for the §12.2 consistency check;
     *                                must not be {@code null}
     * @param clientAuthentication    the client authentication to present on revocation; must not be
     *                                {@code null}
     * @return the refreshed stored bundle, or {@link Optional#empty()} when no refreshable bundle is
     *         held, the session was removed while the exchange was in flight, or the call joined an
     *         in-flight {@link #refreshBearer} that declined the bundle: a sender-constrained one, or one whose
     *         refresh token is not the one its caller expected
     * @throws de.cuioss.sheriff.token.commons.error.ClientProtocolException if refresh-token reuse is
     *                               detected (revoking the replayed token and its successor is
     *                               attempted best-effort and a clear of the store is attempted first;
     *                               the exception is preserved only when that cleanup completes
     *                               without an uncaught exception), or if the granted scope is broader
     *                               than requested under the opt-in strict posture
     * @throws de.cuioss.sheriff.token.commons.error.TokenSheriffException if the exchange itself is
     *                               refused — the refreshed access token fails validation, the strict
     *                               scope posture refuses the grant, or the token request fails. When
     *                               the authorization server had already burned the presented token
     *                               the session is quarantined first (revoking the known successor is
     *                               attempted and a clear is attempted; the exception is preserved only
     *                               when that cleanup completes without an uncaught exception);
     *                               when it refused that token as
     *                               invalid without redeeming it ({@code CREDENTIAL_REJECTED}) a clear
     *                               of the store entry and rotation family is attempted without a
     *                               revocation, there being no successor to name; when it redeemed
     *                               without rotating, nothing is revoked or cleared; when nothing shows
     *                               that the server processed the grant
     *                               ({@code PRE_REDEMPTION}) the stored bundle is likewise left
     *                               untouched and the token is kept locally, although the server may
     *                               already have rotated it; and when the server refused the requested
     *                               scope or resource before applying the grant ({@code SCOPE_REFUSED}) the stored
     *                               bundle is left untouched, because no new token was issued and nothing
     *                               shows that this one was rotated
     * @throws TokenValidationException if the refreshed ID token fails the token-validation pipeline
     *                               (signature, {@code iss}, {@code aud}, {@code exp} / {@code iat}).
     *                               When the authorization server had already rotated the refresh token,
     *                               the session is quarantined first — revoking the rotated token is
     *                               attempted best-effort (RFC 7009, only when the provider advertises a
     *                               revocation endpoint) and a clear of the store entry and rotation
     *                               family is attempted — so the caller must re-authenticate rather than
     *                               retry; the original exception is then rethrown unchanged only when
     *                               that cleanup completes without an uncaught exception (an unchecked
     *                               exception from a revocation call, or from the store's removal,
     *                               propagates in its place). When it had not rotated, nothing is
     *                               revoked or cleared, the original exception is rethrown unchanged and
     *                               the stored bundle stays usable
     * @throws IllegalStateException if the refreshed ID token is inconsistent with the refreshed
     *                               access token, or if the refreshed access token names a principal
     *                               other than the one the session is bound to. When the authorization
     *                               server had already rotated the refresh token, the session is
     *                               quarantined first — revoking the rotated token is attempted
     *                               best-effort (RFC 7009, only when the provider advertises a
     *                               revocation endpoint) and a clear of the store entry and rotation
     *                               family is attempted — so the caller must re-authenticate rather than
     *                               retry, and the exception is preserved only when that cleanup
     *                               completes without an uncaught exception; when it had not rotated,
     *                               nothing is revoked or cleared and the stored bundle stays usable.
     *                               An {@code IllegalStateException} the token store throws while saving
     *                               the refreshed bundle is not such a refusal: it is a failed save and is
     *                               handled as one (see above)
     * @throws JoinedRefreshException if this call joined a refresh another caller led, and that refresh
     *                               failed; every exception above reaches such a caller as the cause of this
     *                               one
     */
    public Optional<StoredToken> refresh(String sessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication) {
        return refreshSingleFlight(sessionId, metadata, refreshFlow, revocationClient, idTokenValidationBridge,
                clientAuthentication, Presentable.ANY);
    }

    /**
     * Drives the refresh {@link #refresh} drives, for a plain-bearer bundle only.
     * <p>
     * <strong>A sender-constrained bundle is declined in the capture step.</strong> The read of the held
     * bundle under the session's grant lock — the read whose refresh token the exchange would present —
     * declines a bundle whose {@link StoredToken#constraintBinding()} is not {@code null}. The method then
     * returns empty, sends no token request, and leaves the store entry and the rotation family as that
     * read found them. The check and the presented token come from the same read, so a sender-constrained
     * bundle stored after the caller's own check of the bundle is still declined. A bearer bundle is refreshed
     * exactly as {@link #refresh} refreshes it, with every refusal, write outcome and revocation documented
     * there.
     * <p>
     * <strong>One single-flight for both methods.</strong> This method and {@link #refresh} share one
     * per-session in-flight map. A caller of either that finds a refresh of the session in flight joins it
     * and receives its result, whichever method started it, and sends no token request of its own:
     * <ul>
     *   <li>a caller of this method that joins a {@link #refresh} receives that refresh's result or failure
     *       — for a sender-constrained bundle the request that refresh sent and the binding refusal it then
     *       raised;</li>
     *   <li>a caller of {@link #refresh} that joins this method receives empty when this method declined the
     *       bundle, also when it did because another refresh token was expected, and otherwise the result or failure of the bearer refresh.</li>
     * </ul>
     *
     * @param sessionId               the opaque session identifier; must not be {@code null} or blank
     * @param metadata                the resolved provider metadata; must not be {@code null}
     * @param refreshFlow             the refresh-token exchange; must not be {@code null}
     * @param revocationClient        the RFC 7009 revocation client, used as {@link #refresh} uses it; must
     *                                not be {@code null}
     * @param idTokenValidationBridge the ID-token validation bridge; must not be {@code null}
     * @param clientAuthentication    the client authentication to present on revocation; must not be
     *                                {@code null}
     * @return the refreshed stored bundle; or {@link Optional#empty()} when the held bundle is
     *         sender-constrained, when no refreshable bundle is held, or when the session was removed while
     *         the exchange was in flight
     * @throws RuntimeException every exception {@link #refresh} documents, under the same conditions
     * @since 1.0
     */
    public Optional<StoredToken> refreshBearer(String sessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication) {
        return refreshSingleFlight(sessionId, metadata, refreshFlow, revocationClient, idTokenValidationBridge,
                clientAuthentication, Presentable.BEARER);
    }

    /**
     * Drives the refresh {@link #refreshBearer(String, ProviderMetadata, RefreshFlow, RevocationClient,
     * IdTokenValidationBridge, ClientAuthentication)} drives, but only for the grant the caller expects.
     * <p>
     * A caller that read the session's bundle, decided that it is due and then asks for the refresh names the
     * refresh token it read. When the session holds another one by the time the exchange would present it —
     * a step-up or a new login stored a newer grant in between — that grant is left alone: no request is sent,
     * nothing is written and the method returns empty. The comparison is made on the very read whose refresh
     * token the exchange would present, so no grant stored after the caller's own read is ever presented.
     * <p>
     * A call that finds a refresh of the session in flight joins it, whichever grant that refresh presented,
     * and receives its result.
     *
     * @param sessionId               the opaque session identifier; must not be {@code null} or blank
     * @param metadata                the resolved provider metadata; must not be {@code null}
     * @param refreshFlow             the refresh-token exchange; must not be {@code null}
     * @param revocationClient        the RFC 7009 revocation client, used as {@link #refresh} uses it; must
     *                                not be {@code null}
     * @param idTokenValidationBridge the ID-token validation bridge; must not be {@code null}
     * @param clientAuthentication    the client authentication to present on revocation; must not be
     *                                {@code null}
     * @param expectedRefreshToken    the refresh token of the grant to refresh; must not be {@code null}
     * @return the refreshed stored bundle; or {@link Optional#empty()} when the session holds another refresh
     *         token than the expected one, and in every case the method without the parameter returns empty
     * @throws RuntimeException every exception {@link #refresh} documents, under the same conditions
     * @since 1.0
     */
    public Optional<StoredToken> refreshBearer(String sessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication,
            String expectedRefreshToken) {
        Objects.requireNonNull(expectedRefreshToken, "expectedRefreshToken must not be null");
        return refreshSingleFlight(sessionId, metadata, refreshFlow, revocationClient, idTokenValidationBridge,
                clientAuthentication, new Presentable(true, expectedRefreshToken));
    }

    /**
     * The single-flight both {@link #refresh} and {@link #refreshBearer} run: one in-flight entry per
     * session, joined by every caller of either method while it is installed.
     *
     * @param presentable which held bundle the capture admits
     */
    private Optional<StoredToken> refreshSingleFlight(String sessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication,
            Presentable presentable) {
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(refreshFlow, "refreshFlow must not be null");
        Objects.requireNonNull(revocationClient, "revocationClient must not be null");
        Objects.requireNonNull(idTokenValidationBridge, "idTokenValidationBridge must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");

        CompletableFuture<Optional<StoredToken>> mine = new CompletableFuture<>();
        CompletableFuture<Optional<StoredToken>> alreadyInFlight = inFlight.putIfAbsent(sessionId, mine);
        if (alreadyInFlight != null) {
            onSingleFlightJoin(sessionId);
            return awaitInFlight(alreadyInFlight);
        }
        // The exchange runs as a task on this thread, which records whatever it throws — an Error included —
        // so that a joining caller, blocked on the shared future, always learns how it ended.
        FutureTask<Optional<StoredToken>> exchange = new FutureTask<>(() -> doRefresh(sessionId, metadata,
                refreshFlow, revocationClient, idTokenValidationBridge, clientAuthentication, presentable));
        try {
            exchange.run();
        } finally {
            if (exchange.state() == Future.State.SUCCESS) {
                mine.complete(exchange.resultNow());
            } else {
                mine.completeExceptionally(exchange.exceptionNow());
            }
            inFlight.remove(sessionId, mine);
        }
        if (exchange.state() == Future.State.SUCCESS) {
            return exchange.resultNow();
        }
        throw asRaised(exchange.exceptionNow());
    }

    /**
     * The leading caller's failure, to be thrown as it was raised.
     *
     * @throws Error the failure itself, when it is one
     */
    private static RuntimeException asRaised(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        // Nothing the exchange calls declares a checked exception; a custom TokenStore can still throw one
        // undeclared, which is wrapped the way the JDK wraps it.
        return failure instanceof RuntimeException raised ? raised : new UndeclaredThrowableException(failure);
    }

    /**
     * Observation point reached by a caller that has just <em>joined</em> an in-flight rotation — its
     * {@code putIfAbsent} returned the leading caller's future — and is about to block on that future.
     * The default implementation does nothing.
     * <p>
     * <strong>This hook is deliberately not dead code, and must not be removed as such.</strong> It
     * exists so the single-flight invariant ("a concurrent caller joins the one rotation rather than
     * redeeming the refresh token a second time") is <em>testable</em> without a timing assumption. The
     * join path touches no collaborator a test can decorate: it reads the map and waits. Every signal
     * available from outside — the leading caller reaching the token endpoint, the leading caller
     * reaching the store — is a proxy that fires strictly <em>before</em> the join and therefore leaves
     * a window in which the leading caller can finish and release its entry, letting the joining caller
     * start a second redemption and turning the test flaky. Announcing the join itself, at the only
     * point where "this caller has joined" is a fact rather than a prediction, closes that window with
     * a real happens-before edge: the joining caller already holds the leading caller's future when the
     * signal fires, so the rotation it joins cannot be missed no matter how the two threads are
     * scheduled afterwards.
     * <p>
     * It carries no production behaviour and no production subclass overrides it. Implementations must
     * not throw and must not block indefinitely — this runs on the joining caller's thread, inside the
     * public {@link #refresh} or {@link #refreshBearer} call.
     *
     * @param sessionId the session whose in-flight rotation was joined; never {@code null}
     */
    protected void onSingleFlightJoin(String sessionId) {
        // No-op by default: see the Javadoc above for why this observation point exists.
    }

    /**
     * Reads the session's held refresh token and captures its rotation family as one consistent pair.
     * <p>
     * Each read-and-capture attempt runs under the session's grant lock, so it never observes a
     * {@link #store} or {@link #applyRefresh} half applied. The store and the family map are nevertheless
     * two slots, and writers that do not take that lock — a {@link TokenStore} shared with another node,
     * or anything else that writes the store directly — can still be seen half applied in either order.
     * Either way a mismatched pair would make the exchange's rotation look like reuse and destroy the
     * session the user just established:
     * <ul>
     *   <li><strong>The grant is stored but its family is not reseeded yet.</strong> The read token is one
     *       the family has never heard of. That is the signature of a new grant, so the capture adopts it
     *       exactly as {@link #store} would — one atomic {@code compute} over the same
     *       {@link #familyForGrant} rule — and a later {@code store} finds the token already current.</li>
     *   <li><strong>The family is reseeded after the token was read.</strong> The family no longer holds
     *       the read token as its current one, so the store is read again, up to
     *       {@value #MAX_CAPTURE_ATTEMPTS} times.</li>
     * </ul>
     * A token the family has genuinely superseded — a stale re-store — is neither adopted nor current
     * after any re-read, so it falls through to reuse detection exactly as before once the bound is
     * spent. The adoption applies exactly the {@link #familyForGrant} rule {@link #store} applies, so it
     * never treats a token the family knows as superseded as a new grant.
     * <p>
     * The grant lock is taken per attempt and released before the exchange; this method never calls
     * {@link #applyRefresh} while holding it, which keeps the lock order documented on
     * {@link #grantLocks} acyclic.
     *
     * @param presentable which held bundle an attempt admits
     * @return the presented token with its family, or {@link Optional#empty()} when the session holds no
     *         refresh token, or when an attempt read a bundle {@code presentable} does not admit
     */
    private Optional<HeldRefresh> captureHeldRefresh(String sessionId, Presentable presentable) {
        ReentrantLock grantLock = grantLockFor(sessionId);
        HeldRefresh capture = null;
        for (int attempt = 0; attempt < MAX_CAPTURE_ATTEMPTS; attempt++) {
            grantLock.lock();
            try {
                Optional<HeldRefresh> attemptCapture = captureOnce(sessionId, presentable);
                if (attemptCapture.isEmpty()) {
                    return Optional.empty();
                }
                capture = attemptCapture.get();
            } finally {
                grantLock.unlock();
            }
            if (capture.family().isCurrent(capture.presentedRefreshToken())) {
                break;
            }
        }
        return Optional.ofNullable(capture);
    }

    /**
     * One read-and-capture attempt of {@link #captureHeldRefresh}; the caller holds the session's grant
     * lock.
     *
     * @return the held token paired with its (possibly adopted) family, or {@link Optional#empty()} when
     *         the session holds no refresh token, or when {@code presentable} does not admit the held bundle;
     *         the family is not touched then
     */
    private Optional<HeldRefresh> captureOnce(String sessionId, Presentable presentable) {
        Optional<StoredToken> held = tokenStore.retrieve(sessionId);
        if (held.isEmpty()) {
            return Optional.empty();
        }
        if (!presentable.admits(held.get())) {
            // Declined on the very read whose refresh token the exchange would present, before the family
            // is touched: refreshBearer sends no request for a sender-constrained bundle, nor for another
            // grant than the one its caller expects.
            return Optional.empty();
        }
        String presentedRefreshToken = held.get().refreshToken();
        if (presentedRefreshToken == null || presentedRefreshToken.isBlank()) {
            return Optional.empty();
        }
        RefreshTokenFamily family = families.compute(sessionId,
                (key, existing) -> familyForGrant(existing, presentedRefreshToken));
        return Optional.of(new HeldRefresh(presentedRefreshToken, family, held.get().resources()));
    }

    private Optional<StoredToken> doRefresh(String sessionId, ProviderMetadata metadata,
            RefreshFlow refreshFlow, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication,
            Presentable presentable) {
        // The family is captured BEFORE the exchange and the rotation below runs on this instance. A
        // re-login that lands while the exchange is in flight installs a reseeded successor in the map
        // rather than mutating this instance, so it cannot turn the in-flight rotation into a false
        // reuse; the compare-and-set apply below then yields to that newer grant.
        Optional<HeldRefresh> capture = captureHeldRefresh(sessionId, presentable);
        if (capture.isEmpty()) {
            return Optional.empty();
        }
        String presentedRefreshToken = capture.get().presentedRefreshToken();
        RefreshTokenFamily family = capture.get().family();

        RotationResult rotation;
        try {
            // The list the session was authorized for, which may differ from the configured one (CLIENT-36)
            List<String> resources = capture.get().resources();
            rotation = resources == null ? refreshFlow.refresh(metadata, presentedRefreshToken)
                    : refreshFlow.refreshForResources(metadata, presentedRefreshToken, resources);
        } catch (TokenSheriffException refusedExchange) {
            handleRefusedExchange(refusedExchange, sessionId, presentedRefreshToken, metadata,
                    revocationClient, clientAuthentication);
            // The rethrow stays at the call site: doRefresh's callers rely on the refusal propagating
            // out of the exchange, and the helper only decides the session disposition. It is rethrown
            // unchanged only when the disposition above completes: an unchecked exception from a
            // revocation call or from TokenStore.remove replaces it, and a refusal that triggers no
            // cleanup is unaffected.
            throw refusedExchange;
        }

        // The ID token is verified before the family is advanced, and the family is advanced before the
        // apply; each step's refusal path is kept with its step in the helper it calls.
        String refreshedIdToken = verifyRefreshedIdToken(sessionId, presentedRefreshToken, rotation, metadata,
                revocationClient, idTokenValidationBridge, clientAuthentication);
        advanceFamily(family, sessionId, presentedRefreshToken, rotation, metadata, revocationClient,
                clientAuthentication);
        Optional<StoredToken> applied = applyRotation(sessionId, presentedRefreshToken, rotation, refreshedIdToken,
                metadata, revocationClient, clientAuthentication);
        if (applied.isEmpty()) {
            // The exchange succeeded but the store held no bundle to apply it to: the session was removed
            // while the exchange was in flight. A newer grant the compare-and-set yielded to is returned,
            // not empty, so it never reaches this branch. The clear compares the presented token only,
            // so a grant stored after the apply is still spared.
            disposeTerminatedSession(sessionId, presentedRefreshToken, rotatedSuccessor(rotation), metadata,
                    revocationClient, clientAuthentication);
            return applied;
        }
        if (rotation.rotated()
                && !rotation.refreshToken().equals(applied.get().refreshToken())) {
            revokeOrphanedSuccessor(sessionId, metadata, rotation.refreshToken(), revocationClient,
                    clientAuthentication);
        }
        return applied;
    }

    /**
     * Verifies the refreshed ID token of a successful exchange through {@link RefreshResultVerifier} and,
     * on a refusal, quarantines the session when the exchange rotated the refresh token before the carried
     * original refusal is rethrown. The family has not been advanced when this runs.
     *
     * @return the refreshed ID token, or {@code null} when the exchange returned none
     */
    private @Nullable String verifyRefreshedIdToken(String sessionId, String presentedRefreshToken,
            RotationResult rotation, ProviderMetadata metadata, RevocationClient revocationClient,
            IdTokenValidationBridge idTokenValidationBridge, ClientAuthentication clientAuthentication) {
        // The refreshed ID token is checked BEFORE the family is advanced, so a refusal here can never
        // leave a half-applied rotation behind. The check is the public RefreshResultVerifier, with no
        // bound subject: the subject binding keeps running in StoredToken.refreshed inside the atomic
        // store transform applyRotation runs (ADR-0007). Two refusals are possible, each carried by the verifier: the
        // ID token fails the validation pipeline (signature, iss, aud, exp / iat — a
        // RedeemedValidationRefusalException carrying the bridge's TokenValidationException), or it
        // validates but is inconsistent with the refreshed access token (OIDC Core §12.2 — a
        // RedeemedIdentityRefusalException carrying an IllegalStateException). Both are treated alike,
        // and the carried original is what is rethrown, so callers see exactly the exception they saw
        // before the verifier existed. What the refusal must do next depends on
        // whether the AS rotated: when it did not, the presented refresh token is still valid, so the
        // refusal propagates with the family and the store left untouched. When it did, the AS has
        // already burned the presented token, so keeping it would leave the session holding a dead
        // credential — the same defect the post-transform quarantine in applyRotation closes. The session is
        // therefore quarantined fail-closed on the rotated successor. The family has not been advanced
        // at this point, and quarantineRejectedRotation does not assume it was: it attempts to revoke the
        // rotated token (only when the provider advertises a revocation endpoint) and attempts to clear
        // both the store entry and the family whether or not the family advanced. When the AS did not
        // rotate, nothing runs and the original refusal is rethrown unchanged. When it did, the original
        // refusal is rethrown unchanged only if that cleanup completes: an unchecked exception from a
        // revocation call or from TokenStore.remove replaces it.
        try {
            return RefreshResultVerifier.verify(rotation, idTokenValidationBridge, null);
        } catch (RedeemedValidationRefusalException | RedeemedIdentityRefusalException refusedIdToken) {
            if (rotation.rotated()) {
                quarantineRejectedRotation(sessionId, presentedRefreshToken, metadata, rotation.refreshToken(),
                        revocationClient, clientAuthentication);
            }
            throw carriedRefusal(refusedIdToken);
        }
    }

    /**
     * Advances the captured rotation family to the rotated successor when the exchange rotated the refresh
     * token, and does nothing when it did not. A refusal of the advance is reuse: the reused family is
     * revoked and cleared through {@link #revokeReusedFamily} and the refusal is rethrown.
     */
    private void advanceFamily(RefreshTokenFamily family, String sessionId, String presentedRefreshToken,
            RotationResult rotation, ProviderMetadata metadata, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        if (rotation.rotated()) {
            try {
                family.rotate(presentedRefreshToken, rotation.refreshToken());
            } catch (ClientProtocolException reuse) {
                // The catch stays on the supertype: RefreshTokenFamilyRevokedException is a
                // ClientProtocolException, so this keeps holding, and nothing else rotate can raise is
                // one. The successor is read from the rotation this exchange actually produced, not from
                // the refusal, so the revoked credential is one the AS demonstrably issued here.
                revokeReusedFamily(sessionId, metadata, presentedRefreshToken, rotation.refreshToken(),
                        revocationClient, clientAuthentication);
                throw reuse;
            }
        }
    }

    /**
     * Applies a verified rotation to the session through {@link #applyRefresh}, as a compare-and-set
     * against the presented refresh token, and handles the three ways the apply can fail: the binding
     * refusal (quarantine when the exchange rotated), the family's reuse refusal (revoke the reused family)
     * and any other unchecked failure, which is a failed save carried out through the
     * {@link RefreshDisposition} table. Each failure is rethrown, unless the cleanup replaces it.
     *
     * @return the applied bundle, the newer grant the compare-and-set yielded to, or
     *         {@link Optional#empty()} when the session was removed while the exchange was in flight
     */
    private Optional<StoredToken> applyRotation(String sessionId, String presentedRefreshToken,
            RotationResult rotation, @Nullable String refreshedIdToken, ProviderMetadata metadata,
            RevocationClient revocationClient, ClientAuthentication clientAuthentication) {
        Instant refreshedExpiry = rotation.accessTokenExpiresInSeconds() > 0
                ? Instant.now().plusSeconds(rotation.accessTokenExpiresInSeconds())
                : null;

        // The principal the refreshed access token names, handed to the transform so a session already
        // bound to a subject refuses a refresh that names a different one. It is read from the same
        // validated access token the §12.2 consistency check in verifyRefreshedIdToken uses.
        String refreshedSubject = rotation.accessToken().getSubject().orElse(null);

        // When the store write below is refused — the identity or sender-constraint binding check
        // inside the atomic transform rejects this refresh — the store keeps the pre-refresh token
        // untouched. If the AS rotated, that pre-refresh token has nonetheless been burned server-side,
        // so the session is quarantined fail-closed rather than left holding a dead credential. If the
        // AS did not rotate, the presented token is still valid and the untouched store entry needs no
        // further action.
        //
        // The apply goes through the public, overridable applyRefresh (ADR-0006) and is a
        // compare-and-set against the presented token, passed as the base: its atomic transform writes
        // only while the store still holds presentedRefreshToken. The family was already rotated by
        // advanceFamily, so applyRefresh's own advance is a no-op here and never double-advances.
        try {
            return applyRefresh(sessionId, presentedRefreshToken, rotation.accessToken().getRawToken(),
                    rotation.refreshToken(), refreshedExpiry, null, refreshedSubject, refreshedIdToken);
        } catch (BindingRefusalException rejected) {
            // Only the binding refusal StoredToken.refreshed raises inside the atomic transform. Any
            // other IllegalStateException — a custom TokenStore may throw one for a closed connection,
            // possibly after the bundle was written — is a failed save and is handled below.
            if (rotation.rotated()) {
                quarantineRejectedRotation(sessionId, presentedRefreshToken, metadata, rotation.refreshToken(),
                        revocationClient, clientAuthentication);
            }
            throw rejected;
        } catch (RefreshTokenFamilyRevokedException reuse) {
            // applyRefresh's own family advance refused the redemption as a replay (a stale re-store of a
            // superseded token landed during the exchange). That is reuse, not a failed save, so it takes
            // the reuse path and no row of the disposition table. applyRefresh has already cleared the
            // session and, having no revocation client, leaves revoking to this caller.
            revokeReusedFamily(sessionId, metadata, presentedRefreshToken, rotatedSuccessor(rotation),
                    revocationClient, clientAuthentication);
            throw reuse;
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException persistFailure) {
            // Deliberate broad catch: applyRefresh is public and overridable and writes through the
            // TokenStore SPI, whose update declares no throws, so any other unchecked failure is a failed
            // save — an IllegalStateException from the store included. Only the binding refusal and the
            // family refusal, which is reuse, are handled above. The table decides what the unwritten
            // result owes the session; the failure itself is rethrown.
            RefreshDisposition.WriteOutcome persistFailed =
                    RefreshDisposition.WriteOutcome.persistFailed(rotatedSuccessor(rotation));
            try {
                applyDisposition(persistFailed.kind().name(), RefreshDisposition.dispose(persistFailed), sessionId,
                        presentedRefreshToken,
                        ownRefreshTokens(presentedRefreshToken, persistFailed.rotatedSuccessor()),
                        new Revocation(metadata, revocationClient, clientAuthentication));
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException cleanupFailure) {
                // The cleanup failure replaces the save failure, as on every other path; attaching the
                // save failure keeps the original cause of the failed save from being lost. A store that
                // rethrows one instance on both calls cannot suppress an exception into itself.
                if (cleanupFailure != persistFailure) {
                    cleanupFailure.addSuppressed(persistFailure);
                }
                throw cleanupFailure;
            }
            throw persistFailure;
        }
    }

    /**
     * Carries out the table row for a session removed while its exchange was in flight: revokes the live
     * refresh token best effort and attempts the fail-closed clear.
     * <p>
     * <strong>A cleanup failure is contained here, on this path only.</strong> {@link #refresh} returns
     * empty for a removed session, so an unchecked exception from {@link TokenStore#remove} or from an
     * overriding {@link RevocationClient#revoke} must not escape in its place: the session the caller asked
     * about is gone either way. The failure is logged as {@code TokenSheriffClient-120}, as is a revocation
     * that failed: either can leave a live refresh token behind that no session holds any more, and nothing else
     * reports it. The record carries the masked session id and the exception
     * class name only — never its message or the throwable, because a custom store or client may put a
     * token in either. Every other path lets a cleanup failure propagate.
     *
     * @param sessionId             the session that was removed; never {@code null}
     * @param presentedRefreshToken the refresh token the exchange presented; never {@code null}
     * @param rotatedSuccessor      the successor the authorization server rotated to, or {@code null} when
     *                              it did not rotate
     * @param metadata              the provider metadata used for the revocation call; never {@code null}
     * @param revocationClient      the client used for best-effort revocation; never {@code null}
     * @param clientAuthentication  the authentication presented on the revocation call; never {@code null}
     */
    private void disposeTerminatedSession(String sessionId, String presentedRefreshToken,
            @Nullable String rotatedSuccessor, ProviderMetadata metadata, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        try {
            RefreshDisposition.WriteOutcome terminated =
                    RefreshDisposition.WriteOutcome.sessionTerminated(rotatedSuccessor);
            applyDisposition(terminated.kind().name(), RefreshDisposition.dispose(terminated), sessionId,
                    presentedRefreshToken, List.of(presentedRefreshToken),
                    new Revocation(metadata, revocationClient, clientAuthentication))
                    .ifPresent(failureClassName -> LOGGER.warn(
                            ClientLogMessages.WARN.REMOVED_SESSION_CLEANUP_FAILED, maskSessionId(sessionId),
                            failureClassName));
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException cleanupFailure) {
            // Deliberate broad catch: TokenStore.remove and an overriding RevocationClient.revoke declare no
            // unchecked type to narrow against. Only the class name is logged; see the Javadoc above.
            LOGGER.warn(ClientLogMessages.WARN.REMOVED_SESSION_CLEANUP_FAILED, maskSessionId(sessionId),
                    cleanupFailure.getClass().getName());
        }
    }

    /**
     * Revokes the rotated successor of an in-flight refresh that yielded to a newer grant: a re-login
     * stored that grant while the exchange was in flight, so the compare-and-set apply discarded the
     * exchange's result and nothing holds the successor any more. It is still a live credential at the
     * authorization server, so revoking it is attempted best-effort (RFC 7009; only when the provider
     * advertises a revocation endpoint, and the request may fail). Neither the store nor the family is
     * touched — they belong to the newer grant, which this refresh must not disturb.
     */
    private void revokeOrphanedSuccessor(String sessionId, ProviderMetadata metadata, String orphanedSuccessor,
            RevocationClient revocationClient, ClientAuthentication clientAuthentication) {
        LOGGER.debug("Refresh for session %s yielded to a newer grant; revoking the orphaned successor",
                maskSessionId(sessionId));
        // Best-effort: the newer grant is already in place and must be returned regardless.
        metadata.getRevocationEndpoint().ifPresent(endpoint -> revokeBestEffort(endpoint, orphanedSuccessor,
                revocationClient, clientAuthentication));
    }

    /**
     * Decides what a refusal raised <em>inside</em> the token exchange does to the session.
     * <p>
     * A refusal raised INSIDE the exchange reaches the caller before any {@code RotationResult} exists,
     * so rotation cannot be read off a result here. {@link RefreshFlow#classify} is the single place the
     * four situations are told apart, and {@link RefreshDisposition#dispose(RefreshFailureClassification)}
     * is the single place each is given its row: kept or ended, which token is revoked, what is logged.
     * That dispatch is an exhaustive switch expression, so a further {@code Kind} does not compile until
     * the table gives it a row. This method only carries the row out through {@link #applyDisposition}.
     * <p>
     * This method decides the disposition only; it never rethrows the refusal. The refusal is rethrown by
     * the caller so the control-flow contract {@code doRefresh}'s callers rely on stays unchanged. That
     * rethrow is reached only when the disposition completes: an unchecked exception from a revocation
     * call or from {@link TokenStore#remove} propagates out of this method and replaces the refusal.
     * <p>
     * This is not the one dispatch for every refusal after redemption. It covers refusals raised inside
     * the exchange only. A refreshed ID token that fails pipeline validation or is inconsistent, or a
     * binding check that refuses the apply, is handled in the catches of {@link #verifyRefreshedIdToken}
     * and {@link #applyRotation}, which call {@link #quarantineRejectedRotation} only when the exchange
     * rotated the refresh token and otherwise leave the session untouched; a detected reuse is handled by
     * {@link #revokeReusedFamily}. What the
     * paths share is the disposition they end in, {@link #revokeAndClearFailClosed} and then
     * {@link #clearUnlessNewerGrant}.
     *
     * @param refusedExchange       the refusal the exchange raised; never {@code null}
     * @param sessionId             the session whose disposition is being decided; never {@code null}
     * @param presentedRefreshToken the refresh token the refused exchange presented; a fail-closed clear
     *                              spares a stored bundle whose refresh token differs from it. Never {@code null}
     * @param metadata              the provider metadata used for any revocation call; never {@code null}
     * @param revocationClient      the client used for best-effort revocation; never {@code null}
     * @param clientAuthentication  the authentication presented on a revocation call; never {@code null}
     */
    private void handleRefusedExchange(TokenSheriffException refusedExchange, String sessionId,
            String presentedRefreshToken, ProviderMetadata metadata, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        RefreshFailureClassification classification = RefreshFlow.classify(refusedExchange);
        applyDisposition(classification.kind().name(), RefreshDisposition.dispose(classification), sessionId,
                presentedRefreshToken, List.of(presentedRefreshToken),
                new Revocation(metadata, revocationClient, clientAuthentication));
    }

    /**
     * Carries out one row of the published {@link RefreshDisposition} table: logs the row's record, and
     * when the row ends the session attempts the revocation the row names (best effort) and then the
     * fail-closed clear through {@link #revokeAndClearFailClosed}. A row that keeps the session revokes
     * nothing and clears nothing — the table has no row that keeps a session while revoking one of its
     * tokens.
     *
     * @param situation             the name of the classification kind or write outcome the row was selected
     *                              for, which tells the rows that keep the session apart in the log; never
     *                              {@code null}
     * @param disposition           the row to carry out; never {@code null}
     * @param sessionId             the session the row applies to; never {@code null}
     * @param presentedRefreshToken the refresh token the exchange presented, from which the row derives
     *                              the token to revoke; never {@code null}
     * @param ownRefreshTokens      the refresh tokens the clear treats as this exchange's own: a stored
     *                              bundle holding any other token is spared; never {@code null} or empty
     * @param revocation            what a revocation call needs; never {@code null}
     * @return the class name of a revocation failure that was swallowed, as {@link #revokeAndClearFailClosed}
     *         returns it
     */
    private Optional<String> applyDisposition(String situation, RefreshDisposition disposition, String sessionId,
            String presentedRefreshToken, List<String> ownRefreshTokens, Revocation revocation) {
        switch (disposition.logLevel()) {
            case WARN -> {
                LogRecord warnRecord = disposition.logRecord().orElseThrow();
                LOGGER.warn(warnRecord, maskSessionId(sessionId));
            }
            case DEBUG -> LOGGER.debug("Refresh disposition for session %s after %s: %s", maskSessionId(sessionId),
                    situation, disposition);
            case NONE -> {
                // The row is silent: a redemption that did not rotate leaves a usable session behind.
            }
        }
        if (disposition.sessionFate() == RefreshDisposition.SessionFate.ENDED) {
            return revokeAndClearFailClosed(sessionId, ownRefreshTokens, revocation.metadata(),
                    revocationTargets(disposition.tokenToRevoke(presentedRefreshToken).orElse(null)),
                    revocation.client(), revocation.authentication());
        }
        return Optional.empty();
    }

    /** What an RFC 7009 revocation call needs: the endpoint's metadata, the client and its authentication. */
    private record Revocation(ProviderMetadata metadata, RevocationClient client,
    ClientAuthentication authentication) {
    }

    /**
     * @return the rotated successor of {@code rotation}, or {@code null} when the authorization server did
     *         not rotate the refresh token
     */
    private static @Nullable String rotatedSuccessor(RotationResult rotation) {
        return rotation.rotated() ? rotation.refreshToken() : null;
    }

    /**
     * @return the refresh tokens a clear after a failed save treats as this exchange's own: the presented
     *         token and, when the authorization server rotated, the successor a partly landed save may
     *         have stored
     */
    private static List<String> ownRefreshTokens(String presentedRefreshToken, @Nullable String rotatedSuccessor) {
        return rotatedSuccessor == null
                ? List.of(presentedRefreshToken)
                : List.of(presentedRefreshToken, rotatedSuccessor);
    }

    /**
     * Fails a session closed after the rotation family refused the redemption as a replay.
     * <p>
     * <strong>Revocation of both credentials is attempted, in this order.</strong> The replayed token is
     * named first:
     * it is the credential the authorization server's own reuse detection keys on, so on a server that
     * revokes family-wide (OAuth 2.0 Security BCP §4.14.2) naming it is what kills the whole family. The
     * successor is named second because a server that does <em>not</em> revoke family-wide has just
     * issued it as a live credential on the very exchange this client is refusing — revoking only the
     * replayed token would leave that successor valid until it expired, which is the disposition
     * ADR-0010 assigns to a refusal raised after redemption. Each revocation is independent
     * and best-effort (attempted only when the provider advertises a revocation endpoint), so a transport
     * failure of the first does not stop the second.
     */
    private void revokeReusedFamily(String sessionId, ProviderMetadata metadata, String reusedToken,
            @Nullable String rotatedSuccessor, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        LOGGER.warn(ClientLogMessages.WARN.REFRESH_REUSE_REVOCATION, maskSessionId(sessionId));
        List<String> revocationTargets = rotatedSuccessor == null
                ? List.of(reusedToken)
                : List.of(reusedToken, rotatedSuccessor);
        revokeAndClearFailClosed(sessionId, List.of(reusedToken), metadata, revocationTargets, revocationClient,
                clientAuthentication);
    }

    /**
     * Fails a session closed after the authorization server rotated the refresh token but the client
     * then refused the redemption — because the refreshed ID token fails the token-validation pipeline,
     * because it is inconsistent with the refreshed access token (OIDC Core §12.2), or because the atomic
     * store transform rejected an identity or sender-constraint binding mismatch.
     * <p>
     * By the time any of these refusals fires, the AS has already issued {@code rotatedToken} and invalidated
     * the token this client presented, so there is no usable credential left to keep: restoring the
     * presented token would only hand the caller one the AS has burned. The refusal is a security event
     * on a token the AS just minted, so revoking the rotated token at the AS is attempted (RFC 7009,
     * best-effort: only when the provider advertises a revocation endpoint, and the request may fail)
     * and a clear of both the store entry and the rotation family is attempted, forcing
     * re-authentication unless the clear spares a stored bundle with a different refresh token,
     * typically a newer grant ({@link #clearUnlessNewerGrant}). Callers reach this method only when the
     * exchange rotated the refresh token; a refusal after a non-rotating redemption never gets here.
     * <p>
     * These three causes are not the complete set of causes of the {@code TokenSheriffClient-112}
     * warning this method logs: the {@link RefreshDisposition} rows for a rotated redemption refused
     * inside the token exchange log it too. {@code LogMessages.adoc} lists the complete set.
     */
    private void quarantineRejectedRotation(String sessionId, String presentedRefreshToken,
            ProviderMetadata metadata, String rotatedToken, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        LOGGER.warn(ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE, maskSessionId(sessionId));
        revokeAndClearFailClosed(sessionId, List.of(presentedRefreshToken), metadata, revocationTargets(rotatedToken),
                revocationClient, clientAuthentication);
    }

    /**
     * @return the revocation targets for a single, possibly unknown credential: the token when one is
     *         known, and an empty list when it is {@code null}, which means there is nothing to name in
     *         a revocation
     */
    private static List<String> revocationTargets(@Nullable String token) {
        return token == null ? List.of() : List.of(token);
    }

    /**
     * Attempts to revoke every named credential at the authorization server (best-effort, in the given
     * order, and only when the provider advertises a revocation endpoint) and then fails the session
     * closed through {@link #clearUnlessNewerGrant}, so the client-side clear runs whether or not the
     * AS revocations succeed. An empty list means no revocable credential is known — the clear still runs,
     * and nothing is attempted.
     * <p>
     * Each revocation is attempted independently: a {@link TransportException} from one does not stop
     * the next, because the targets are separate credentials and skipping the rest would leave a live
     * one behind over an unrelated failure. The revocations run before, and outside, the session's grant
     * lock the clear takes, so no HTTP call is made while the lock is held.
     * <p>
     * Only a {@link TransportException} is swallowed. An unchecked exception from a revocation call
     * propagates after the clear has run, and one from {@link TokenStore#remove} propagates out of the
     * clear; either replaces the failure the caller was about to rethrow. Only
     * {@link #disposeTerminatedSession}, which has no failure to rethrow, contains it.
     *
     * @return the class name of the last swallowed {@link TransportException}, or {@link Optional#empty()} when
     *         no revocation failed
     */
    private Optional<String> revokeAndClearFailClosed(String sessionId, List<String> ownRefreshTokens,
            ProviderMetadata metadata, List<String> revocationTargets, RevocationClient revocationClient,
            ClientAuthentication clientAuthentication) {
        List<String> failures = new ArrayList<>();
        try {
            Optional<String> endpoint = metadata.getRevocationEndpoint();
            if (endpoint.isPresent()) {
                for (String token : revocationTargets) {
                    revokeBestEffort(endpoint.get(), token, revocationClient, clientAuthentication)
                            .ifPresent(failures::add);
                }
            }
        } finally {
            // The clear is the fail-closed guarantee itself, so it must not be reachable only on the
            // paths the catch above names. RevocationClient is a non-final collaborator whose revoke
            // is overridable: an implementation may throw an unchecked exception that the narrowed
            // TransportException catch does not cover, which would otherwise escape this method with
            // the session and its rotation family still stored — a retained credential the caller was
            // told had been destroyed. Running the clear in a finally keeps the guarantee unconditional
            // while leaving propagation unchanged: TransportException stays caught and best-effort,
            // anything else still reaches the caller, only now after the clear has run.
            clearUnlessNewerGrant(sessionId, ownRefreshTokens);
        }
        return failures.stream().findFirst();
    }

    /**
     * Revokes one refresh token at the authorization server. Revocation is best-effort: a failed one must not
     * stop the client-side fail-closed clear, must not stop the remaining targets, and must not mask the
     * original refusal to the caller. Only the class name is logged: an overriding client may put a token in
     * the message.
     *
     * @return the class name of the {@link TransportException} that was swallowed, if one was
     */
    private static Optional<String> revokeBestEffort(String endpoint, String token,
            RevocationClient revocationClient, ClientAuthentication clientAuthentication) {
        try {
            revocationClient.revoke(endpoint, token, REFRESH_TOKEN_TYPE_HINT, clientAuthentication);
            return Optional.empty();
        } catch (TransportException revocationFailure) {
            String failureClassName = revocationFailure.getClass().getName();
            LOGGER.debug("RFC 7009 revocation of a refresh token failed: %s", failureClassName);
            return Optional.of(failureClassName);
        }
    }

    /**
     * The single fail-closed clear of a failed {@link #refresh}: drops the session's store entry and
     * rotation family — unless the store now holds a bundle whose refresh token is none of the exchange's
     * own. It runs after a refused exchange, and also after a successful exchange whose result could not
     * be written to the session (a failed save, or a session removed while the exchange was in flight).
     * The {@code TokenSheriffClient-3} record it logs when it spares a bundle covers both uses.
     * <p>
     * The exchange released the session's grant lock before it presented its refresh token, so a
     * re-login may have stored a newer grant while the exchange was in flight. Clearing unconditionally
     * would delete that grant and force the user to log in a second time. The clear therefore runs under
     * the grant lock and compares refresh tokens — the same compare the {@link #applyRefresh}
     * compare-and-set uses. When the store holds a bundle with a refresh token that is none of
     * {@code ownRefreshTokens}, that bundle and its family are left untouched and the decision is logged.
     * <p>
     * <strong>The spare compares the refresh token only.</strong> It does not check recency: any stored
     * bundle whose refresh token is not one of {@code ownRefreshTokens} is spared, so a superseded token
     * stored during an in-flight refresh is spared too and keeps its family. When the store cannot be
     * read, the clear is attempted: an unreadable store is never evidence that the exchange's credential
     * has gone. An empty store is cleared too, which also drops a family that outlived its token.
     *
     * @param sessionId        the session to clear; never {@code null}
     * @param ownRefreshTokens the refresh tokens that belong to the exchange: the presented token,
     *                         and after a failed save also the rotated successor a partly landed save may
     *                         have stored; never {@code null} or empty
     */
    private void clearUnlessNewerGrant(String sessionId, List<String> ownRefreshTokens) {
        ReentrantLock grantLock = grantLockFor(sessionId);
        grantLock.lock();
        try {
            if (holdsNewerGrant(sessionId, ownRefreshTokens)) {
                LOGGER.info(ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT, maskSessionId(sessionId));
                return;
            }
            tokenStore.remove(sessionId);
            families.remove(sessionId);
        } finally {
            grantLock.unlock();
        }
    }

    /**
     * Whether the store holds a bundle whose refresh token is none of {@code ownRefreshTokens}; the
     * caller holds the session's grant lock. A held bundle with no refresh token is a newer grant too:
     * every exchange presents a refresh token, so a bundle without one was stored after the exchange
     * started. Fails closed: a store that throws on the read reports {@code false}, so the caller clears.
     */
    private boolean holdsNewerGrant(String sessionId, List<String> ownRefreshTokens) {
        Optional<StoredToken> held;
        try {
            held = tokenStore.retrieve(sessionId);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException unreadable) {
            // Deliberate broad catch: TokenStore is an SPI and its retrieve declares no throws, so there
            // is no declared thrower to narrow against and any unchecked failure is possible here.
            // Whatever it is, it is not evidence that a newer grant replaced the refused one, so the
            // caller clears. Only the class name is logged, never the message or the throwable: a custom
            // store may put a token in either.
            LOGGER.debug("Store read before a fail-closed clear failed for session %s; clearing: %s",
                    maskSessionId(sessionId), unreadable.getClass().getName());
            return false;
        }
        if (held.isEmpty()) {
            return false;
        }
        // ownRefreshTokens is an immutable List.of list, whose contains rejects null: test for null first.
        String heldRefreshToken = held.get().refreshToken();
        return heldRefreshToken == null || !ownRefreshTokens.contains(heldRefreshToken);
    }

    /**
     * The refusal a {@link RefreshResultVerifier} carrier wraps: the bridge's
     * {@link TokenValidationException} for a pipeline failure, the {@link IllegalStateException} with the
     * §12.2 message for an inconsistency. Rethrowing it rather than the carrier keeps the thrown type and
     * instance {@link #refresh} has always documented. Both carriers set a runtime cause by construction;
     * the carrier itself is the fallback should that ever not hold.
     */
    private static RuntimeException carriedRefusal(RuntimeException carrier) {
        return carrier.getCause() instanceof RuntimeException original ? original : carrier;
    }

    /**
     * Waits for the refresh another caller leads. Its failure is reported as the cause of an exception of the
     * joining caller's own: a throwable is mutable, and one instance on two threads would mix their traces.
     */
    private static Optional<StoredToken> awaitInFlight(
            CompletableFuture<Optional<StoredToken>> inFlightRotation) {
        // handle() is given the instance the leading caller completed the future with; join() on the future
        // itself would wrap it in a CompletionException.
        @Nullable Throwable failure = inFlightRotation.handle((refreshed, raised) -> raised).join();
        if (failure != null) {
            throw new JoinedRefreshException(failure);
        }
        return inFlightRotation.join();
    }

    /**
     * Atomically clears the session's held tokens (fail-closed) and returns them so the relying party
     * can revoke them at the authorization server. After this call {@link #get(String)} for the same
     * session returns empty.
     * <p>
     * The removal of the bundle and the removal of the session's rotation family run under the session's
     * grant lock, the one {@link #store} holds around its two writes. A login stored under the same session
     * id therefore lands wholly before the logout, and is cleared by it, or wholly after it, and keeps its
     * bundle and its family together. No HTTP call is made while the lock is held. A {@link TokenStore}
     * must not call this method from within one of its own operations: the lock is taken before the store
     * is called, never after.
     * <p>
     * This call is also how an entry leaves the default {@link InMemoryTokenStore}: that store has no bound
     * and no expiry, so the caller must call this method, or remove the entry itself, for every session
     * that ends, not only for an explicit logout.
     *
     * @param sessionId the opaque session identifier; must not be {@code null} or blank
     * @return the cleared bundle to revoke at the AS, or {@link Optional#empty()} when none was held
     */
    public Optional<StoredToken> revokeAndClear(String sessionId) {
        Optional<StoredToken> removed;
        ReentrantLock grantLock = grantLockFor(sessionId);
        grantLock.lock();
        try {
            removed = tokenStore.remove(sessionId);
            families.remove(sessionId);
        } finally {
            grantLock.unlock();
        }
        if (removed.isPresent()) {
            LOGGER.info(ClientLogMessages.INFO.LOGOUT_TOKENS_CLEARED, maskSessionId(sessionId));
        }
        return removed;
    }

    /**
     * Masks a session identifier for logging: session identification values must never appear in
     * logs unmasked, so this logs a stable correlation value, 32 bits of a SHA-256 digest, instead of
     * the raw identifier. Two identifiers can share a value.
     *
     * @param sessionId the raw session identifier; must not be {@code null}
     * @return the first 8 hex characters of the SHA-256 digest of {@code sessionId}
     */
    private static String maskSessionId(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            return "********";
        }
    }
}
