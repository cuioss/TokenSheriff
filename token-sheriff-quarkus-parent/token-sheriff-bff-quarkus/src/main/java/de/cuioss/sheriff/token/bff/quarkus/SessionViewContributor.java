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

import de.cuioss.sheriff.token.session.SessionInfoContributor;

/**
 * Adds the application's domain members to the session-info view ({@code BFF-6}, {@code BFF-9}): the CDI
 * form of the session module's {@link SessionInfoContributor} ({@code SESSION-10}). Every bean of this type
 * is handed to the view; the extension adds nothing to the contract of the interface it extends.
 * <p>
 * What a contributor offers is still capped by the operator's allowlist, which the view applies
 * ({@code SESSION-10}); a contributor cannot widen it, and the extension holds no second filter. Whatever a
 * contributor throws answers the request with {@code 500} and a problem body that names nothing of the
 * session.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionViewContributor extends SessionInfoContributor {
}
