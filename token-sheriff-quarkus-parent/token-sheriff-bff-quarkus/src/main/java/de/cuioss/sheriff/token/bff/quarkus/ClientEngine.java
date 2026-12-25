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

import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.ParMode;
import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthenticationResult;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthorizationRedirect;
import de.cuioss.sheriff.token.client.flow.AuthorizationRequestOptions;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.ParClient;
import de.cuioss.sheriff.token.client.flow.ResponseMode;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionLogout;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.StepUpCompletion;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The {@link BffEngine} over the client engine, with the flow defaults of {@code BFF-3}:
 * <ul>
 *   <li>{@code response_mode=query}, through {@link ResponseMode#QUERY} ({@code CLIENT-18}). The engine's
 *       default is {@code form_post}; a cross-site form post would not carry the {@code SameSite=Lax}
 *       pending-login cookie, so the extension asks for {@code query} and owns the mitigation of the URL
 *       leak that reopens ({@link BffEndpoints});</li>
 *   <li>PKCE {@code S256}, which the engine always applies and refuses to go without;</li>
 *   <li>a pushed authorization request whenever the provider advertises the endpoint, unless the operator
 *       requires or disables it ({@link ParMode}).</li>
 * </ul>
 * DPoP and {@code private_key_jwt} are opt-in (ADR-0033 Q9): the flow and the client authentication this
 * class is given already carry them when the operator switched them on.
 * <p>
 * The provider's metadata is read through a supplier on every call and never held here, so the cache behind
 * the supplier decides how old it may be.
 *
 * @since 1.0
 */
final class ClientEngine implements BffEngine {

    private final ClientConfiguration configuration;
    private final Supplier<ProviderMetadata> metadata;
    private final Flow flow;
    private final Logout logout;
    private final RevocationClient revocationClient;
    private final Function<IdTokenContent, Map<String, Object>> claims;
    private final ParMode par;
    private final ParClient parClient;
    private final StepUpHandler stepUpHandler = new StepUpHandler();

    /**
     * @param configuration the client's configuration
     * @param metadata      resolves the provider's metadata; throws the engine's {@code TransportException}
     *                      when it is not available
     * @param flow          the authorization-code flow and what it authenticates and binds with
     * @param logout        what an RP-initiated logout runs on
     * @param revocation    revokes the grant a step-up replaced
     * @param claims        reads the claims of a validated ID token in their JSON types
     * @param settings      the extension's settings
     */
    ClientEngine(ClientConfiguration configuration, Supplier<ProviderMetadata> metadata, Flow flow, Logout logout,
            RevocationClient revocation, Function<IdTokenContent, Map<String, Object>> claims, BffSettings settings) {
        this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        this.flow = Objects.requireNonNull(flow, "flow must not be null");
        this.logout = Objects.requireNonNull(logout, "logout must not be null");
        this.revocationClient = Objects.requireNonNull(revocation, "revocation must not be null");
        this.claims = Objects.requireNonNull(claims, "claims must not be null");
        this.parClient = new ParClient(configuration);
        this.par = settings.flow().par();
    }

    @Override
    public AuthorizationRedirect authorize(Consumer<FlowContext> started) {
        ProviderMetadata resolved = metadata.get();
        if (pushes(resolved)) {
            return flow.codeFlow().authorizePushed(resolved, flow.clientAuthentication(), queryMode(), started);
        }
        AuthorizationRedirect redirect = flow.codeFlow().authorize(resolved, queryMode());
        started.accept(redirect.context());
        return redirect;
    }

    @Override
    public StepUpRequest initiateStepUp(StepUpChallenge challenge) {
        ProviderMetadata resolved = metadata.get();
        return pushes(resolved)
                ? stepUpHandler.initiatePushed(configuration, resolved, challenge, parClient, flow.clientAuthentication(),
                queryMode())
                : stepUpHandler.initiate(configuration, resolved, challenge, queryMode());
    }

    @Override
    public SessionStepUp.Grant redeem(FlowContext context, CallbackParameters parameters) {
        return grant(flow.codeFlow().exchange(metadata.get(), context, parameters, flow.clientAuthentication()),
                flow.tokenBinding());
    }

    /**
     * The token bundle of a redeemed code: the tokens as the provider issued them, the access token's
     * expiry, the subject of the ID token, the sender constraint the tokens are bound to and the resources the
     * login named, which a refresh names again ({@code CLIENT-36}).
     */
    static SessionStepUp.Grant grant(AuthenticationResult result, @Nullable ConstraintBinding tokenBinding) {
        IdTokenContent idToken = result.idToken();
        return new SessionStepUp.Grant(idToken, new StoredToken(result.accessToken().getRawToken(),
                result.refreshToken(), idToken.getRawToken(), tokenBinding,
                result.accessToken().getExpirationDateTime().toInstant(), idToken.getSubject().orElse(null),
                result.resources()));
    }

    @Override
    public void revokeReplaced(StepUpCompletion.ReplacedGrant replaced) {
        ProviderMetadata resolved = metadata.get();
        String refreshToken = replaced.tokens().refreshToken();
        try {
            if (!replaced.sameProviderSession() && refreshToken != null && !refreshToken.isBlank()) {
                revocationClient.revokeIfSupported(resolved, refreshToken, "refresh_token",
                        flow.clientAuthentication());
            }
        } finally {
            revocationClient.revokeIfSupported(resolved, replaced.tokens().accessToken(), "access_token",
                    flow.clientAuthentication());
        }
    }

    @Override
    public SessionRecord loginRecord(IdTokenContent idToken) {
        return LoginRecords.from(claims.apply(idToken), idToken.getGroups());
    }

    @Override
    public LogoutResult logout(@Nullable String cookieHeader) {
        Optional<SessionHandle> handle = logout.sessions().handle(cookieHeader);
        if (handle.isEmpty()) {
            return new LogoutResult(null, null);
        }
        // The metadata is resolved before the session is ended: SessionLogout takes it as an argument.
        ProviderMetadata resolved = metadata.get();
        return logout.sessionLogout().logout(handle.get(), resolved, flow.clientAuthentication(),
                logout.postLogoutRedirectUri(), null);
    }

    private boolean pushes(ProviderMetadata resolved) {
        return switch (par) {
            case REQUIRED -> true;
            case DISABLED -> false;
            case AUTO -> resolved.supportsPushedAuthorizationRequests();
        };
    }

    /** Built per call: the engine's flow types are initialised at run time in a native image. */
    private static AuthorizationRequestOptions queryMode() {
        return AuthorizationRequestOptions.builder().responseMode(ResponseMode.QUERY).build();
    }

    /**
     * The authorization-code flow and what it authenticates and binds with.
     *
     * @param codeFlow             the flow; it carries the DPoP sender constraint when DPoP is switched on
     * @param clientAuthentication how the client authenticates on the back channel
     * @param tokenBinding         the sender-constraint binding of the tokens the flow obtains, or
     *                             {@code null} for bearer tokens
     */
    record Flow(AuthorizationCodeFlow codeFlow, ClientAuthentication clientAuthentication,
    @Nullable ConstraintBinding tokenBinding) {
    }

    /**
     * What an RP-initiated logout runs on.
     *
     * @param sessions              reads the session handle of a request
     * @param sessionLogout         ends the session and logs it out at the provider
     * @param postLogoutRedirectUri the registered post-logout redirect URI, or {@code null}
     */
    record Logout(ServerSessionCookieBinding sessions, SessionLogout sessionLogout,
    @Nullable String postLogoutRedirectUri) {
    }
}
