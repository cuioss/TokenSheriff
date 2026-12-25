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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenStore;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * An in-memory {@link TokenStore} whose {@link #update} runs a scripted situation around the apply of a
 * wired refresh: the session removed first (optionally re-logged in after the apply), or a save that fails
 * (optionally after landing, or after a newer login stored its grant). {@link #retrieve} can store a newer
 * login just before the fail-closed clear reads the store, or be made to fail on that read, and
 * {@link #remove} can be made to fail too.
 * <p>
 * The script intercepts the one {@link TokenStore#update} the apply performs, so no timing assumption is
 * involved. Shared by the wired disposition test classes.
 *
 * @since 1.0
 */
final class ScriptedTokenStore implements TokenStore {

    private final InMemoryTokenStore delegate = new InMemoryTokenStore();
    private final UpdateScript script;
    private @Nullable RuntimeException removeFailure;
    private @Nullable RuntimeException retrievalFailure;
    private int readsBeforeFailure;
    private @Nullable StoredToken storeBeforeSecondRead;
    private int reads;

    /** A store whose update simply applies the transform. */
    ScriptedTokenStore() {
        this(TokenStore::update);
    }

    /** A store whose update runs {@code script} against the in-memory delegate. */
    ScriptedTokenStore(UpdateScript script) {
        this.script = script;
    }

    /**
     * {@code newerLogin} is stored just before the second read: after the refresh captured the held
     * token, before the fail-closed clear compares the stored bundle against it.
     */
    static ScriptedTokenStore storingBeforeSecondRead(StoredToken newerLogin) {
        var store = new ScriptedTokenStore();
        store.storeBeforeSecondRead = newerLogin;
        return store;
    }

    /** The session is removed before the apply; {@code reLogin}, when given, is stored after it. */
    static ScriptedTokenStore removingBeforeApply(@Nullable StoredToken reLogin) {
        return new ScriptedTokenStore((store, sessionId, updater) -> {
            store.remove(sessionId);
            Optional<StoredToken> applied = store.update(sessionId, updater);
            if (reLogin != null) {
                store.store(sessionId, reLogin);
            }
            return applied;
        });
    }

    /**
     * The save fails with {@code failure}: after landing when {@code landFirst}, or after
     * {@code newerLogin} was stored when given.
     */
    static ScriptedTokenStore failingApply(RuntimeException failure, boolean landFirst,
            @Nullable StoredToken newerLogin) {
        return new ScriptedTokenStore((store, sessionId, updater) -> {
            if (landFirst) {
                store.update(sessionId, updater);
            }
            if (newerLogin != null) {
                store.store(sessionId, newerLogin);
            }
            throw failure;
        });
    }

    /** Every later {@link #remove} throws {@code failure}. */
    void failRemovalWith(RuntimeException failure) {
        this.removeFailure = failure;
    }

    /**
     * The next {@link #retrieve} still succeeds and every one after it throws {@code failure}: the
     * refresh's own capture reads the held token, and the read the fail-closed clear makes before it
     * removes the session fails.
     */
    void failReadsAfterNextWith(RuntimeException failure) {
        this.retrievalFailure = failure;
        this.readsBeforeFailure = 1;
    }

    @Override
    public Optional<StoredToken> retrieve(String sessionId) {
        if (retrievalFailure != null) {
            if (readsBeforeFailure == 0) {
                throw retrievalFailure;
            }
            readsBeforeFailure--;
        }
        reads++;
        if (reads == 2 && storeBeforeSecondRead != null) {
            delegate.store(sessionId, storeBeforeSecondRead);
        }
        return delegate.retrieve(sessionId);
    }

    @Override
    public Optional<StoredToken> store(String sessionId, StoredToken token) {
        return delegate.store(sessionId, token);
    }

    @Override
    public Optional<StoredToken> remove(String sessionId) {
        if (removeFailure != null) {
            throw removeFailure;
        }
        return delegate.remove(sessionId);
    }

    @Override
    public Optional<StoredToken> update(String sessionId, UnaryOperator<StoredToken> updater) {
        return script.apply(delegate, sessionId, updater);
    }

    /** The scripted situation an {@link #update} runs against the in-memory delegate. */
    @FunctionalInterface
    interface UpdateScript {
        Optional<StoredToken> apply(TokenStore store, String sessionId, UnaryOperator<StoredToken> updater);
    }
}
