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
package de.cuioss.sheriff.token.validation.jwks;

import java.time.Instant;
import java.util.Optional;

/**
 * The load history of a JWKS source: whether a usable key set was ever installed, and when the last
 * successful load happened.
 * <p>
 * Together with the current {@linkplain de.cuioss.sheriff.token.commons.transport.LoaderStatus loader
 * status}, these readings let a readiness probe tell a source that is still loading (never loaded) from
 * one that loaded and is now degraded. Both reads are answered from state the source already holds: they
 * never fetch, never block and expose no URL, host, key id or key material.
 * <p>
 * <b>Ordering contract.</b> Both readings and the loader status are read without a lock, so an
 * implementation publishes {@link de.cuioss.sheriff.token.commons.transport.LoaderStatus#OK OK} BEFORE it
 * records the load that reached it. A caller that reads {@link #isEverLoaded()} first and the status second
 * then never sees a recorded load paired with the status that preceded it: a source racing its first load
 * reads either never loaded, or loaded with status {@code OK}, and is never mistaken for a degraded one.
 * In reverse, an implementation that clears its load history (on close) withdraws {@code OK} BEFORE it
 * clears the history, so a caller racing the close never reads a cleared history together with {@code OK}.
 *
 * @since 1.0
 * @see JwksLoader
 */
public interface JwksLoadState {

    /**
     * Returns the instant of the last successful load, the last time a usable key set was installed or
     * confirmed, in the current generation of the source.
     *
     * @return the instant of the last successful load, empty when the source has never loaded
     */
    Optional<Instant> getLastSuccessfulLoad();

    /**
     * Whether a usable key set was ever installed in the current generation of the source.
     *
     * @return {@code true} once a usable key set was installed, {@code false} before
     */
    boolean isEverLoaded();
}
