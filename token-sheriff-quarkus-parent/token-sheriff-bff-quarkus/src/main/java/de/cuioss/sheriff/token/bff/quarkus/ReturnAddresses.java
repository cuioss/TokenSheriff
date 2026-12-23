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

import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * The built-in rule for the address the browser is sent to after a login or a step-up ({@code BFF-1}): a
 * path on this origin, nothing else. A candidate the rule refuses is replaced by {@value #FALLBACK}; nothing
 * is thrown for what a browser sent.
 * <p>
 * A candidate passes when it
 * <ul>
 *   <li>starts with a single {@code /} — {@code //host} and {@code /\host} name another origin to a
 *       browser;</li>
 *   <li>holds no backslash, which browsers read as a slash;</li>
 *   <li>holds printable ASCII only — a browser drops a tab or a line break from a URL, which would turn
 *       {@code /<tab>/host} into {@code //host};</li>
 *   <li>is at most {@value #MAX_LENGTH} characters long.</li>
 * </ul>
 * The check runs when the address is taken and again when it is used.
 *
 * @since 1.0
 */
@UtilityClass
class ReturnAddresses {

    /** The address used in place of a refused or absent candidate. */
    static final String FALLBACK = "/";

    /** The longest address the rule accepts. */
    static final int MAX_LENGTH = 512;

    private static final char FIRST_PRINTABLE = 0x21;
    private static final char LAST_PRINTABLE = 0x7E;

    /**
     * @param candidate the address a request or a cookie named, may be absent
     * @return the candidate when the rule accepts it, else {@value #FALLBACK}
     */
    static String checked(@Nullable String candidate) {
        return isSameOriginPath(candidate) ? candidate : FALLBACK;
    }

    private static boolean isSameOriginPath(@Nullable String candidate) {
        if (candidate == null || candidate.isEmpty() || candidate.length() > MAX_LENGTH || candidate.charAt(0) != '/'
                || candidate.startsWith("//")) {
            return false;
        }
        for (int index = 0; index < candidate.length(); index++) {
            char character = candidate.charAt(index);
            if (character < FIRST_PRINTABLE || character > LAST_PRINTABLE || character == '\\') {
                return false;
            }
        }
        return true;
    }
}
