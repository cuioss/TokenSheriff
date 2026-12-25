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

import de.cuioss.sheriff.token.session.SessionRecord;

import java.util.Map;

/**
 * Adds the application's values to a session at login ({@code BFF-6}): a pseudonym, a tenant, a first-login
 * flag — what the application derives from the identity once and reads on every request.
 * <p>
 * The extension calls every bean of this type once per completed login, before the session is created, and
 * keeps the values for the session's life, in this process. They become attributes of the request's
 * {@code SecurityIdentity} ({@code BFF-5}) under the names the augmentor chose; when two augmentors return
 * the same name, the value of the first one asked is kept, and a name the extension sets itself
 * ({@code iss}, {@code sub}, {@code sid}, {@code acr}, {@code amr}, {@code auth_time}) is never the
 * application's: a value under one of them is left out, also when the session holds none.
 * The values never reach the browser: the session-info view is fed by {@link SessionViewContributor}.
 * <p>
 * <strong>Failing closed.</strong> Whatever an augmentor throws fails the login with {@code 500}; no session
 * is created. And when the application supplies an augmentor, a session whose values this process does not
 * hold — none are kept across a restart — is not admitted: the request is answered as one without a
 * session, and the user logs in again. An application never sees an identity that lacks the values its
 * augmentor would have added.
 * <p>
 * Implementations are safe for concurrent use. An augmentor runs on a worker thread and may block.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionAugmentor {

    /**
     * @param sessionRecord the identity the login established, never {@code null}
     * @return the values to keep with the session, by name; never {@code null}, possibly empty. The map is
     *         copied; a {@code null} map, name or value fails the login as an exception does, and its values
     *         should be immutable
     */
    Map<String, Object> augment(SessionRecord sessionRecord);
}
