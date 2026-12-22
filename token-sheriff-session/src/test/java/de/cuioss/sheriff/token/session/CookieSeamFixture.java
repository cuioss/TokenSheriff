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

import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/**
 * The fixture of the cookie-seam tests: a {@link ServerSessionCookieBinding} over a
 * {@link ServerSessionBinding} with a settable clock, a recording token store and the session-ended events,
 * and the ID tokens a step-up or a view reads.
 */
public final class CookieSeamFixture {

    static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    static final Duration LIFETIME = Duration.ofHours(1);
    static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    static final String ISS = "https://issuer.example.com";
    static final String SUB = "sub-alice";

    final MutableClock clock = new MutableClock(T0);
    final RecordingTokenStore tokenStore;
    final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    final ServerSessionBinding sessionBinding;
    final ServerSessionCookieBinding cookieBinding;

    CookieSeamFixture() {
        this(new RecordingTokenStore());
    }

    CookieSeamFixture(RecordingTokenStore tokenStore) {
        this.tokenStore = tokenStore;
        this.sessionBinding = new ServerSessionBinding(
                SessionConfiguration.builder().lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock, List.of(events::add));
        this.cookieBinding = new ServerSessionCookieBinding(sessionBinding,
                ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, ServerSessionCookieBinding.SameSite.LAX, clock);
    }

    /** The record of a login of {@link #SUB} at {@link #ISS} with a password, one minute before {@link #T0}. */
    static SessionRecord loginRecord() {
        return loginRecord(SUB);
    }

    static SessionRecord loginRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid("sid-login").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-login")).build();
    }

    static StoredToken tokens(String accessToken, @Nullable String idToken) {
        return new StoredToken(accessToken, "refresh-" + accessToken, idToken, null, null, null);
    }

    /** Logs in and answers the {@code Cookie} header the browser sends from then on. */
    String login(SessionRecord sessionRecord, StoredToken tokens) {
        return cookieHeader(cookieBinding.bind(null, sessionRecord, tokens).orElseThrow(
                () -> new AssertionError("the login must bind a session")));
    }

    String login() {
        return login(loginRecord(), tokens("at-login", null));
    }

    /** The {@code Cookie} header a browser sends after it stored the session's {@code Set-Cookie}. */
    static String cookieHeader(BoundSession bound) {
        return cookieHeader(bound.setCookieHeaders());
    }

    static String cookieHeader(List<String> setCookieHeaders) {
        if (setCookieHeaders.size() != 1) {
            throw new AssertionError("expected one Set-Cookie value, but got " + setCookieHeaders.size());
        }
        String setCookie = setCookieHeaders.getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    /**
     * A compact JWS over {@code jsonBody}. Its signature is a placeholder: the callers under test read a
     * token the engine has already validated and check no signature.
     */
    static String jwt(String jsonBody) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(jsonBody.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }

    /** The JSON body of an ID token of {@code sub} at {@code iss}, with {@code members} added. */
    public static String body(String iss, String sub, String members) {
        return "{\"iss\":\"" + iss + "\",\"sub\":\"" + sub + "\"" + (members.isEmpty() ? "" : "," + members) + "}";
    }

    /**
     * An ID token as the validation pipeline builds it from {@code jsonBody}: the claims its default
     * mappers map, and the raw token they were mapped from.
     */
    public static IdTokenContent idToken(String jsonBody) {
        ParserConfig parserConfig = ParserConfig.builder().build();
        MapRepresentation body;
        try {
            body = MapRepresentation.fromJson(parserConfig.getDslJson(), jsonBody);
        } catch (IOException e) {
            throw new AssertionError("the scripted token body is not JSON", e);
        }
        String rawToken = jwt(jsonBody);
        JwtHeader header = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
        DecodedJwt decodedJwt = new DecodedJwt(header, body, null, new String[]{"", "", ""}, rawToken);
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISS)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .build();
        return new IdTokenContent(new TokenBuilder(issuerConfig, new SecurityEventCounter()).mapClaims(decodedJwt),
                rawToken);
    }
}
