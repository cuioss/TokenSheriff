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
package de.cuioss.sheriff.token.client.internal;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The one rule by which the client splits a granted {@code scope} value into scope tokens, shared by
 * the refresh flow's scope reconciliation and {@code RotationResult.grantedScopes()}.
 * <p>
 * RFC 6749 §3.3 delimits scope tokens with a single space ({@code %x20}). This library is deliberately
 * more lenient when it <em>reads</em> a granted value: it trims leading and trailing characters up to
 * and including the space ({@link String#trim()}) and splits on any run of ASCII whitespace
 * ({@code \s+}: space, tab, line feed, vertical tab, form feed, carriage return), so a doubled space or a
 * tab from a non-conforming authorization server yields no empty token. Other whitespace, such as
 * U+2003, is not a delimiter and stays inside the token.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class ScopeTokens {

    /** Runs of ASCII whitespace: this library's lenient reading of the RFC 6749 §3.3 delimiter. */
    private static final Pattern DELIMITER = Pattern.compile("\\s+");

    private ScopeTokens() {
        // utility class — never instantiated
    }

    /**
     * Splits a granted {@code scope} value into its scope tokens.
     *
     * @param scope the raw {@code scope} value; must not be {@code null}
     * @return the unmodifiable set of scope tokens in first-seen order; empty when the trimmed value is
     *         empty
     */
    public static Set<String> split(String scope) {
        String trimmed = scope.trim();
        if (trimmed.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(DELIMITER.split(trimmed))));
    }
}
