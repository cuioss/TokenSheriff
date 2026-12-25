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
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthorizationRedirect;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.client.pending.InMemoryPendingAuthorizationStore;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionInfoContributor;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.StepUpCompletion;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The endpoints of the extension over the real stores of the session module and the client engine, with the
 * identity provider replaced by {@link ScriptedEngine}.
 * <p>
 * The settings come through {@link BffConfigMapper#map} from the properties a test passes, so every test
 * runs on a configuration the mapper accepted.
 */
final class BffFixture {

    static final String ISSUER = "https://issuer.example.com";
    static final String CLIENT_ID = "bff-client";
    static final String REDIRECT_URI = "https://app.example.com/auth/callback";
    static final String SOURCE = "192.0.2.7";
    static final String SUBJECT = "sub-alice";
    static final String ACCESS_TOKEN = "at-login";
    static final BffRequest.Proof SAME_ORIGIN = new BffRequest.Proof(null, "same-origin", null);

    /** The default policy of an application mounted at the root. */
    static final ReturnAddressPolicy SAME_ORIGIN_PATHS = requested -> ReturnAddresses.checked(requested, "/");

    final ScriptedEngine engine;
    final BffSettings settings;
    final ServerSessionBinding sessionBinding;
    final ServerSessionCookieBinding sessions;
    final InMemoryPendingAuthorizationStore pendingLogins;
    final SessionInfoView sessionInfo;
    final BffEndpoints endpoints;
    final SessionSideTable sideTable;
    final CsrfTokens csrfTokens;
    final LoginAugmentation augmentation;

    BffFixture() {
        this(Map.of());
    }

    BffFixture(Map<String, String> properties) {
        this(properties, binding -> binding, null);
    }

    /**
     * @param properties        the properties added to {@link #baseProperties()}
     * @param sessionsDecorator wraps the cookie-level seam the endpoints and the step-up are given
     * @param backChannelLogout the back-channel logout handler, or {@code null} to leave it off
     */
    BffFixture(Map<String, String> properties, UnaryOperator<SessionCookieBinding> sessionsDecorator,
            @Nullable BackChannelLogoutHandler backChannelLogout) {
        this(properties, sessionsDecorator, backChannelLogout, Application.NONE);
    }

    /**
     * @param properties        the properties added to {@link #baseProperties()}
     * @param sessionsDecorator wraps the cookie-level seam the endpoints and the step-up are given
     * @param backChannelLogout the back-channel logout handler, or {@code null} to leave it off
     * @param application       the hooks the application supplies
     */
    BffFixture(Map<String, String> properties, UnaryOperator<SessionCookieBinding> sessionsDecorator,
            @Nullable BackChannelLogoutHandler backChannelLogout, Application application) {
        settings = BffConfigMapper.map(configOf(properties));
        sideTable = new SessionSideTable(InstantSource.system(), settings.limits().session().getMaxSessions());
        sessionBinding = new ServerSessionBinding(settings.limits().session(),
                new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), Clock.systemUTC(),
                List.of(sideTable));
        sessions = new ServerSessionCookieBinding(sessionBinding, settings.sessionCookie().name(),
                settings.sessionCookie().sameSite(), Clock.systemUTC());
        pendingLogins = new InMemoryPendingAuthorizationStore(settings.limits().pendingLogin(), Clock.systemUTC());
        engine = new ScriptedEngine(sessions);
        SessionCookieBinding seam = sessionsDecorator.apply(sessions);
        SessionStepUp stepUp = settings.limits().stepUpSettings()
                .map(stepUpSettings -> new SessionStepUp(seam, ISSUER, engine::initiateStepUp,
                        new StepUpResultVerifier(InstantSource.system(), stepUpSettings.allowedClockSkew()),
                        stepUpSettings.limits(), Clock.systemUTC()))
                .orElse(null);
        csrfTokens = new CsrfTokens(new SecureRandom());
        sessionInfo = new SessionInfoView(sessions, settings.sessionInfoClaims(),
                BffFixture::nativeClaimsOfToken, application.contributors(),
                settings.csrf().token() ? csrfTokens : null);
        augmentation = new LoginAugmentation(application.augmentors(), sideTable);
        endpoints = new BffEndpoints(settings, new BffEndpoints.Parts(engine, pendingLogins, seam, sessionInfo,
                stepUp, backChannelLogout, new BffEndpoints.Hooks(new CsrfDefence(settings.csrf(), seam, csrfTokens),
                        application.returnAddresses(), augmentation)));
    }

    /** The properties of a switched-on extension over a shared-secret client. */
    static Map<String, String> baseProperties() {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, ISSUER);
        properties.put(ClientRuntimeConfig.CLIENT_ID, CLIENT_ID);
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, REDIRECT_URI);
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        return properties;
    }

    static Config configOf(Map<String, String> properties) {
        Map<String, String> all = baseProperties();
        all.putAll(properties);
        return rawConfigOf(all);
    }

    /** A configuration of exactly {@code properties}, without the base properties. */
    static Config rawConfigOf(Map<String, String> properties) {
        return new SmallRyeConfigBuilder().withDefaultValues(properties).build();
    }

    static BffRequest get(@Nullable String cookieHeader, @Nullable String rawQuery) {
        return new BffRequest("GET", cookieHeader, rawQuery, SOURCE, null, BffRequest.Proof.NONE, "");
    }

    /** A {@code GET} a page of this origin caused. */
    static BffRequest sameOriginGet(@Nullable String cookieHeader, @Nullable String rawQuery) {
        return new BffRequest("GET", cookieHeader, rawQuery, SOURCE, null, SAME_ORIGIN, "");
    }

    /** A {@code POST} a page of this origin caused. */
    static BffRequest post(@Nullable String cookieHeader, @Nullable String body) {
        return post(cookieHeader, body, SAME_ORIGIN);
    }

    static BffRequest post(@Nullable String cookieHeader, @Nullable String body, BffRequest.Proof proof) {
        return new BffRequest("POST", cookieHeader, null, SOURCE, body, proof, "");
    }

    /**
     * The hooks an application supplies.
     *
     * @param returnAddresses the return-address policy
     * @param augmentors      the augmentors asked at a login
     * @param contributors    the contributors of the session-info view
     */
    record Application(ReturnAddressPolicy returnAddresses, List<SessionAugmentor> augmentors,
    List<SessionInfoContributor> contributors) {

        /** An application that supplies no hook: the extension's defaults. */
        static final Application NONE = new Application(SAME_ORIGIN_PATHS, List.of(), List.of());
    }

    /** The {@code name=value} pair of the one cookie named {@code name} a response sets. */
    static String cookiePair(BffResponse response, String name) {
        List<String> matching = response.headerValues(BffResponse.SET_COOKIE).stream()
                .filter(value -> value.startsWith(name + "=")).toList();
        if (matching.size() != 1) {
            throw new AssertionError("expected one Set-Cookie for " + name + ", but got " + matching.size());
        }
        String setCookie = matching.getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    /** The {@code state} of the authorization request a login or step-up start redirected to. */
    static String stateOf(BffResponse start) {
        String location = start.headerValues(BffResponse.LOCATION).getFirst();
        return location.substring(location.indexOf("state=") + "state=".length());
    }

    /** Runs a whole login and answers the {@code Cookie} header of the session it opened. */
    String login() {
        BffResponse start = endpoints.login(get(null, null));
        BffRequest request = get(cookiePair(start, PendingLoginCookie.NAME), "code=c1&state=" + stateOf(start));
        // With SameSite=Strict the callback only sends the browser on; the return completes the login.
        BffResponse completed = settings.navigatesByPage() ? endpoints.loginReturn(request)
                : endpoints.callback(request);
        return cookiePair(completed, settings.sessionCookie().name());
    }

    static String jwt(String jsonBody) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(jsonBody.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }

    static MapRepresentation parsed(String jsonBody) {
        try {
            return MapRepresentation.fromJson(ParserConfig.builder().build().getDslJson(), jsonBody);
        } catch (IOException e) {
            throw new AssertionError("the scripted token body is not JSON", e);
        }
    }

    /** An ID token as the validation pipeline hands it out, built without a signature check. */
    static IdTokenContent idToken(String jsonBody) {
        String rawToken = jwt(jsonBody);
        return new IdTokenContent(claimsOf(jsonBody, rawToken), rawToken);
    }

    /** An access token as the validation pipeline hands it out, built without a signature check. */
    static AccessTokenContent accessToken(String jsonBody) {
        String rawToken = jwt(jsonBody);
        return new AccessTokenContent(claimsOf(jsonBody, rawToken), rawToken);
    }

    private static Map<String, ClaimValue> claimsOf(String jsonBody, String rawToken) {
        JwtHeader header = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
        DecodedJwt decodedJwt = new DecodedJwt(header, parsed(jsonBody), null, new String[]{"", "", ""}, rawToken);
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .build();
        return new TokenBuilder(issuerConfig, new SecurityEventCounter()).mapClaims(decodedJwt);
    }

    /** The claims of a raw token of {@link #jwt}, in their JSON types. */
    static Map<String, Object> nativeClaimsOfToken(String rawToken) {
        String body = new String(Base64.getUrlDecoder().decode(rawToken.split("\\.")[1]), StandardCharsets.UTF_8);
        return parsed(body).toNativeClaims();
    }

    /**
     * The identity provider of a test: every answer is scripted, and what was asked is recorded.
     */
    static final class ScriptedEngine implements BffEngine {

        final List<FlowContext> contexts = new ArrayList<>();
        final List<StepUpChallenge> challenges = new ArrayList<>();
        int redemptions;
        int logouts;
        final List<StepUpCompletion.ReplacedGrant> revoked = new ArrayList<>();

        /** Thrown by {@link #revokeReplaced} when set, after the call was recorded. */
        @Nullable
        RuntimeException revokeFailure;

        /** Thrown by {@link #authorize} and {@link #initiateStepUp} when set. */
        @Nullable
        RuntimeException authorizeFailure;

        /** Thrown by {@link #redeem} when set. */
        @Nullable
        RuntimeException redeemFailure;

        /** Thrown by {@link #logout} when set, before anything is ended. */
        @Nullable
        RuntimeException logoutFailure;

        /** The end-session redirect {@link #logout} answers for a live session; none when {@code null}. */
        @Nullable
        String logoutRedirect;

        /** The members the next ID token carries besides {@code iss}, {@code sub} and {@code nonce}. */
        String idTokenMembers = "\"sid\":\"sid-1\",\"acr\":\"acr-login\",\"amr\":[\"pwd\"],\"auth_time\":"
                + Instant.now().minusSeconds(600).getEpochSecond() + ",\"groups\":[\"g-login\"]";

        /** The subject of the next ID token. */
        String subject = SUBJECT;

        /** The issuer of the next ID token. */
        String issuer = ISSUER;

        /** Runs while a code is redeemed, before the grant is answered: a logout, another write. */
        Runnable duringRedeem = () -> {
        };

        private final SessionCookieBinding sessions;

        ScriptedEngine(SessionCookieBinding sessions) {
            this.sessions = sessions;
        }

        @Override
        public AuthorizationRedirect authorize(Consumer<FlowContext> started) {
            FlowContext context = FlowContext.create(REDIRECT_URI);
            started.accept(context);
            throwIfSet(authorizeFailure);
            contexts.add(context);
            return new AuthorizationRedirect(ISSUER + "/authorize?response_mode=query&state=" + context.state(),
                    context);
        }

        @Override
        public StepUpRequest initiateStepUp(StepUpChallenge challenge) {
            throwIfSet(authorizeFailure);
            challenges.add(challenge);
            FlowContext context = FlowContext.create(REDIRECT_URI, challenge.getAcrValues().orElse(null),
                    challenge.getMaxAge().orElse(null));
            contexts.add(context);
            return new StepUpRequest(ISSUER + "/authorize?step-up=true&state=" + context.state(), context);
        }

        @Override
        public SessionStepUp.Grant redeem(FlowContext context, CallbackParameters parameters) {
            redemptions++;
            throwIfSet(redeemFailure);
            if (parameters.hasError() || !context.state().equals(parameters.state())) {
                throw new ClientProtocolException("the callback does not belong to the flow context");
            }
            duringRedeem.run();
            IdTokenContent idToken = idToken("{\"iss\":\"" + issuer + "\",\"sub\":\"" + subject + "\",\"nonce\":\""
                    + context.nonce() + "\"," + idTokenMembers + "}");
            return new SessionStepUp.Grant(idToken, new StoredToken(ACCESS_TOKEN, "refresh-" + redemptions,
                    idToken.getRawToken(), null, null, subject));
        }

        @Override
        public void revokeReplaced(StepUpCompletion.ReplacedGrant replaced) {
            revoked.add(replaced);
            throwIfSet(revokeFailure);
        }

        @Override
        public SessionRecord loginRecord(IdTokenContent idToken) {
            return LoginRecords.from(nativeClaimsOfToken(idToken.getRawToken()), idToken.getGroups());
        }

        @Override
        public LogoutResult logout(@Nullable String cookieHeader) {
            logouts++;
            throwIfSet(logoutFailure);
            boolean ended = sessions.end(cookieHeader).isPresent();
            return ended && logoutRedirect != null ? new LogoutResult(logoutRedirect, "logout-state")
                    : new LogoutResult(null, null);
        }

        private static void throwIfSet(@Nullable RuntimeException failure) {
            if (failure != null) {
                throw failure;
            }
        }
    }
}
