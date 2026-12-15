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
package de.cuioss.sheriff.token.client.lifecycle;

import java.io.Serial;

/**
 * The refusal {@link StoredToken#refreshed} raises when refreshed token material does not match the
 * bundle's sender-constraint or bound principal ({@code CLIENT-23}).
 * <p>
 * It exists so {@link TokenLifecycleManager} can tell its own binding refusal apart from any other
 * {@link IllegalStateException} that reaches it out of {@link TokenStore#update}: a custom store may throw
 * that type for a closed connection or a failed write, and such a failure is a failed save, not a refused
 * binding. The type stays package-private, so the public contract is unchanged: a caller of
 * {@link StoredToken#refreshed}, {@link TokenLifecycleManager#applyRefresh} or
 * {@link TokenLifecycleManager#refresh} still sees an {@code IllegalStateException}.
 *
 * @since 1.0
 */
final class BindingRefusalException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * @param message the reason the binding was refused; must not be {@code null}
     */
    BindingRefusalException(String message) {
        super(message);
    }
}
