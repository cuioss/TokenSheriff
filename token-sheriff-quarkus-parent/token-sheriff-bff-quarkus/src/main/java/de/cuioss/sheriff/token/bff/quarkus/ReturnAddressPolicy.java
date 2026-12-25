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

import org.jspecify.annotations.Nullable;

/**
 * Decides which address a browser is sent to after a login or a step-up ({@code BFF-6}): the hook for an
 * application whose canonical addresses the extension cannot know.
 * <p>
 * The extension asks the policy twice for one address: when the login or step-up starts, for the address
 * the request names, and again when it completes, for the address it stored — so a policy that tightens
 * between the two is obeyed. The address it returns becomes the {@code Location} of a redirect, or the
 * target of the navigation page, unchanged. Between the two it is kept in the pending-login cookie, which has
 * room for 512 bytes of it in UTF-8: a longer address the policy allows for a login start is dropped, and the
 * policy is asked without an address when the login completes.
 * <p>
 * The default, used when the application supplies no bean of this type, allows a path of this origin only:
 * it starts with a single {@code /}, holds neither {@code //} at its start nor a {@code \} anywhere, is
 * printable ASCII and at most 512 characters long; everything else becomes the path the application is mounted
 * under, {@code /} or {@code quarkus.http.root-path} with a trailing slash. An application that
 * supplies its own bean takes over that rule entirely: a policy that returns an absolute URL sends the
 * browser to another origin, and one that returns what the request named without checking it is an open
 * redirect.
 * <p>
 * A policy that throws, or returns {@code null}, fails the request with {@code 500}. At the end of a login no
 * session exists yet; at the end of a step-up the session is already re-issued, and the answer carries its
 * new cookie.
 * <p>
 * Implementations are safe for concurrent use and do not block.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface ReturnAddressPolicy {

    /**
     * @param requested the address a request named or the extension stored; {@code null} when none was
     *                  named. It comes from the request and is untrusted
     * @return the address to send the browser to, never {@code null}: {@code requested} when the policy
     *         allows it, else the policy's fallback
     */
    String allowed(@Nullable String requested);
}
