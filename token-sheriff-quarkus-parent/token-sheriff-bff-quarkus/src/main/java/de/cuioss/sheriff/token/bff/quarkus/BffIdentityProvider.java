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

import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;

import java.util.Map;
import java.util.Set;

/**
 * Builds the {@link SecurityIdentity} of a request from its session ({@code BFF-5}).
 * <p>
 * The work blocks — a due session is refreshed at the identity provider first ({@code BFF-10}) — so it is
 * handed to {@link AuthenticationRequestContext#runBlocking}, which runs it on a worker thread: nothing of
 * it runs on the event loop.
 *
 * <h2>The identity</h2>
 * <ul>
 *   <li>The principal's name is the session's {@code sub}.</li>
 *   <li>The roles are the session's groups, as they stand after the refresh.</li>
 *   <li>The attributes are the session's identity values under their claim names — {@value #ISS},
 *       {@value #SUB}, {@value #SID}, {@value #ACR}, {@value #AMR}, {@value #AUTH_TIME}, each only when the
 *       session holds it — and the values the application's {@link SessionAugmentor}s added at login. No
 *       token is among them.</li>
 * </ul>
 * A request the {@link SessionGate} does not admit fails with an {@link AuthenticationFailedException} that
 * carries no message.
 *
 * @since 1.0
 */
@ApplicationScoped
public class BffIdentityProvider implements IdentityProvider<SessionAuthenticationRequest> {

    /** The attribute that holds the session's issuer, a {@link String}. */
    public static final String ISS = "iss";

    /** The attribute that holds the session's subject, a {@link String}. */
    public static final String SUB = "sub";

    /** The attribute that holds the identity provider's session id, a {@link String}. */
    public static final String SID = "sid";

    /** The attribute that holds the authentication context class, a {@link String}. */
    public static final String ACR = "acr";

    /** The attribute that holds the authentication methods, a {@link java.util.List} of {@link String}. */
    public static final String AMR = "amr";

    /** The attribute that holds the time of the authentication, a {@link java.time.Instant}. */
    public static final String AUTH_TIME = "auth_time";

    /** The attribute names that are the session's; a value of an augmentor under one of them is not passed on. */
    static final Set<String> SESSION_ATTRIBUTES = Set.of(ISS, SUB, SID, ACR, AMR, AUTH_TIME);

    private final Instance<SessionGate> gate;

    /**
     * @param gate admits a request by its session; resolved only when the extension is switched on
     */
    BffIdentityProvider(Instance<SessionGate> gate) {
        this.gate = gate;
    }

    @Override
    public Class<SessionAuthenticationRequest> getRequestType() {
        return SessionAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(SessionAuthenticationRequest request,
            AuthenticationRequestContext context) {
        return context.runBlocking(() -> identityOf(request));
    }

    private SecurityIdentity identityOf(SessionAuthenticationRequest request) {
        SessionGate.Admission admission = gate.get().admit(request.cookieHeader());
        request.setCookieHeaders(admission.setCookieHeaders());
        ResolvedSession session = admission.session();
        if (session == null) {
            throw new AuthenticationFailedException();
        }
        return identityOf(session.sessionRecord(), admission.values());
    }

    /**
     * @param sessionRecord the session's record
     * @param values        the values the application's augmentors added at login
     * @return the identity of a request of that session
     */
    static SecurityIdentity identityOf(SessionRecord sessionRecord, Map<String, Object> values) {
        QuarkusSecurityIdentity.Builder identity = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal(sessionRecord.sub()))
                .addRoles(Set.copyOf(sessionRecord.groups()))
                .addAttribute(ISS, sessionRecord.iss())
                .addAttribute(SUB, sessionRecord.sub())
                .addAttribute(AMR, sessionRecord.amr());
        if (sessionRecord.sid() != null) {
            identity.addAttribute(SID, sessionRecord.sid());
        }
        if (sessionRecord.acr() != null) {
            identity.addAttribute(ACR, sessionRecord.acr());
        }
        if (sessionRecord.authTime() != null) {
            identity.addAttribute(AUTH_TIME, sessionRecord.authTime());
        }
        // A name of the session's is never the application's, also when the session has no value for it: an
        // absent acr or auth_time must read as absent, not as what an augmentor stored under that name.
        values.forEach((name, value) -> {
            if (!SESSION_ATTRIBUTES.contains(name)) {
                identity.addAttribute(name, value);
            }
        });
        return identity.build();
    }
}
