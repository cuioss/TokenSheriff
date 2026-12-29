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

import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.error.InboundErrorNormalizer;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Validates the {@code authorization_code} redirect callback against its originating
 * {@link FlowContext} and returns the authorization code (RFC 6749 §4.1.2).
 * <p>
 * The handler fails closed on every adversarial condition before the code is ever used. The checks
 * run in this order:
 * <ol>
 *   <li>a {@link FlowContext} that has already been used by an earlier {@code handle} call is
 *       rejected (single use, C-7): a context is used up by its first call, whatever that call's
 *       outcome, so a replayed callback can never be redeemed twice;</li>
 *   <li>a missing or non-matching {@code state} is rejected (CSRF defence), compared in constant
 *       time; this applies to error callbacks too, so a forged error callback is refused as a state
 *       mismatch;</li>
 *   <li>when the context names the provider the login was started at ({@link FlowContext#issuer()}),
 *       an RFC 9207 {@code iss} that names another issuer is rejected as a mix-up, and so is an absent
 *       {@code iss} when the context demands one; this applies to error callbacks too, because a client
 *       must not assume that an error comes from the intended authorization server (RFC 9207
 *       section 2.4). A context created through a public {@code FlowContext.create(...)} factory names no
 *       provider, and this step is skipped for it;</li>
 *   <li>an {@code error} callback with a matching {@code state} is rejected with the normalized,
 *       sanitized authorization-server error;</li>
 *   <li>a missing authorization {@code code} is rejected.</li>
 * </ol>
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-4.1.2">RFC 6749 §4.1.2 - Authorization Response</a>
 */
public class CallbackHandler {

    private static final CuiLogger LOGGER = new CuiLogger(CallbackHandler.class);

    /** The least time between two {@code WARN} records of a refused {@code state}. */
    static final Duration STATE_WARN_INTERVAL = Duration.ofMinutes(1);

    /**
     * When the last {@code WARN} record of a refused {@code state} was written. One value for the JVM and
     * not one per handler: a handler is often created per callback, and the bound is on what one attacker
     * can make the log grow by.
     */
    static final AtomicReference<@Nullable Instant> LAST_STATE_WARNING = new AtomicReference<>();

    private final IssValidator issValidator;

    /** Creates a handler with a default {@link IssValidator}. */
    public CallbackHandler() {
        this(new IssValidator());
    }

    /**
     * @param issValidator the RFC 9207 check applied between the {@code state} check and the error
     *                     branch; must not be {@code null}
     */
    public CallbackHandler(IssValidator issValidator) {
        this.issValidator = Objects.requireNonNull(issValidator, "issValidator must not be null");
    }

    /**
     * Validates the callback and returns the authorization code to redeem.
     *
     * @param context    the flow context that issued the request; must not be {@code null}
     * @param parameters the parsed callback parameters; must not be {@code null}
     * @return the validated authorization code
     * @throws ClientProtocolException checked in this order: if the context has already been used by
     *                               an earlier call, if the {@code state} is missing or does not match
     *                               (also for an error callback), if the context names a provider and
     *                               the {@code iss} names another one or is absent although required
     *                               (also for an error callback), if the callback signals an error, or
     *                               if the authorization code is absent
     */
    public String handle(FlowContext context, CallbackParameters parameters) {
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(parameters, "parameters must not be null");

        // Single use: the claim is one compare-and-set, so exactly one call per context gets past
        // this point, and the context is used up whatever the outcome of the checks below.
        if (!context.markConsumed()) {
            LOGGER.debug("Rejecting authorization callback: flow context already used");
            throw new ClientProtocolException(
                    "authorization callback rejected: the flow context has already been used");
        }

        // The state is checked before the error branch: an error callback without the CSRF binding
        // is refused as a mismatch instead of being surfaced as an authorization-server error.
        if (!statesMatch(context.state(), parameters.state())) {
            reportStateMismatch();
            throw new ClientProtocolException("authorization callback 'state' does not match the flow context");
        }
        // RFC 9207 section 2.4: the issuer is checked before the error is reported, so the error of a
        // foreign server is not attributed to the provider the login was started at.
        context.issuer().ifPresent(
                started -> issValidator.validate(started, parameters, context.issuerRequired()));
        if (parameters.hasError()) {
            // Route both error and error_description through the shared commons normalizer so the
            // inbound and outbound error surfaces render one sanitized contract (COMMONS-12).
            throw InboundErrorNormalizer.normalize(parameters.error(), parameters.errorDescription());
        }
        return parameters.getCode()
                .filter(code -> !code.isBlank())
                .orElseThrow(() -> new ClientProtocolException("authorization callback is missing the authorization code"));
    }

    /**
     * Writes the {@code WARN} record of a refused {@code state} at most once per
     * {@link #STATE_WARN_INTERVAL}; the other refusals log at {@code DEBUG}. Anyone who can send a request
     * to the callback address causes this refusal, so an unbounded record would let an attacker fill the
     * log.
     */
    private static void reportStateMismatch() {
        Instant last = LAST_STATE_WARNING.get();
        Instant now = Instant.now();
        // The distance, not the time since: a record from a clock that ran ahead must not silence the next ones
        boolean due = last == null || Duration.between(last, now).abs().compareTo(STATE_WARN_INTERVAL) >= 0;
        if (due && LAST_STATE_WARNING.compareAndSet(last, now)) {
            LOGGER.warn(ClientLogMessages.WARN.CALLBACK_STATE_MISMATCH);
        } else {
            LOGGER.debug("Rejecting authorization callback: state mismatch");
        }
    }

    private static boolean statesMatch(String expected, @Nullable String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }
}
