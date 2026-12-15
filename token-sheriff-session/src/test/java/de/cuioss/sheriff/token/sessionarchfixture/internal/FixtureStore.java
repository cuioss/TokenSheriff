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
package de.cuioss.sheriff.token.sessionarchfixture.internal;

import de.cuioss.sheriff.token.sessionarchfixture.FixtureBinding;

/**
 * Negative-control fixture for {@code SessionArchitectureNegativeControlTest}: a store that reaches back
 * to the binding built on it — the edge back the session layer cycle rule must report. Never used at
 * runtime.
 */
public final class FixtureStore {

    /**
     * @param binding the binding to hand back
     * @return {@code binding}, so the store depends on the binding class
     */
    public FixtureBinding backReference(FixtureBinding binding) {
        return binding;
    }
}
