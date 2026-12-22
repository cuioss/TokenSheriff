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
package de.cuioss.sheriff.token.session.external;

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.PersistOutcome;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A {@link SessionCookieBinding} written outside the session module, against its published types only — the
 * shape of a binding that seals the session into the cookie. It holds no index by subject or {@code sid}:
 * the only way to a session is the value of its cookie, so it cannot end a session on behalf of the identity
 * provider, and a re-issue cannot retire the value an earlier cookie carried.
 * <p>
 * A real sealed-cookie binding encrypts the state into the cookie value. This fixture keeps the state under
 * an opaque value instead, which is enough to show that the seam can be implemented from outside.
 */
final class SealedCookieBindingFixture implements SessionCookieBinding {

    private static final String NAME = "__Host-sealed-session";
    private static final String ATTRIBUTES = "; Path=/; Secure; HttpOnly; SameSite=Lax";

    private final Object snapshotOwner = new Object();
    private final Clock clock;
    private final Duration lifetime;
    private final Map<String, Sealed> sealedByValue = new ConcurrentHashMap<>();
    private final AtomicLong values = new AtomicLong();
    private final AtomicLong references = new AtomicLong();

    SealedCookieBindingFixture(Clock clock, Duration lifetime) {
        this.clock = clock;
        this.lifetime = lifetime;
    }

    @Override
    public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
            StoredToken tokens) {
        valueOf(cookieHeader).ifPresent(sealedByValue::remove);
        return Optional.of(seal(new Sealed(sessionRecord, tokens, clock.instant().plus(lifetime),
                references.incrementAndGet())));
    }

    @Override
    public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
        return valueOf(cookieHeader).map(sealedByValue::get)
                .filter(sealed -> clock.instant().isBefore(sealed.deadline()))
                .map(this::snapshot);
    }

    @Override
    public List<String> recordAccess(@Nullable String cookieHeader) {
        return List.of();
    }

    @Override
    public PersistResult persist(ResolvedSession basis, SessionRecord replacement) {
        return find(basis)
                .map(found -> new PersistResult(PersistOutcome.WRITTEN,
                        seal(new Sealed(replacement, found.tokens(), found.deadline(), found.reference()))
                                .setCookieHeaders()))
                .orElseGet(() -> new PersistResult(PersistOutcome.GONE, List.of()));
    }

    @Override
    public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
        return find(basis).map(found -> seal(new Sealed(replacement, tokens, found.deadline(), found.reference())));
    }

    @Override
    public Optional<StoredToken> tokens(ResolvedSession session) {
        return find(session).map(Sealed::tokens);
    }

    @Override
    public Optional<StoredToken> end(@Nullable String cookieHeader) {
        return valueOf(cookieHeader).map(sealedByValue::remove).map(Sealed::tokens);
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        return 0;
    }

    @Override
    public IdpTermination idpTermination() {
        return IdpTermination.UNSUPPORTED;
    }

    @Override
    public List<String> clearingSetCookieHeaders() {
        return List.of(NAME + "=; Max-Age=0" + ATTRIBUTES);
    }

    private BoundSession seal(Sealed sealed) {
        String value = "sealed-" + values.incrementAndGet();
        sealedByValue.put(value, sealed);
        return new BoundSession(snapshot(sealed), List.of(NAME + "=" + value + "; Max-Age="
                + Duration.between(clock.instant(), sealed.deadline()).toSeconds() + ATTRIBUTES));
    }

    private ResolvedSession snapshot(Sealed sealed) {
        return ResolvedSession.of(sealed.sessionRecord(), sealed.deadline(), sealed.deadline(), snapshotOwner,
                sealed.reference());
    }

    /** The newest sealed state of the session a snapshot of this binding names. */
    private Optional<Sealed> find(ResolvedSession basis) {
        if (!basis.isResolvedBy(snapshotOwner)) {
            throw new IllegalArgumentException("the session was resolved by another binding");
        }
        return sealedByValue.values().stream()
                .filter(sealed -> sealed.reference() == basis.sessionReference())
                .filter(sealed -> sealed.sessionRecord().equals(basis.sessionRecord()))
                .findFirst();
    }

    private static Optional<String> valueOf(@Nullable String cookieHeader) {
        if (cookieHeader == null || !cookieHeader.startsWith(NAME + "=")) {
            return Optional.empty();
        }
        return Optional.of(cookieHeader.substring(NAME.length() + 1));
    }

    private record Sealed(SessionRecord sessionRecord, StoredToken tokens, Instant deadline, long reference) {
    }
}
