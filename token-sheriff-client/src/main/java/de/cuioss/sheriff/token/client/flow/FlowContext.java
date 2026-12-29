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
package de.cuioss.sheriff.token.client.flow;

import org.jspecify.annotations.Nullable;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The per-flow secret state that binds an interactive {@code authorization_code} request to its
 * callback: the {@code state} CSRF binding ({@code CLIENT-5}) and the {@code nonce} ID-token
 * binding ({@code CLIENT-6}).
 * <p>
 * A context is created when the authorization request is built and must be retained by the
 * relying party (bound to the user's session) until the callback returns. It carries:
 * <ul>
 *   <li>{@code state} — the CSRF token echoed back and checked at the callback;</li>
 *   <li>{@code nonce} — the value bound into the ID token to defend against replay;</li>
 *   <li>the {@link PkceChallenge} — whose secret verifier is redeemed at the token endpoint;</li>
 *   <li>the exact {@code redirect_uri} the request was issued for;</li>
 *   <li>an optional {@code acr_values} request for RFC 9470 step-up;</li>
 *   <li>for a context a flow minted, the RFC 8707 resource indicators the authorization request was
 *       built with, so the code exchange names the same resources. The list is immutable and not
 *       secret; a context created through a public {@code create(...)} factory records none;</li>
 *   <li>for a context a flow minted, the issuer of the provider the login was started at
 *       ({@link #issuer()}, RFC 9700 section 4.4.2), and whether that provider announced that it sends
 *       {@code iss} with the authorization response. A context created through a public
 *       {@code create(...)} factory records no issuer.</li>
 * </ul>
 * The secret fields — {@code state}, {@code nonce}, the PKCE verifier — and the request parameters
 * are immutable; the secrets are never logged.
 * <p>
 * <strong>One-time-use discard contract (L7):</strong> a context is single-use, and
 * {@link CallbackHandler} enforces it: the first {@link CallbackHandler#handle} call uses the context
 * up, whatever the outcome — a returned code, a {@code state} mismatch, or an error callback — and every
 * later call with the same context is refused. The relying party MUST still bind exactly one context to
 * the request it was created for, and MUST discard it — remove it from the session store — as soon as
 * the callback has been processed, so a used-up context is not kept around.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class FlowContext {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final int TOKEN_ENTROPY_BYTES = 32;

    private final String state;
    private final String nonce;
    private final String redirectUri;
    private final PkceChallenge pkceChallenge;
    private final @Nullable String acrValues;
    private final @Nullable Integer maxAge;
    private final @Nullable List<String> resources;
    private final @Nullable String issuer;
    private final boolean issuerRequired;
    private final AtomicBoolean consumed;

    private FlowContext(String state, String nonce, String redirectUri, PkceChallenge pkceChallenge,
            @Nullable String acrValues, @Nullable Integer maxAge, @Nullable List<String> resources) {
        this.state = state;
        this.nonce = nonce;
        this.redirectUri = redirectUri;
        this.pkceChallenge = pkceChallenge;
        this.acrValues = acrValues;
        this.maxAge = maxAge;
        this.resources = resources;
        this.issuer = null;
        this.issuerRequired = false;
        this.consumed = new AtomicBoolean(false);
    }

    /** The copy of {@code origin} with other resources; it keeps the provider and shares the single use. */
    private FlowContext(FlowContext origin, List<String> resources) {
        this.state = origin.state;
        this.nonce = origin.nonce;
        this.redirectUri = origin.redirectUri;
        this.pkceChallenge = origin.pkceChallenge;
        this.acrValues = origin.acrValues;
        this.maxAge = origin.maxAge;
        this.resources = resources;
        this.issuer = origin.issuer;
        this.issuerRequired = origin.issuerRequired;
        this.consumed = origin.consumed;
    }

    /** The view of {@code origin} that names a provider; both share the single use. */
    private FlowContext(FlowContext origin, String issuer, boolean issuerRequired) {
        this.state = origin.state;
        this.nonce = origin.nonce;
        this.redirectUri = origin.redirectUri;
        this.pkceChallenge = origin.pkceChallenge;
        this.acrValues = origin.acrValues;
        this.maxAge = origin.maxAge;
        this.resources = origin.resources;
        this.issuer = issuer;
        this.issuerRequired = issuerRequired;
        this.consumed = origin.consumed;
    }

    /**
     * Creates a context for a standard interactive authorization request, generating a fresh
     * {@code state}, {@code nonce}, and PKCE challenge.
     *
     * @param redirectUri the exact registered redirect URI; must not be {@code null} or blank
     * @return a new flow context
     */
    public static FlowContext create(String redirectUri) {
        return create(redirectUri, null, null);
    }

    /**
     * Creates a context that additionally requests the given {@code acr_values} (RFC 9470 step-up).
     *
     * @param redirectUri the exact registered redirect URI; must not be {@code null} or blank
     * @param acrValues   the requested authentication context class values, or {@code null} for none
     * @return a new flow context
     */
    public static FlowContext create(String redirectUri, @Nullable String acrValues) {
        return create(redirectUri, acrValues, null);
    }

    /**
     * Creates a context that requests the given {@code acr_values} and {@code max_age} freshness
     * constraint (RFC 9470 step-up).
     *
     * @param redirectUri the exact registered redirect URI; must not be {@code null} or blank
     * @param acrValues   the requested authentication context class values, or {@code null} for none
     * @param maxAge      the maximum authentication age in seconds, or {@code null} for none
     * @return a new flow context
     */
    public static FlowContext create(String redirectUri, @Nullable String acrValues, @Nullable Integer maxAge) {
        Objects.requireNonNull(redirectUri, "redirectUri must not be null");
        if (redirectUri.isBlank()) {
            throw new IllegalArgumentException("redirectUri must not be blank");
        }
        return new FlowContext(randomToken(), randomToken(), redirectUri, PkceChallenge.generate(), acrValues, maxAge,
                null);
    }

    /**
     * Returns a copy of this context that records the RFC 8707 resource indicators the authorization
     * request was built with, so the later code exchange names the same resources. The copy carries
     * the same {@code state}, {@code nonce}, PKCE pair, redirect URI and step-up parameters; it is meant
     * to be taken by a flow right after minting the context and before handing it out, so only the copy
     * is ever used.
     *
     * @param effectiveResources the effective resource list of the authorization request; must not be
     *                           {@code null}, may be empty
     * @return a new context recording an immutable copy of the list
     */
    FlowContext withResources(List<String> effectiveResources) {
        Objects.requireNonNull(effectiveResources, "effectiveResources must not be null");
        return new FlowContext(this, List.copyOf(effectiveResources));
    }

    /**
     * Returns a view of this context that names the provider the login belongs to. The view carries the
     * same {@code state}, {@code nonce}, PKCE pair, redirect URI, step-up parameters and resources, and
     * it shares the single use: the first {@link CallbackHandler#handle} call on either uses up both. A
     * requirement this context already records is kept.
     *
     * @param provider       the issuer of the provider; must not be {@code null}
     * @param requireIssuer whether a callback without {@code iss} is refused (RFC 9207)
     * @return the view bound to {@code provider}
     */
    FlowContext boundTo(String provider, boolean requireIssuer) {
        Objects.requireNonNull(provider, "provider must not be null");
        return new FlowContext(this, provider, requireIssuer || issuerRequired);
    }

    /**
     * @return the CSRF {@code state} token
     */
    public String state() {
        return state;
    }

    /**
     * @return the {@code nonce} bound into the ID token
     */
    public String nonce() {
        return nonce;
    }

    /**
     * @return the exact redirect URI this request was issued for
     */
    public String redirectUri() {
        return redirectUri;
    }

    /**
     * @return the PKCE challenge/verifier pair
     */
    public PkceChallenge pkceChallenge() {
        return pkceChallenge;
    }

    /**
     * @return the requested {@code acr_values}, if step-up was requested
     */
    public Optional<String> acrValues() {
        return Optional.ofNullable(acrValues);
    }

    /**
     * @return the requested {@code max_age} freshness constraint in seconds, if step-up requested it
     */
    public Optional<Integer> maxAge() {
        return Optional.ofNullable(maxAge);
    }

    /**
     * @return the RFC 8707 resource indicators the authorization request was built with, if a flow
     *         recorded them; empty for a context created through a public {@code create(...)} factory
     */
    Optional<List<String>> resources() {
        return Optional.ofNullable(resources);
    }

    /**
     * The issuer of the provider this login was started at (RFC 9700 section 4.4.2): the
     * {@link de.cuioss.sheriff.token.client.config.ClientConfiguration#getIssuer() configured issuer} of the
     * flow that minted the context. An application with several providers reads it to find the flow that
     * completes the login; {@link AuthorizationCodeFlow#exchange} refuses a context of another provider
     * before any request.
     *
     * @return the issuer, or empty for a context created through a public {@code create(...)} factory
     */
    public Optional<String> issuer() {
        return Optional.ofNullable(issuer);
    }

    /**
     * @return whether a callback without {@code iss} is refused for this login: the provider announced
     *         {@code authorization_response_iss_parameter_supported} when the login started, or the
     *         configuration demands {@code iss}
     */
    boolean issuerRequired() {
        return issuerRequired;
    }

    /**
     * Claims this context for its single use. The claim is one atomic compare-and-set, so when several
     * callers race on one context exactly one of them wins. There is no way to release the claim.
     *
     * @return {@code true} for the first caller only; {@code false} once the context has been used
     */
    boolean markConsumed() {
        return consumed.compareAndSet(false, true);
    }

    private static String randomToken() {
        byte[] entropy = new byte[TOKEN_ENTROPY_BYTES];
        SECURE_RANDOM.nextBytes(entropy);
        return BASE64_URL.encodeToString(entropy);
    }
}
