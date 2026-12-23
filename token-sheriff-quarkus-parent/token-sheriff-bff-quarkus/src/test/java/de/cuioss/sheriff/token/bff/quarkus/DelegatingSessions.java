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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * A cookie-level seam that passes every call on to another one; a test overrides the one call it scripts.
 */
class DelegatingSessions implements SessionCookieBinding {

    private final SessionCookieBinding delegate;

    DelegatingSessions(SessionCookieBinding delegate) {
        this.delegate = delegate;
    }

    @Override
    public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
            StoredToken tokens) {
        return delegate.bind(cookieHeader, sessionRecord, tokens);
    }

    @Override
    public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
        return delegate.resolve(cookieHeader);
    }

    @Override
    public List<String> recordAccess(@Nullable String cookieHeader) {
        return delegate.recordAccess(cookieHeader);
    }

    @Override
    public PersistResult persist(ResolvedSession basis, SessionRecord replacement) {
        return delegate.persist(basis, replacement);
    }

    @Override
    public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
        return delegate.reissue(basis, replacement, tokens);
    }

    @Override
    public Optional<StoredToken> tokens(ResolvedSession session) {
        return delegate.tokens(session);
    }

    @Override
    public Optional<StoredToken> end(@Nullable String cookieHeader) {
        return delegate.end(cookieHeader);
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        return delegate.endAll(selector);
    }

    @Override
    public IdpTermination idpTermination() {
        return delegate.idpTermination();
    }

    @Override
    public List<String> clearingSetCookieHeaders() {
        return delegate.clearingSetCookieHeaders();
    }
}
