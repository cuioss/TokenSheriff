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

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * The place of one login start in the pending-login store. It is taken when the flow context exists and
 * before the identity provider is sent anything ({@link BffEngine#authorize}), so a login the store refuses
 * causes no authenticated request, and it is {@linkplain #release() given back} when the start fails
 * afterwards.
 * <p>
 * An instance belongs to one request and is not thread-safe.
 *
 * @since 1.0
 */
final class PendingLoginStart implements Consumer<FlowContext> {

    private final PendingAuthorizationStore store;
    private final String sourceKey;
    private final String binding;
    private final String returnAddress;
    private final boolean foreign;
    private boolean storing;
    @Nullable
    private PendingLoginCookie cookie;

    /**
     * @param store         the pending-login store
     * @param sourceKey     what the store counts started logins by
     * @param binding       the fresh browser-binding value of this login
     * @param returnAddress the address to return to
     * @param foreign       whether a page of another site caused the start
     */
    PendingLoginStart(PendingAuthorizationStore store, String sourceKey, String binding, String returnAddress,
            boolean foreign) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.sourceKey = Objects.requireNonNull(sourceKey, "sourceKey must not be null");
        this.binding = Objects.requireNonNull(binding, "binding must not be null");
        this.returnAddress = Objects.requireNonNull(returnAddress, "returnAddress must not be null");
        this.foreign = foreign;
    }

    /**
     * Stores the login.
     *
     * @param context the flow context of the login
     * @throws de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException if the store
     *                               is at its bound
     * @throws IllegalStateException if the store's reference does not fit the pending-login cookie; the
     *                               login is released first
     */
    @Override
    public void accept(FlowContext context) {
        storing = true;
        String reference = store.put(sourceKey, binding, context);
        PendingLoginCookie candidate = new PendingLoginCookie(reference, binding,
                PendingLoginCookie.digestOf(context.state()), foreign, returnAddress);
        if (!candidate.fits()) {
            // The callback would not read the cookie back: no login is started that cannot be completed.
            store.release(reference);
            throw new IllegalStateException("The reference of the pending-login store is too long for the"
                    + " pending-login cookie, whose value holds at most " + PendingLoginCookie.MAX_VALUE_LENGTH
                    + " characters");
        }
        cookie = candidate;
        storing = false;
    }

    /** @return whether the login failed while it was stored: the failure is this side's, not the provider's */
    boolean failedWhileStoring() {
        return storing;
    }

    /**
     * @return the cookie of the stored login
     * @throws NullPointerException if the login was not stored
     */
    PendingLoginCookie cookie() {
        return Objects.requireNonNull(cookie, "the login was not stored");
    }

    /** Gives the place back; does nothing when none was taken. */
    void release() {
        if (cookie != null) {
            store.release(cookie.reference());
        }
    }
}
