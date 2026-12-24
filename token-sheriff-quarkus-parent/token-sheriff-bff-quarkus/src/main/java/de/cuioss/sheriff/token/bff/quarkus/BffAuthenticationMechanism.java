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

import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import io.quarkus.arc.lookup.LookupIfProperty;
import io.quarkus.arc.properties.StringValueMatch;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import org.eclipse.microprofile.config.Config;
import org.jspecify.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The identity filter of the extension ({@code BFF-5}): authenticates a request by its session cookie and
 * challenges one without a session. While the extension is switched off Quarkus does not find the bean, so an
 * application with the extension on its classpath behaves as without it: Basic authentication, which Quarkus
 * enables by itself only without another mechanism, stays enabled.
 *
 * <h2>Which requests it authenticates</h2>
 * Every request that carries a readable session cookie, except those to the extension's own paths. The
 * flow endpoints decide about the session themselves. The session-info endpoint is polled, and a poll must
 * not keep a session alive: the filter records no access for it and refreshes no token ({@code BFF-9}).
 * <p>
 * The session is resolved, refreshed and its access recorded by {@link BffIdentityProvider}, off the event
 * loop. A request whose cookie names no live session goes on without an identity — as a request without a
 * cookie does — and the application's authorization decides whether that needs a challenge. The
 * {@code Set-Cookie} values the session module asks for are added to the answer: those of the recorded
 * access, or the clearing cookies of a session a refresh found gone.
 * <p>
 * The anti-CSRF check runs before this filter ({@code BffRoutes}), so a request it refuses is never
 * authenticated: no access is recorded and no token refreshed for it.
 *
 * <h2>The challenge</h2>
 * A navigation — a {@code GET} with {@code Sec-Fetch-Mode: navigate}, or without that header and with an
 * {@code Accept} that names {@code text/html} — is answered {@code 302} to the login start, with the
 * request's address as the address to return to. Every other request is answered {@code 401} with a problem
 * document whose {@code login} member names the login start: a script cannot follow a redirect to the
 * identity provider, so it is told where to send the browser. The session-info endpoint is never
 * redirected. Nothing the request sent is echoed but its own address in the {@code return} parameter,
 * percent-encoded, which the login start checks by the {@link ReturnAddressPolicy}.
 * <p>
 * The answer is the same whichever way Quarkus asks for it: a path-based permission has this class send it, and
 * a REST endpoint protected by annotation is given the status and the headers, with the document added by
 * {@link BffChallengeFilter}.
 *
 * @since 1.0
 */
@ApplicationScoped
@LookupIfProperty(name = BffRuntimeConfig.ENABLED, stringValue = BffAuthenticationMechanism.TRUE_VALUES,
        match = StringValueMatch.REGEX)
public class BffAuthenticationMechanism implements HttpAuthenticationMechanism {

    private static final String GET = "GET";
    private static final String SEC_FETCH_MODE = "Sec-Fetch-Mode";
    private static final String NAVIGATE = "navigate";
    private static final String ACCEPT = "Accept";
    private static final String TEXT_HTML = "text/html";
    private static final int FOUND = 302;
    private static final String REQUESTED_CHALLENGE = "token-sheriff.bff.challenge";

    /**
     * Every spelling of {@code true} the configuration accepts for {@code sheriff.bff.enabled}: the lookup
     * condition compares text. White space around the value is accepted, as the configuration trims it.
     */
    static final String TRUE_VALUES = "(?iu)\\s*(?:true|1|yes|y|on|ja|j|si|sim|oui)\\s*";

    private final boolean enabled;
    private final Instance<BffSettings> settings;
    private final Instance<ServerSessionCookieBinding> sessions;

    /**
     * @param config   the application's configuration
     * @param settings the extension's settings; resolved only when the extension is switched on
     * @param sessions reads the session cookie; resolved only when the extension is switched on
     */
    BffAuthenticationMechanism(Config config, Instance<BffSettings> settings,
            Instance<ServerSessionCookieBinding> sessions) {
        this.enabled = BffConfigMapper.isEnabled(config);
        this.settings = settings;
        this.sessions = sessions;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviderManager) {
        if (!enabled || settings.get().paths().isOwn(BffRoutes.relativePath(context))) {
            return Uni.createFrom().nullItem();
        }
        String cookieHeader = BffRoutes.cookieHeader(context.request());
        if (sessions.get().handle(cookieHeader).isEmpty()) {
            return Uni.createFrom().nullItem();
        }
        SessionAuthenticationRequest request = new SessionAuthenticationRequest(cookieHeader);
        return identityProviderManager.authenticate(request)
                .onItemOrFailure().transformToUni((identity, failure) -> {
            addCookies(context, request.setCookieHeaders());
            if (failure == null || failure instanceof AuthenticationFailedException) {
                // Not admitted: the request goes on without an identity.
                return Uni.createFrom().item(identity);
            }
            return Uni.createFrom().failure(failure);
        });
    }

    /**
     * Adds the cookies to the answer the application is about to make, and has no cache store it
     * ({@code BFF-2}). The application sets its own {@code Cache-Control} after this, so the header is replaced
     * when the answer's headers are written.
     */
    private static void addCookies(RoutingContext context, List<String> setCookieHeaders) {
        if (setCookieHeaders.isEmpty()) {
            return;
        }
        setCookieHeaders.forEach(header -> context.response().headers().add(BffResponse.SET_COOKIE, header));
        context.addHeadersEndHandler(
                _ -> context.response().headers().set(BffResponse.CACHE_CONTROL, BffResponse.NO_STORE));
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        if (!enabled) {
            return Uni.createFrom().nullItem();
        }
        BffResponse challenge = challenge(context);
        context.put(REQUESTED_CHALLENGE, challenge);
        Map<CharSequence, String> headers = new LinkedHashMap<>();
        // Without the media type: it belongs to the body, which the caller does not get.
        challenge.headers().stream().filter(header -> !BffResponse.CONTENT_TYPE.equals(header.name()))
                .forEach(header -> headers.put(header.name(), header.value()));
        return Uni.createFrom().item(new ChallengeData(challenge.status(), headers));
    }

    /**
     * @param context the request's routing context
     * @return the answer {@link #getChallenge} described to its caller, or {@code null} when it was not asked
     */
    static @Nullable BffResponse requestedChallenge(RoutingContext context) {
        return context.get(REQUESTED_CHALLENGE);
    }

    @Override
    public Uni<Boolean> sendChallenge(RoutingContext context) {
        if (!enabled) {
            return Uni.createFrom().item(false);
        }
        BffRoutes.write(context, challenge(context));
        return Uni.createFrom().item(true);
    }

    private BffResponse challenge(RoutingContext context) {
        return isNavigation(context)
                ? BffResponse.status(FOUND).header(BffProblem.REFERRER_POLICY, BffProblem.NO_REFERRER)
                .header(BffResponse.LOCATION, loginAddress(context)).build()
                : BffProblem.noSession(BffRoutes.mountPoint(context) + settings.get().paths().login()).build();
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return Set.of(SessionAuthenticationRequest.class);
    }

    @Override
    public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
        if (!enabled) {
            return Uni.createFrom().nullItem();
        }
        return Uni.createFrom().item(new HttpCredentialTransport(HttpCredentialTransport.Type.COOKIE,
                settings.get().sessionCookie().name()));
    }

    private boolean isNavigation(RoutingContext context) {
        HttpServerRequest request = context.request();
        if (!GET.equals(request.method().name())
                || settings.get().paths().sessionInfo().equals(BffRoutes.relativePath(context))) {
            return false;
        }
        String mode = request.getHeader(SEC_FETCH_MODE);
        if (mode != null) {
            return NAVIGATE.equals(mode);
        }
        String accept = request.getHeader(ACCEPT);
        return accept != null && accept.contains(TEXT_HTML);
    }

    /** The request's own address, as the server received it, is the address to return to. */
    private String loginAddress(RoutingContext context) {
        return BffRoutes.mountPoint(context) + settings.get().paths().login() + "?" + BffEndpoints.RETURN_PARAMETER
                + "=" + URLEncoder.encode(context.request().uri(), StandardCharsets.UTF_8);
    }
}
