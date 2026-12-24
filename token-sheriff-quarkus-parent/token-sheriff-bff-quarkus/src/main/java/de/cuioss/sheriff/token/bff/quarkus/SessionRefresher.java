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

import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.WARN;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRefreshCoordinator;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Refreshes a session's tokens through the session module's {@link SessionRefreshCoordinator}
 * ({@code BFF-10}, {@code SESSION-5}).
 * <p>
 * A coordinator belongs to one {@link ProviderMetadata}, and the metadata is resolved lazily and cached with
 * a lifetime, so the coordinator cannot be built at start. This class builds it at the first refresh and
 * keeps it for as long as the resolver returns the same content: the cache hands out a copy on every call.
 *
 * <h2>When the coordinator is rebuilt</h2>
 * When the resolver returns another content — the identity provider changed its document — a new coordinator
 * replaces the old one. The old one's memory goes with it: the back-off of a session whose refresh was
 * refused moments ago, so that session's next request may send one more token request, and the claims of a
 * refreshed ID token whose record write failed, which the next refresh of that session reads again from
 * its new ID token. Nothing of a session's tokens or record is lost: both live in the session binding. A
 * refresh that runs on the old coordinator while it is replaced completes on it.
 * <p>
 * When the metadata cannot be resolved, nothing is sent and the session is reported as not refreshable:
 * the request goes on with the tokens the session holds. That is logged at most once a minute.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class SessionRefresher implements SessionGate.Refresh {

    private static final CuiLogger LOGGER = new CuiLogger(SessionRefresher.class);

    private static final long WARN_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final long NEVER = Long.MIN_VALUE;

    private final AtomicLong lastWarned = new AtomicLong(NEVER);
    private final Supplier<ProviderMetadata> metadata;
    private final Function<ProviderMetadata, SessionRefreshCoordinator> coordinators;
    private final LongSupplier nanoTime;

    /** Guarded by {@code this}. */
    private @Nullable ProviderMetadata current;

    /** Guarded by {@code this}. */
    private @Nullable SessionRefreshCoordinator coordinator;

    /**
     * @param metadata     resolves the identity provider's metadata; may fail
     * @param coordinators builds the coordinator for a version of the metadata
     */
    SessionRefresher(Supplier<ProviderMetadata> metadata,
            Function<ProviderMetadata, SessionRefreshCoordinator> coordinators) {
        this(metadata, coordinators, System::nanoTime);
    }

    /**
     * @param metadata     resolves the identity provider's metadata; may fail
     * @param coordinators builds the coordinator for a version of the metadata
     * @param nanoTime     the monotonic time the log bound is measured by
     */
    SessionRefresher(Supplier<ProviderMetadata> metadata,
            Function<ProviderMetadata, SessionRefreshCoordinator> coordinators, LongSupplier nanoTime) {
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        this.coordinators = Objects.requireNonNull(coordinators, "coordinators must not be null");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime must not be null");
    }

    @Override
    public SessionRefreshOutcome refreshIfDue(SessionHandle handle) {
        ProviderMetadata resolved;
        try {
            resolved = metadata.get();
        } catch (TokenSheriffException | IllegalStateException e) {
            warnSkipped(e);
            return SessionRefreshOutcome.NOT_REFRESHABLE;
        }
        return coordinatorOf(resolved).refreshIfDue(handle);
    }

    /** At most once per {@link #WARN_INTERVAL_NANOS}: every request of every session would log it. */
    private void warnSkipped(RuntimeException cause) {
        long now = nanoTime.getAsLong();
        long last = lastWarned.get();
        if ((last == NEVER || now - last >= WARN_INTERVAL_NANOS) && lastWarned.compareAndSet(last, now)) {
            LOGGER.warn(WARN.SESSION_REFRESH_SKIPPED, cause.getClass().getSimpleName());
        }
    }

    private synchronized SessionRefreshCoordinator coordinatorOf(ProviderMetadata resolved) {
        SessionRefreshCoordinator held = coordinator;
        // By content: the discovery cache hands out a copy on every call. The coordinator holds the back-off and
        // the refreshed claims that are still to be written, so it is replaced only for a changed document.
        if (held == null || !resolved.equals(current)) {
            held = coordinators.apply(resolved);
            coordinator = held;
            current = resolved;
        }
        return held;
    }
}
