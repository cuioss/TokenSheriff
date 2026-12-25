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

import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.ERROR;
import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.INFO;
import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.WARN;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthorizationRedirect;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.ClientAuthenticationFailedException;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutResult;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException;
import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.SessionCapacityExceededException;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.IdpTermination;
import de.cuioss.sheriff.token.session.SessionInfoOutcome;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.StepUpCompletion;
import de.cuioss.sheriff.token.session.StepUpStart;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What each endpoint of the extension does ({@code BFF-1}, {@code BFF-9}), free of any HTTP framework: a
 * {@link BffRequest} in, a {@link BffResponse} out. {@link BffRouteRegistrar} is the adapter to Quarkus.
 *
 * <h2>Login</h2>
 * {@link #login} builds the authorization request, stores its flow context in the pending-login store and
 * answers {@code 302} to the identity provider with the pending-login cookie ({@link PendingLoginCookie}).
 * The place in the store is taken before a pushed authorization request is sent, and given back when that
 * request fails. A full store answers {@code 503} with {@code Retry-After}; an identity provider that cannot
 * be used answers {@code 502}.
 * <p>
 * A start that a page of another site caused ({@code Sec-Fetch-Site}) replaces no live session: with a
 * single-sign-on session at the identity provider the login would complete without the user, and that page
 * would have exchanged the session. The browser is sent to the return address instead. With
 * {@code SameSite=Strict} the start does not see the session, so the login is marked in the pending-login
 * cookie and the request that completes it keeps a live session. A browser that does not send
 * {@code Sec-Fetch-Site} is not recognised.
 * <p>
 * {@link #callback} completes it. A callback is a login's only when the request carries the pending-login
 * cookie of the login its {@code state} names; a callback without that cookie is refused and uses up
 * nothing. The code is redeemed, the session is created through the cookie-level seam of the session module
 * ({@code SESSION-9}), the pending-login cookie is cleared and the session cookie set, and the answer is
 * {@code 302} to the return address the {@link ReturnAddressPolicy} allows. With {@code SameSite=Lax}, the
 * default, the callback does that itself. With {@code SameSite=Strict} the callback completes nothing: a
 * browser does not send a {@code Strict} cookie on the request a cross-site redirect leads to, so the
 * session the browser holds could not be ended and replaced ({@code SESSION-4}). It answers a page of this
 * origin that navigates to {@link #loginReturn}; that navigation is same-site, carries both cookies, and
 * completes the login (ADR-0033 Q4). A login start ends no session, so a page of another site cannot end
 * one by sending the browser there.
 * <p>
 * An identity provider that refuses the code ({@code invalid_grant}) or this client's authentication
 * ({@code invalid_client}) answers a request error, not an outage: the callback answers {@code 400}, and a
 * refused client authentication is logged at ERROR, since no login succeeds until an operator corrects the
 * credential. Only a provider that cannot be reached or answers out of contract is {@code 502}.
 *
 * <h2>The URL leak of {@code response_mode=query}</h2>
 * The extension asks for {@code response_mode=query} ({@code BFF-3}), so the callback's address holds
 * {@code code}, {@code state} and {@code iss}, and {@code CLIENT-18} leaves the mitigation to the caller.
 * It is this: the callback never renders that address into a page that stays — it always leaves it, by a
 * redirect or by the navigation page; every answer is {@code Referrer-Policy: no-referrer}, so the next
 * request does not name the address; every answer is {@code Cache-Control: no-store}; and no log line of
 * the extension takes the query, the {@code state} or the code as an argument. The code itself is
 * single-use and bound to the PKCE verifier only this process holds.
 *
 * <h2>Logout</h2>
 * {@link #logout} serves {@code POST} only, never {@code GET}, and only a request that passes the anti-CSRF
 * check ({@link CsrfDefence}, {@code BFF-4}); a request that fails it is answered {@code 403}, keeps its
 * session and gets no cookie cleared. Then, over {@code SESSION-6}: the session is ended,
 * its tokens are revoked best effort, and the answer names the end-session redirect when one was built.
 * The clearing cookies are emitted whatever was found. {@link #backChannelLogout} ends the sessions a
 * validated logout token names; over a binding that cannot end a session on the identity provider's behalf
 * it answers {@code 404} ({@code SESSION-9}).
 *
 * <h2>Step-up</h2>
 * {@link #stepUp} starts a step-up into the same session and the callback completes it
 * ({@code SESSION-8}). The client has one redirect URI, so a step-up returns to the callback path: a
 * callback that is no login's is taken as a step-up's return when the step-up is switched on.
 * <p>
 * A start stores a transaction and the address to return to, both taken from the request, and the session
 * module leaves the cross-site check to its caller. The start is a {@code GET} navigation, which the
 * anti-CSRF check of unsafe methods does not cover, so the endpoint refuses every request that is not
 * {@code Sec-Fetch-Site: same-origin} before it reads anything else: a forged start from another site would
 * otherwise begin a step-up the user did not ask for and push the user's own out of their bound.
 *
 * <h2>Session info</h2>
 * {@link #sessionInfo} hands the request's cookie header and claim selection to the session module's view
 * and renders its outcome unchanged: status, headers and body ({@code SESSION-10}). The extension filters
 * and projects nothing.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
public final class BffEndpoints {

    /** The query parameter that names the address to return to after a login or a step-up. */
    public static final String RETURN_PARAMETER = "return";

    /** The query parameter of the session-info endpoint that selects claims. */
    public static final String CLAIMS_PARAMETER = "claims";

    /** The form parameter a back-channel logout carries its token in. */
    public static final String LOGOUT_TOKEN_PARAMETER = "logout_token";

    /** The query parameter of the step-up start that names the required authentication context. */
    public static final String ACR_VALUES_PARAMETER = "acr_values";

    /** The query parameter of the step-up start that names the highest age of the authentication. */
    public static final String MAX_AGE_PARAMETER = "max_age";

    private static final CuiLogger LOGGER = new CuiLogger(BffEndpoints.class);

    private static final String POST = "POST";
    private static final String LOGIN_START = "login start";
    private static final String STEP_UP_START = "step-up start";
    private static final String CODE_EXCHANGE = "code exchange";
    private static final String STEP_UP_CODE_EXCHANGE = "step-up code exchange";
    private static final String APPLICATION_JSON = "application/json";
    private static final String TEXT_HTML = "text/html; charset=utf-8";
    private static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";
    private static final String NO_CONTENT_POLICY = "default-src 'none'; frame-ancestors 'none'";
    private static final int FOUND = 302;
    private static final int OK = 200;
    private static final int NO_CONTENT = 204;

    private final BffSettings settings;
    private final Parts parts;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param settings the extension's checked settings
     * @param parts    what the endpoints run on
     */
    BffEndpoints(BffSettings settings, Parts parts) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.parts = Objects.requireNonNull(parts, "parts must not be null");
    }

    /**
     * Starts a login.
     *
     * @param request the request
     * @return {@code 302} to the identity provider with the pending-login cookie, or to the return address
     *         when a page of another site caused the start and the browser holds a live session; {@code 503}
     *         with {@code Retry-After} when the pending-login store is full; {@code 400} when the identity
     *         provider refuses the client authentication of a pushed request; {@code 502} when the identity
     *         provider cannot be used
     * @throws IllegalStateException if the pending-login store's reference does not fit the pending-login
     *                               cookie; the pending login is released first
     */
    public BffResponse login(BffRequest request) {
        String returnAddress = returnAddress(request.queryParameter(RETURN_PARAMETER).orElse(null));
        boolean foreign = request.isCausedByOtherSite();
        if (foreign && holdsAdmittedSession(request)) {
            LOGGER.debug("A page of another site started a login over a live session: the session is kept");
            return answer(FOUND).header(BffResponse.LOCATION, returnAddress).build();
        }
        PendingLoginStart pending = new PendingLoginStart(parts.pendingLogins(), request.sourceKey(),
                PendingLoginCookie.newBinding(random), returnAddress, foreign);
        boolean started = false;
        try {
            AuthorizationRedirect redirect = parts.engine().authorize(pending);
            started = true;
            return answer(FOUND)
                    .header(BffResponse.LOCATION, redirect.authorizationUrl())
                    .cookies(List.of(pending.cookie().setCookieHeader(settings.limits().pendingLogin().lifetime())))
                    .build();
        } catch (PendingAuthorizationStoreSaturatedException _) {
            return capacityReached("pending-login store", List.of());
        } catch (ClientAuthenticationFailedException _) {
            LOGGER.error(ERROR.CLIENT_AUTHENTICATION_REFUSED, LOGIN_START);
            return loginRefused(ClientAuthenticationFailedException.class.getSimpleName(), List.of());
        } catch (TokenSheriffException | IllegalStateException e) {
            if (pending.failedWhileStoring()) {
                throw e;
            }
            return providerUnusable(LOGIN_START, e);
        } finally {
            if (!started) {
                pending.release();
            }
        }
    }

    /**
     * Whether the request carries a session the identity filter would admit. One it would not admit does not
     * count: a browser sent back with such a session would be sent to the login start again.
     */
    private boolean holdsAdmittedSession(BffRequest request) {
        return parts.sessions().resolve(request.cookieHeader())
                .filter(parts.hooks().augmentation()::admits).isPresent();
    }

    /**
     * Completes a login, or a step-up when the callback is no login's and the step-up is switched on.
     *
     * @param request the request the identity provider redirected the browser to
     * @return for a login {@code 302} to the return address, with the session cookie set and the
     *         pending-login cookie cleared, or with {@code SameSite=Strict} the navigation page that sends
     *         the browser to {@link #loginReturn}, with no cookie;
     *         {@code 400} for a refused one, and for a callback without the pending-login cookie of its
     *         login while the step-up is off; {@code 502} and {@code 503} as {@link #login} answers them.
     *         With the step-up on, a callback that belongs to no pending login is taken as a step-up's
     *         return and answered as {@link #stepUpReturn} answers it — with {@code SameSite=Strict} by the
     *         navigation page that sends the browser there
     */
    public BffResponse callback(BffRequest request) {
        Optional<CallbackParameters> parsed = parameters(request);
        if (parsed.isEmpty()) {
            LOGGER.warn(WARN.LOGIN_REFUSED, "the callback repeats a parameter or cannot be decoded");
            return BffProblem.INVALID_REQUEST.response().build();
        }
        CallbackParameters parameters = parsed.get();
        Optional<PendingLoginCookie> cookie = PendingLoginCookie.read(request.cookieHeader())
                .filter(candidate -> candidate.belongsTo(parameters.state()));
        if (cookie.isPresent()) {
            // A Strict session cookie is not on this request, so the session the browser holds could not be
            // replaced here: the page makes the browser ask again, same-site, and that request completes.
            return settings.navigatesByPage()
                    ? navigationPage(request.mountPoint() + settings.paths().loginReturn() + "?" + request.rawQuery(),
                    List.of())
                    : completeLogin(request, cookie.get(), parameters);
        }
        if (parts.stepUp() != null && parameters.state() != null) {
            // A Strict session cookie is not on this request: the page makes the browser ask again, same-site.
            return settings.navigatesByPage()
                    ? navigationPage(request.mountPoint() + settings.paths().stepUpReturn() + "?" + request.rawQuery(),
                    List.of())
                    : completeStepUp(request, parameters);
        }
        // The pending-login cookie is left alone: a forged callback must not end a login in progress.
        LOGGER.warn(WARN.LOGIN_REFUSED, "the request carries no pending-login cookie for the callback's state");
        return BffProblem.LOGIN_REFUSED.response().build();
    }

    /**
     * Ends the session of the request and logs it out at the identity provider.
     *
     * @param request the request
     * @return {@code 405} for any method but {@code POST}; {@code 403}, with the session and its cookie
     *         untouched, for a request that fails the anti-CSRF check; else {@code 200} with a JSON object
     *         naming the
     *         end-session {@code redirect}, or {@code 204} when none was built, each with the clearing
     *         cookies; {@code 500} when the session's tokens could not be cleared
     */
    public BffResponse logout(BffRequest request) {
        if (!POST.equals(request.method())) {
            return BffProblem.METHOD_NOT_ALLOWED.response().build();
        }
        Optional<String> refusal = parts.hooks().csrf().refusal(request.method(), request.proof(),
                request.cookieHeader());
        if (refusal.isPresent()) {
            // Neither the session nor a cookie is touched: a forged logout must change nothing.
            LOGGER.warn(WARN.CROSS_SITE_REQUEST_REFUSED, refusal.get());
            return BffProblem.CROSS_SITE_REQUEST.response().build();
        }
        List<String> clearing = parts.sessions().clearingSetCookieHeaders();
        LogoutResult result;
        try {
            result = parts.engine().logout(request.cookieHeader());
        } catch (TokenSheriffException e) {
            return logoutLocally(request, clearing, e);
        } catch (IllegalStateException e) {
            return logoutFailed(clearing, e);
        }
        String redirect = result.redirect();
        LOGGER.info(INFO.LOGOUT_COMPLETED, redirect != null);
        if (redirect == null) {
            return answer(NO_CONTENT).cookies(clearing).build();
        }
        return answer(OK).cookies(clearing)
                .body(APPLICATION_JSON, JsonWriter.write(Map.of("redirect", redirect)))
                .build();
    }

    /**
     * Ends the sessions a back-channel logout token names.
     *
     * @param request the request of the identity provider
     * @return {@code 404} when the endpoint is off or the binding cannot end a session on the provider's
     *         behalf; {@code 405} for any method but {@code POST}; {@code 400} for a refused token;
     *         {@code 200} for an accepted one
     */
    public BffResponse backChannelLogout(BffRequest request) {
        BackChannelLogoutHandler handler = parts.backChannelLogout();
        if (handler == null || parts.sessions().idpTermination() == IdpTermination.UNSUPPORTED) {
            return BffProblem.NOT_FOUND.response().build();
        }
        if (!POST.equals(request.method())) {
            return BffProblem.METHOD_NOT_ALLOWED.response().build();
        }
        BackChannelLogoutResult result = handler.handle(request.formParameter(LOGOUT_TOKEN_PARAMETER).orElse(null));
        Optional<LogoutSessionSelector> selector = result.getSelector();
        if (selector.isEmpty()) {
            LOGGER.warn(WARN.BACK_CHANNEL_LOGOUT_REFUSED, result.getFailedCheck().map(Enum::name).orElse("unknown"));
            return BffProblem.LOGOUT_TOKEN_REFUSED.response().build();
        }
        LOGGER.info(INFO.BACK_CHANNEL_LOGOUT_COMPLETED, parts.sessions().endAll(selector.get()));
        return answer(OK).build();
    }

    /**
     * Starts a step-up into the session of the request.
     *
     * @param request the request; its query names {@code acr_values}, {@code max_age} or both, and the
     *                address to return to
     * @return {@code 302} to the identity provider, or to the return address when the session already
     *         satisfies the challenge; {@code 403} for a request that is not {@code Sec-Fetch-Site:
     *         same-origin}, before anything is stored; {@code 401} without a session; {@code 403} for a
     *         session of another issuer; {@code 400} for a challenge that cannot be evaluated; {@code 503}
     *         and {@code 502} as {@link #login} answers them; {@code 404} when the step-up is off
     */
    public BffResponse stepUp(BffRequest request) {
        SessionStepUp stepUp = parts.stepUp();
        if (stepUp == null) {
            return BffProblem.NOT_FOUND.response().build();
        }
        if (!request.isSameOrigin()) {
            LOGGER.warn(WARN.STEP_UP_REFUSED, "the start is not a same-origin request");
            return BffProblem.CROSS_SITE_REQUEST.response().build();
        }
        String pendingAction = returnAddress(request.queryParameter(RETURN_PARAMETER).orElse(null));
        StepUpStart start;
        try {
            StepUpChallenge challenge = new StepUpChallenge(request.queryParameter(ACR_VALUES_PARAMETER).orElse(null),
                    request.queryParameter(MAX_AGE_PARAMETER).map(Integer::valueOf).orElse(null));
            start = stepUp.begin(request.cookieHeader(), challenge, pendingAction);
        } catch (PendingAuthorizationStoreSaturatedException _) {
            return capacityReached("step-up transaction store", List.of());
        } catch (IllegalArgumentException _) {
            LOGGER.warn(WARN.STEP_UP_REFUSED, "the challenge names neither acr_values nor max_age, or cannot be read");
            return BffProblem.INVALID_REQUEST.response().build();
        } catch (ClientAuthenticationFailedException _) {
            LOGGER.error(ERROR.CLIENT_AUTHENTICATION_REFUSED, STEP_UP_START);
            return stepUpRefused(ClientAuthenticationFailedException.class.getSimpleName());
        } catch (TokenSheriffException | IllegalStateException e) {
            return providerUnusable(STEP_UP_START, e);
        }
        return switch (start.kind()) {
            case NO_SESSION -> BffProblem.NO_SESSION.response().build();
            case OTHER_ISSUER -> BffProblem.OTHER_ISSUER.response().build();
            case SATISFIED -> answer(FOUND).header(BffResponse.LOCATION, pendingAction).build();
            case REDIRECT -> answer(FOUND)
                    .header(BffResponse.LOCATION, Objects.requireNonNull(start.authorizationUrl())).build();
        };
    }

    /**
     * Completes a step-up for a request that carries the session cookie: the target of the navigation page
     * {@link #callback} answers a step-up's return with under {@code SameSite=Strict}.
     *
     * @param request the request
     * @return {@code 302} to the address the step-up was started for, with the re-issued session cookie;
     *         {@code 401} without the session; {@code 400} for a return no started step-up matches or the
     *         identity provider refused; {@code 409} when another write replaced the session meanwhile;
     *         {@code 404} when the step-up is off; {@code 500} with the re-issued cookie when the
     *         return-address policy fails
     * @throws IllegalStateException if the token store fails while the session is re-issued; the routes answer
     *                               {@code 500}
     */
    public BffResponse stepUpReturn(BffRequest request) {
        if (parts.stepUp() == null) {
            return BffProblem.NOT_FOUND.response().build();
        }
        Optional<CallbackParameters> parsed = parameters(request);
        if (parsed.isEmpty()) {
            LOGGER.warn(WARN.STEP_UP_REFUSED, "the return repeats a parameter or cannot be decoded");
            return BffProblem.INVALID_REQUEST.response().build();
        }
        return completeStepUp(request, parsed.get());
    }

    /**
     * Completes a login for a request that carries the session cookie: the target of the navigation page
     * {@link #callback} answers a login's return with under {@code SameSite=Strict}. The session the
     * browser holds is ended and replaced by the new one ({@code SESSION-4}).
     *
     * @param request the request
     * @return {@code 302} to the return address, with the session cookie set and the pending-login cookie
     *         cleared; {@code 400} for a return that carries no pending-login cookie of its login or that
     *         the identity provider refused; {@code 502} and {@code 503} as {@link #login} answers them;
     *         {@code 404} when the session cookie is not {@code SameSite=Strict}
     */
    public BffResponse loginReturn(BffRequest request) {
        if (!settings.navigatesByPage()) {
            return BffProblem.NOT_FOUND.response().build();
        }
        Optional<CallbackParameters> parsed = parameters(request);
        if (parsed.isEmpty()) {
            LOGGER.warn(WARN.LOGIN_REFUSED, "the return repeats a parameter or cannot be decoded");
            return BffProblem.INVALID_REQUEST.response().build();
        }
        Optional<PendingLoginCookie> cookie = PendingLoginCookie.read(request.cookieHeader())
                .filter(candidate -> candidate.belongsTo(parsed.get().state()));
        if (cookie.isEmpty()) {
            LOGGER.warn(WARN.LOGIN_REFUSED, "the request carries no pending-login cookie for the return's state");
            return BffProblem.LOGIN_REFUSED.response().build();
        }
        return completeLogin(request, cookie.get(), parsed.get());
    }

    /**
     * Serves the session-info view ({@code BFF-9}): the outcome of the session module's view, unchanged.
     *
     * @param request the request; its {@code claims} query parameter selects claims
     * @return the outcome's status, headers and body
     */
    public BffResponse sessionInfo(BffRequest request) {
        SessionInfoOutcome outcome = parts.sessionInfo().view(request.cookieHeader(),
                request.queryParameter(CLAIMS_PARAMETER).orElse(null));
        BffResponse.Builder response = BffResponse.status(outcome.status());
        outcome.headers().forEach(response::header);
        return response.content(JsonWriter.write(outcome.body())).build();
    }

    private BffResponse completeLogin(BffRequest request, PendingLoginCookie cookie, CallbackParameters parameters) {
        List<String> clearing = List.of(PendingLoginCookie.clearingSetCookieHeader());
        Optional<FlowContext> context = parts.pendingLogins().take(cookie.reference(), cookie.binding());
        if (context.isEmpty()) {
            return loginRefused("the pending login has expired or was already used", clearing);
        }
        if (cookie.foreign() && holdsAdmittedSession(request)) {
            LOGGER.debug("A login a page of another site started returns to a live session: the session is kept");
            return answer(FOUND).header(BffResponse.LOCATION, storedReturnAddress(cookie)).cookies(clearing).build();
        }
        SessionStepUp.Grant grant;
        SessionRecord sessionRecord;
        try {
            grant = parts.engine().redeem(context.get(), parameters);
            sessionRecord = parts.engine().loginRecord(grant.idToken());
        } catch (ClientAuthenticationFailedException _) {
            LOGGER.error(ERROR.CLIENT_AUTHENTICATION_REFUSED, CODE_EXCHANGE);
            return loginRefused(ClientAuthenticationFailedException.class.getSimpleName(), clearing);
        } catch (TransportException e) {
            // A code the provider rejects is the request's fault; any other transport failure is the provider's.
            return e instanceof CredentialRejectedException
                    ? loginRefused(e.getClass().getSimpleName(), clearing)
                    : providerUnusable(CODE_EXCHANGE, e, clearing);
        } catch (TokenSheriffException | IllegalStateException | IllegalArgumentException e) {
            return loginRefused(e.getClass().getSimpleName(), clearing);
        }
        // Before the session exists: an augmentor or a return-address policy that fails leaves no session behind.
        Map<String, Object> augmented = parts.hooks().augmentation().valuesOf(sessionRecord);
        String target = storedReturnAddress(cookie);
        Optional<BoundSession> bound;
        try {
            bound = parts.sessions().bind(request.cookieHeader(), sessionRecord, grant.tokens());
        } catch (SessionCapacityExceededException _) {
            return capacityReached("session store", clearing);
        }
        if (bound.isEmpty()) {
            return loginRefused("the session ended while the login completed", clearing);
        }
        parts.hooks().augmentation().remember(bound.get().session(), augmented, parts.sessions());
        List<String> cookies = new ArrayList<>(bound.get().setCookieHeaders());
        cookies.addAll(clearing);
        LOGGER.info(INFO.LOGIN_COMPLETED, sessionRecord.iss());
        return answer(FOUND).header(BffResponse.LOCATION, target).cookies(cookies).build();
    }

    private BffResponse completeStepUp(BffRequest request, CallbackParameters parameters) {
        SessionStepUp stepUp = Objects.requireNonNull(parts.stepUp(), "the step-up is switched on");
        StepUpCompletion completion;
        AtomicBoolean redeeming = new AtomicBoolean();
        try {
            completion = stepUp.complete(request.cookieHeader(), parameters.state(), context -> {
                redeeming.set(true);
                SessionStepUp.Grant grant = parts.engine().redeem(context, parameters);
                redeeming.set(false);
                return grant;
            });
        } catch (ClientAuthenticationFailedException _) {
            LOGGER.error(ERROR.CLIENT_AUTHENTICATION_REFUSED, STEP_UP_CODE_EXCHANGE);
            return stepUpRefused(ClientAuthenticationFailedException.class.getSimpleName());
        } catch (TransportException e) {
            return e instanceof CredentialRejectedException
                    ? stepUpRefused(e.getClass().getSimpleName())
                    : providerUnusable(STEP_UP_CODE_EXCHANGE, e);
        } catch (TokenSheriffException e) {
            return stepUpRefused(e.getClass().getSimpleName());
        } catch (IllegalStateException | IllegalArgumentException e) {
            if (!redeeming.get()) {
                // Outside the exchange nothing of the request is at fault: the session's stores failed.
                throw e;
            }
            return stepUpRefused(e.getClass().getSimpleName());
        }
        return switch (completion.kind()) {
            case NO_SESSION, SESSION_GONE -> BffProblem.NO_SESSION.response().build();
            case UNKNOWN_TRANSACTION -> stepUpRefused("no started step-up of this session matches the return");
            case SUPERSEDED -> BffProblem.SUPERSEDED.response().build();
            case COMPLETED -> stepUpCompleted(completion);
        };
    }

    /**
     * The session is re-issued by now and its former cookie retired, so every answer carries the new one, also
     * when the application's return-address policy fails.
     */
    private BffResponse stepUpCompleted(StepUpCompletion completion) {
        LOGGER.info(INFO.STEP_UP_COMPLETED);
        revokeReplaced(completion.replaced());
        List<String> cookies = completion.setCookieHeaders();
        try {
            String target = returnAddress(Objects.requireNonNull(completion.verified()).pendingAction());
            return answer(FOUND).header(BffResponse.LOCATION, target).cookies(cookies).build();
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            // Deliberate broad catch: ReturnAddressPolicy is an open set of application beans that declares no
            // throws. The type is logged, never the message, which can quote the address.
            LOGGER.error(ERROR.UNEXPECTED_FAILURE, settings.navigatesByPage() ? settings.paths().stepUpReturn()
                    : settings.paths().callback(), e.getClass().getSimpleName());
            return BffProblem.UNEXPECTED_FAILURE.response().cookies(cookies).build();
        }
    }

    /** Revokes the grant the step-up replaced, best effort: the step-up is written, whatever the provider says. */
    private void revokeReplaced(StepUpCompletion.@Nullable ReplacedGrant replaced) {
        if (replaced == null) {
            return;
        }
        try {
            parts.engine().revokeReplaced(replaced);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            // Deliberate broad catch: the RevocationClient bean is an open set of application replacements that
            // declares no throws, and its failure must not cost the browser the cookie of the re-issued session.
            // The type is logged, never the message, which can quote a token.
            LOGGER.warn(WARN.REPLACED_GRANT_NOT_REVOKED, e.getClass().getSimpleName());
        }
    }

    /** The provider's metadata was not available: the session is ended here, and nothing is revoked. */
    private BffResponse logoutLocally(BffRequest request, List<String> clearing, TokenSheriffException cause) {
        try {
            parts.sessions().end(request.cookieHeader());
        } catch (IllegalStateException e) {
            return logoutFailed(clearing, e);
        }
        LOGGER.warn(WARN.LOGOUT_LOCAL_ONLY, cause.getClass().getSimpleName());
        return answer(NO_CONTENT).cookies(clearing).build();
    }

    private static BffResponse logoutFailed(List<String> clearing, IllegalStateException cause) {
        LOGGER.error(ERROR.LOGOUT_FAILED, cause.getClass().getSimpleName());
        return BffProblem.LOGOUT_FAILED.response().cookies(clearing).build();
    }

    private static Optional<CallbackParameters> parameters(BffRequest request) {
        String rawQuery = request.rawQuery();
        try {
            return Optional.of(CallbackParameters.parse(rawQuery == null ? "" : rawQuery));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    /** The address the pending-login cookie carries is put to the policy again; an empty one is none. */
    private String storedReturnAddress(PendingLoginCookie cookie) {
        return returnAddress(cookie.returnAddress().isEmpty() ? null : cookie.returnAddress());
    }

    private String returnAddress(@Nullable String requested) {
        return Objects.requireNonNull(parts.hooks().returnAddresses().allowed(requested),
                "the ReturnAddressPolicy must not return null");
    }

    /** @return the anti-CSRF check the endpoints run on, for the routes that apply it to the application */
    CsrfDefence csrf() {
        return parts.hooks().csrf();
    }

    private static BffResponse loginRefused(String reason, List<String> cookies) {
        LOGGER.warn(WARN.LOGIN_REFUSED, reason);
        return BffProblem.LOGIN_REFUSED.response().cookies(cookies).build();
    }

    private static BffResponse stepUpRefused(String reason) {
        LOGGER.warn(WARN.STEP_UP_REFUSED, reason);
        return BffProblem.STEP_UP_REFUSED.response().build();
    }

    private static BffResponse capacityReached(String store, List<String> cookies) {
        LOGGER.warn(WARN.CAPACITY_REACHED, store);
        return BffProblem.CAPACITY_REACHED.response().cookies(cookies).build();
    }

    private static BffResponse providerUnusable(String operation, RuntimeException cause) {
        return providerUnusable(operation, cause, List.of());
    }

    /** The failure's type is logged, never its message: it can quote what the provider answered. */
    private static BffResponse providerUnusable(String operation, RuntimeException cause, List<String> cookies) {
        LOGGER.warn(WARN.PROVIDER_UNUSABLE, operation, cause.getClass().getSimpleName());
        return BffProblem.PROVIDER_UNUSABLE.response().cookies(cookies).build();
    }

    /**
     * A page of this origin that navigates on, by a refresh and by a link for a browser that does not follow
     * it. The target is escaped for HTML; the page loads nothing and runs no script.
     */
    private static BffResponse navigationPage(String target, List<String> cookies) {
        String escaped = escapeHtml(target);
        return answer(OK)
                .header(CONTENT_SECURITY_POLICY, NO_CONTENT_POLICY)
                .cookies(cookies)
                .body(TEXT_HTML, "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                        + "<meta http-equiv=\"refresh\" content=\"0;url=" + escaped + "\">"
                        + "<title>Continue</title></head><body><a href=\"" + escaped
                        + "\">Continue</a></body></html>")
                .build();
    }

    private static String escapeHtml(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(character);
            }
        }
        return escaped.toString();
    }

    private static BffResponse.Builder answer(int status) {
        return BffResponse.status(status).header(BffProblem.REFERRER_POLICY, BffProblem.NO_REFERRER);
    }

    /**
     * What the endpoints run on.
     *
     * @param engine            what the endpoints ask of the identity provider
     * @param pendingLogins     the pending-login store ({@code CLIENT-37})
     * @param sessions          the cookie-level seam of the session module ({@code SESSION-9})
     * @param sessionInfo       the session module's identity and session view ({@code SESSION-10})
     * @param stepUp            the step-up into the same session ({@code SESSION-8}), or {@code null} when
     *                          the step-up is off
     * @param backChannelLogout validates a logout token, or {@code null} when the back-channel logout is off
     * @param hooks             the anti-CSRF check and what the application supplies
     */
    record Parts(BffEngine engine, PendingAuthorizationStore pendingLogins, SessionCookieBinding sessions,
    SessionInfoView sessionInfo, @Nullable SessionStepUp stepUp, @Nullable BackChannelLogoutHandler backChannelLogout,
    Hooks hooks) {

        /**
         * @throws NullPointerException if a component that is always present is {@code null}
         */
        Parts {
            Objects.requireNonNull(engine, "engine must not be null");
            Objects.requireNonNull(pendingLogins, "pendingLogins must not be null");
            Objects.requireNonNull(sessions, "sessions must not be null");
            Objects.requireNonNull(sessionInfo, "sessionInfo must not be null");
            Objects.requireNonNull(hooks, "hooks must not be null");
        }
    }

    /**
     * The anti-CSRF check and the hooks of the application ({@code BFF-4}, {@code BFF-6}).
     *
     * @param csrf            the anti-CSRF check of unsafe requests
     * @param returnAddresses decides which address a browser is sent to after a login or a step-up
     * @param augmentation    the values the application adds to a session at login
     */
    record Hooks(CsrfDefence csrf, ReturnAddressPolicy returnAddresses, LoginAugmentation augmentation) {

        /**
         * @throws NullPointerException if a component is {@code null}
         */
        Hooks {
            Objects.requireNonNull(csrf, "csrf must not be null");
            Objects.requireNonNull(returnAddresses, "returnAddresses must not be null");
            Objects.requireNonNull(augmentation, "augmentation must not be null");
        }
    }
}
