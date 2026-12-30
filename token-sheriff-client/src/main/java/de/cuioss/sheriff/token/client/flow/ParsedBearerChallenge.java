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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.internal.ChallengeLexer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One challenge of the {@code Bearer} or the {@code DPoP} scheme read off a {@code WWW-Authenticate} field
 * value by {@link WwwAuthenticateParser}: its scheme, its {@code auth-param}s and which of them carried a
 * {@code quoted-string} value.
 * <p>
 * RFC 9449 §7.1 gives a {@code DPoP} challenge the parameters of a {@code Bearer} challenge, and RFC 9470 §3
 * defines its step-up error for both, so both are read with the same rules and held in this one type.
 * {@link #scheme()} tells them apart where it matters, as for the {@code use_dpop_nonce} error, which only a
 * {@code DPoP} challenge carries.
 * <p>
 * The parameter names are stored in lower case, so {@link #param(String)} and {@link #isQuoted(String)}
 * look a name up case-insensitively (RFC 9110 §11.2). A quoted value is stored unescaped. The record is
 * immutable and its accessors return unmodifiable views; pass it to
 * {@link StepUpChallengeParser#parseChallenge(ParsedBearerChallenge)} or
 * {@link InsufficientScopeChallengeParser#parseChallenge(ParsedBearerChallenge)} to read a specific
 * challenge out of it.
 *
 * @param scheme      the scheme in its registered spelling, {@link #SCHEME_BEARER} or
 *                    {@link #SCHEME_DPOP}, whatever the case it was given in
 * @param params      the {@code auth-param}s keyed by lower-case name, in field order; unmodifiable
 * @param quotedNames the lower-case names of the {@code auth-param}s whose value was a
 *                    {@code quoted-string}; unmodifiable
 * @since 1.0
 * @author Oliver Wolff
 */
public record ParsedBearerChallenge(String scheme, Map<String, String> params, Set<String> quotedNames) {

    /** The scheme of RFC 6750 in its registered spelling. */
    public static final String SCHEME_BEARER = ChallengeLexer.BEARER;

    /** The scheme of RFC 9449 in its registered spelling. */
    public static final String SCHEME_DPOP = ChallengeLexer.DPOP;

    /**
     * Stores the scheme in its registered spelling and unmodifiable copies with every name in lower case.
     *
     * @throws NullPointerException     if {@code scheme}, {@code params} or {@code quotedNames}, or any name
     *                                  or value in them, is {@code null}
     * @throws IllegalArgumentException if {@code scheme} is neither {@code Bearer} nor {@code DPoP} (matched
     *                                  without regard to case), if two names of {@code params} differ in case
     *                                  only, or a name of {@code quotedNames} is not a name of {@code params}
     */
    public ParsedBearerChallenge {
        Objects.requireNonNull(scheme, "scheme");
        if (SCHEME_BEARER.equalsIgnoreCase(scheme)) {
            scheme = SCHEME_BEARER;
        } else if (SCHEME_DPOP.equalsIgnoreCase(scheme)) {
            scheme = SCHEME_DPOP;
        } else {
            throw new IllegalArgumentException("A challenge is read for the Bearer and the DPoP scheme only");
        }
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(quotedNames, "quotedNames");
        Map<String, String> lowerCased = new LinkedHashMap<>();
        params.forEach((name, value) -> {
            Objects.requireNonNull(value, "value");
            if (lowerCased.putIfAbsent(lowerCase(name), value) != null) {
                throw new IllegalArgumentException("A challenge names an auth-param twice");
            }
        });
        Set<String> quoted = new LinkedHashSet<>();
        for (String name : quotedNames) {
            String key = lowerCase(name);
            if (!lowerCased.containsKey(key)) {
                throw new IllegalArgumentException("A quoted name is not an auth-param of the challenge");
            }
            quoted.add(key);
        }
        params = Collections.unmodifiableMap(lowerCased);
        quotedNames = Collections.unmodifiableSet(quoted);
    }

    /**
     * @param name the {@code auth-param} name, matched case-insensitively
     * @return the (unescaped) value of the {@code auth-param}, if the challenge carries it
     */
    public Optional<String> param(String name) {
        return Optional.ofNullable(params.get(lowerCase(name)));
    }

    /**
     * @param name the {@code auth-param} name, matched case-insensitively
     * @return whether the challenge carries the {@code auth-param} with a {@code quoted-string} value
     */
    public boolean isQuoted(String name) {
        return quotedNames.contains(lowerCase(name));
    }

    private static String lowerCase(String name) {
        return Objects.requireNonNull(name, "name").toLowerCase(Locale.ROOT);
    }
}
