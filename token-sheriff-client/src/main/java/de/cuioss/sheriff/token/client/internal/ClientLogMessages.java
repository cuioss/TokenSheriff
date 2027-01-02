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

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

/**
 * DSL-style {@link LogRecord} catalogue for the Token-Sheriff client engine.
 * <p>
 * Structured {@code INFO} / {@code WARN} / {@code ERROR} messages carry the
 * {@code TokenSheriffClient} prefix and a stable numeric identifier, so they are greppable and
 * assertable via {@code LogAsserts}. {@code DEBUG} / {@code TRACE} diagnostics use the logger
 * directly and are not catalogued here.
 *
 * @since 1.0
 */
@UtilityClass
public final class ClientLogMessages {

    private static final String PREFIX = "TokenSheriffClient";

    /**
     * Info-level messages (INFO range 1-99).
     */
    @UtilityClass
    public static final class INFO {

        /** Provider metadata successfully resolved for the given issuer. */
        public static final LogRecord DISCOVERY_RESOLVED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(1)
                .template("Resolved OIDC provider metadata for issuer '%s'")
                .build();

        /**
         * Held tokens for a session were cleared from the local store as part of RP-initiated logout.
         * This records the client-side store clear only; revocation at the authorization server (RFC
         * 7009) is performed separately by the relying party on the returned bundle, so this event must
         * not claim the tokens were revoked.
         */
        public static final LogRecord LOGOUT_TOKENS_CLEARED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(2)
                .template("Cleared held tokens for session '%s' as part of RP-initiated logout")
                .build();

        /**
         * A fail-closed clear after a refresh did not clear the session, because the store held a bundle
         * with a refresh token the refresh did not present or produce: typically a newer grant (a
         * re-login or step-up) stored while the exchange was in flight, but the guard compares refresh
         * tokens only and does not check recency. The clear follows either a refused exchange or a
         * successful one whose result could not be written to the session — the session was removed
         * while the exchange was in flight, or saving the refreshed bundle failed — so the record does
         * not imply that the authorization server refused anything. The failure of the refresh still
         * propagated unless a revocation call threw an unchecked exception, which replaces it. Any
         * revocation the path makes had already been attempted, only when the provider advertises a
         * revocation endpoint, and it may have failed (an {@code invalid_grant} refusal attempts none);
         * only the fail-closed store and rotation-family clear was skipped, so the stored bundle stays
         * usable.
         */
        public static final LogRecord REFUSED_REFRESH_KEPT_NEWER_GRANT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(3)
                .template("Refresh clear for session '%s' left the store untouched: a newer grant was stored while the exchange was in flight, so it and its rotation family are kept")
                .build();

        /**
         * A caching discovery resolver refreshed its document successfully after one or more failed
         * refresh attempts, ending a failure episode. Fires once per episode, on the first successful
         * refresh after a failure. The cache logs no {@code INFO} record of its own for an ordinary
         * successful refresh, but every refresh runs through the delegate, which logs
         * {@link #DISCOVERY_RESOLVED} at {@code INFO} once per successful refresh, this one included.
         */
        public static final LogRecord DISCOVERY_CACHE_RECOVERED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(4)
                .template("Discovery cache for issuer '%s' recovered: the provider metadata was refreshed successfully after a failed refresh")
                .build();
    }

    /**
     * Warn-level messages (WARN range 100-199).
     */
    @UtilityClass
    public static final class WARN {

        /** A non-TLS issuer was rejected for discovery. */
        public static final LogRecord NON_TLS_ISSUER = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(100)
                .template("Rejecting non-TLS issuer '%s' for discovery; enable allowInsecureHttp only for local test setups")
                .build();

        /** The discovery request returned a non-success HTTP status. */
        public static final LogRecord DISCOVERY_STATUS = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(101)
                .template("Discovery for issuer '%s' returned unexpected HTTP status %s")
                .build();

        /** The AS does not advertise the PKCE 'S256' code-challenge method. */
        public static final LogRecord S256_NOT_ADVERTISED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(102)
                .template("Authorization server '%s' does not advertise PKCE 'S256'; interactive authorization_code flows will be refused")
                .build();

        /** The discovery document's issuer does not match the configured issuer. */
        public static final LogRecord ISSUER_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(103)
                .template("Discovery document issuer '%s' does not match configured issuer '%s'")
                .build();

        /** A superseded refresh token was replayed; the rotation family has been revoked. */
        public static final LogRecord REFRESH_TOKEN_REUSE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(104)
                .template("Refresh token reuse detected; the refresh token family has been revoked")
                .build();

        /** The RFC 9207 authorization-response {@code iss} does not match the initiating issuer (mix-up). */
        public static final LogRecord ISS_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(105)
                .template("Authorization response 'iss' '%s' does not match the initiating issuer '%s'; rejecting the callback (mix-up defence)")
                .build();

        /** A DPoP proof {@code jti} was reused; the proof would be replayable and is refused. */
        public static final LogRecord DPOP_JTI_REUSE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(106)
                .template("DPoP proof 'jti' reuse detected; refusing to emit a replayable proof (RFC 9449 token-replay defence)")
                .build();

        /** A post-logout redirect URI did not exactly match a registered URI; the logout is refused. */
        public static final LogRecord POST_LOGOUT_REDIRECT_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(107)
                .template("Post-logout redirect URI '%s' does not exactly match any registered URI; refusing RP-initiated logout (open-redirect defence)")
                .build();

        /**
         * Refresh-token reuse was detected on a stored session; revocation of the replayed token and its
         * successor at the AS is attempted (best-effort: only when the provider advertises a revocation
         * endpoint, and a request that is made may fail) and a clear of the store is attempted.
         */
        public static final LogRecord REFRESH_REUSE_REVOCATION = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(108)
                .template("Refresh token reuse detected for session '%s'; revoking the family at the authorization server (RFC 7009) and clearing the store")
                .build();

        /** A refreshed ID token was inconsistent with the refreshed access token; the refresh is refused. */
        public static final LogRecord REFRESHED_ID_TOKEN_INCONSISTENT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(109)
                .template("Refreshed ID token is inconsistent with the refreshed access token (OIDC Core §12.2 'iss'/'sub'); refusing to apply the refresh")
                .build();

        /**
         * The authorization server granted a narrower scope than this client requested. Reported, not
         * refused — RFC 6749 §3.3 permits the server to withhold requested scopes provided it
         * discloses the result.
         */
        public static final LogRecord SCOPE_NARROWED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(110)
                .template("Authorization server granted a narrower scope than requested on refresh; granted '%s', requested '%s'")
                .build();

        /**
         * The authorization server granted a scope this client did not request. Reported by default,
         * and refused, instead of reported, only when the client opted in via
         * {@code ClientConfiguration.strictScopeReconciliation}. This is an anomaly report for the
         * operator and the calling application, not a violation notice.
         */
        public static final LogRecord SCOPE_BROADENED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(111)
                .template("Authorization server granted a broader scope than requested on refresh; granted '%s', requested '%s'")
                .build();

        /**
         * A refresh the authorization server had already rotated was refused, and the session is
         * quarantined fail-closed because the presented token is burned at the AS and the rotated one
         * must not be kept. The causes are exactly these: the refreshed ID token fails pipeline
         * validation or is inconsistent with the refreshed access token; the identity or
         * sender-constraint binding check rejects the refresh; or, when the refusal is raised inside
         * the token exchange after the AS issued a rotated successor, the freshly issued access token
         * fails client-side validation or {@code strictScopeReconciliation} rejects a broader granted
         * scope; or the token endpoint client parsed the success response and refused it (an unsupported
         * or missing {@code token_type}, a missing access token, an access token not bound to the DPoP
         * proof key) and that response names a refresh token. A refusal inside the exchange whose
         * success response could not be parsed, or that client refused and names no refresh token, is
         * logged as {@link #REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE} instead, and one that names no rotated
         * successor does not log this record. Revocation of the rotated token is attempted
         * (best-effort: only when the provider advertises a revocation endpoint, and a request that is
         * made may fail), together with a fail-closed clear of the session.
         */
        public static final LogRecord REFRESH_IDENTITY_REJECTED_QUARANTINE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(112)
                .template("Refresh refused after the authorization server rotated the token for session '%s'; revoking the rotated token at the authorization server (RFC 7009) and clearing the store and rotation family")
                .build();

        /**
         * The authorization server accepted the refresh request but its response could not be read or
         * parsed, or the token endpoint client refused it and it names no refresh token, so whether it rotated the
         * presented refresh token is unrecoverable. The session is
         * quarantined fail-closed on the presumption that the presented token is burned; no
         * revocation is attempted because no successor token is known.
         */
        public static final LogRecord REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(113)
                .template("Refresh response for session '%s' was unusable after the authorization server accepted the request; rotation is unrecoverable, so the presented token is presumed burned and the store and rotation family are cleared without revocation")
                .build();

        /**
         * The authorization server refused the refresh request with {@code invalid_grant}, declaring
         * the presented refresh token invalid without ever redeeming it. Nothing was rotated, so no
         * successor exists and no revocation is attempted — the presented token is precisely what the
         * server just refused. The session is nonetheless cleared fail-closed, because a credential the
         * server has declared dead is not revived by a retry.
         */
        public static final LogRecord REFRESH_CREDENTIAL_REJECTED_QUARANTINE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(114)
                .template("Authorization server rejected the refresh token for session '%s' as invalid; nothing was redeemed, so the store and rotation family are cleared without revocation")
                .build();

        /**
         * A caching discovery resolver failed to refresh a stale document and keeps serving the last
         * successfully resolved one until the grace period ends. Fires once on entering a failure
         * episode, i.e. on the first failed refresh after a success; further failures within the same
         * episode log at {@code DEBUG} only. The cause is rendered as its exception class name.
         */
        public static final LogRecord DISCOVERY_REFRESH_FAILED_SERVING_STALE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(115)
                .template("Discovery refresh for issuer '%s' failed (%s); serving the last resolved provider metadata until %s")
                .build();

        /**
         * A caching discovery resolver's grace period ended while refreshes kept failing, so it no
         * longer serves the last resolved document and fails closed. Fires once per failure episode,
         * on the first resolution refused after the grace period ended. The cause is rendered as its
         * exception class name.
         */
        public static final LogRecord DISCOVERY_CACHE_EXPIRED_FAILING_CLOSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(116)
                .template("Cached discovery metadata for issuer '%s' expired while refreshes kept failing (%s); failing closed")
                .build();

        /**
         * A pending-authorization store ({@code CLIENT-37}) reached its total bound and refused a new
         * login; the logins already started are kept. Fires at most once a minute; the other refusals
         * log at {@code DEBUG}. The record carries the total bound only, never a source key, reference or binding
         * value.
         */
        public static final LogRecord PENDING_AUTHORIZATION_STORE_SATURATED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(117)
                .template("Pending-authorization store reached its total bound of %s; new logins of sources below their own bound are refused")
                .build();

        /**
         * A refresh the authorization server had rotated could not be saved: writing the refreshed bundle
         * failed with an unchecked exception. The presented token is burned at the AS and the rotated one
         * was not kept, so the session is ended and revocation of the rotated token is attempted (best
         * effort: only when the provider advertises a revocation endpoint, and a request that is made may
         * fail). The record names the masked session id only, never a token value.
         */
        public static final LogRecord REFRESH_PERSIST_FAILED_QUARANTINE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(118)
                .template("Saving the rotated tokens of the refresh for session '%s' failed; the session is ended and the rotated token is revoked at the authorization server (RFC 7009) best effort")
                .build();

        /**
         * The logout step ({@code LogoutStep}) failed to revoke a token at the authorization server. The
         * session was already destroyed locally, so the logout continues and nothing is thrown. Fires
         * once per outage and logout-step instance: later failures log at {@code DEBUG} only, until a logout
         * revoked all of its tokens. The record names the RFC 7009 token type hint and the
         * cause's exception class only, never a token value.
         */
        public static final LogRecord LOGOUT_REVOCATION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(119)
                .template("Revoking the %s at the authorization server (RFC 7009) failed during logout (%s); the session was already destroyed locally, so the logout continues; further failures log at DEBUG until a logout revoked its tokens again")
                .build();

        /**
         * Logged when a session was removed while its refresh ran and cleaning up after that refresh failed.
         * Arguments: the masked session id, the class name of the failure.
         */
        public static final LogRecord REMOVED_SESSION_CLEANUP_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(120)
                .template("Cleaning up after the refresh of session '%s', which was removed while the refresh ran, failed (%s); its refresh token may still be valid at the authorization server, and no session holds it any more")
                .build();

        /**
         * The host-address egress policy refused the address a back-channel request would have gone to:
         * an internal, link-local or loopback address. A host on the allow-list of the policy is not
         * checked, and any other host is refused only for such an address. Nothing was sent. Arguments: the configured issuer and the kind of endpoint. The record never carries the
         * URL, which can hold user information or a query.
         */
        public static final LogRecord EGRESS_ADDRESS_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(121)
                .template("Refused a back-channel request of the client for issuer '%s': the address of the %s is not allowed by the egress policy; nothing was sent")
                .build();

        /**
         * The path of an advertised endpoint failed the egress security validation (path traversal,
         * encoded separators and the like). Nothing was sent. Arguments: the configured issuer, the kind of
         * endpoint and the failure type of the validation. The record never carries the URL or the path.
         */
        public static final LogRecord EGRESS_PATH_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(122)
                .template("Refused a back-channel request of the client for issuer '%s': the path of the %s failed the egress security validation (%s); nothing was sent")
                .build();

        /**
         * An authorization callback carried a {@code state} that is missing or is not the one of the login
         * it was presented for: a cross-site request forgery or a forged login. Anyone can cause this
         * refusal, so the record fires at most once a minute for the whole JVM; the other refusals log at
         * {@code DEBUG}. It carries no value.
         */
        public static final LogRecord CALLBACK_STATE_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(123)
                .template("Refused an authorization callback: its 'state' is missing or does not match the login (CSRF or a forged login); further such refusals log at DEBUG for a minute")
                .build();

        /**
         * The ID token of a code exchange carried no {@code nonce}, or not the one of the login: the token
         * was not issued for this login (replay or code injection). The record carries no value.
         */
        public static final LogRecord ID_TOKEN_NONCE_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(124)
                .template("Refused an ID token: its 'nonce' is missing or does not match the login (replay or code injection)")
                .build();

        /**
         * The {@code at_hash} of an ID token does not bind the access token of the same token response:
         * the two were not issued together. The record carries no value.
         */
        public static final LogRecord ID_TOKEN_AT_HASH_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(125)
                .template("Refused an ID token: its 'at_hash' does not bind the access token of the same response (token substitution)")
                .build();

        /**
         * The {@code at_hash} of an ID token cannot be checked, because no hash is defined here for the
         * algorithm the token was signed with ({@code Ed448}, or an algorithm the check does not know).
         * The token is refused: no hash is assumed. The record carries the name of the algorithm and no
         * value of the token.
         */
        public static final LogRecord ID_TOKEN_AT_HASH_UNCHECKABLE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(126)
                .template("Refused an ID token: its 'at_hash' cannot be checked, no hash is defined here for the signature algorithm '%s'")
                .build();
    }

    /**
     * Error-level messages (ERROR range 200-299).
     */
    @UtilityClass
    public static final class ERROR {

        /** OIDC discovery failed for the given issuer. */
        public static final LogRecord DISCOVERY_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(200)
                .template("OIDC discovery failed for issuer '%s': %s")
                .build();
    }
}
