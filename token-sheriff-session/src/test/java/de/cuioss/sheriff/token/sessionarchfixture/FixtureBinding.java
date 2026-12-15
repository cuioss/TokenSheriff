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
package de.cuioss.sheriff.token.sessionarchfixture;

import de.cuioss.sheriff.token.sessionarchfixture.internal.FixtureStore;

/**
 * Negative-control fixture for {@code SessionArchitectureNegativeControlTest}: the binding of a
 * session-shaped package, built on its store as the real binding is. Never used at runtime.
 */
public final class FixtureBinding {

    private final FixtureStore store = new FixtureStore();

    /**
     * @return the store this binding holds
     */
    public FixtureStore store() {
        return store;
    }
}
