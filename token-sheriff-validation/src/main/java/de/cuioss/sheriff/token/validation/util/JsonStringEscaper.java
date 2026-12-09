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
package de.cuioss.sheriff.token.validation.util;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Escapes a string for embedding in a hand-built JSON string literal, per
 * <a href="https://www.rfc-editor.org/rfc/rfc8259#section-7">RFC 8259 §7</a>.
 * <p>
 * Several JSON documents are built by hand rather than through a general-purpose JSON library: the
 * DPoP proof JWT, the {@code private_key_jwt} client assertion and the RFC 7638 canonical JWK that
 * {@link JwkThumbprintUtil} hashes. Every string member of those documents — including values sourced
 * from an authorization server's own discovery metadata, such as the token endpoint URL used as the
 * DPoP {@code htu} or the assertion {@code aud} — is escaped here before it is embedded. Escaping the
 * quotation mark and the reverse solidus is the primary structural defence: it keeps an embedded quote
 * from breaking out of the JSON string. RFC 8259 additionally requires every control character below
 * U+0020 to be escaped, so an un-escaped control character in a supplied value cannot produce invalid
 * JSON; that part is defence-in-depth (canonicalize-before-use), not the injection defence.
 * <p>
 * The output is: the quotation mark as backslash-quote, the reverse solidus as a doubled backslash,
 * the named controls as their short forms ({@code b}, {@code f}, {@code n}, {@code r}, {@code t}),
 * every other character below U+0020 as a lower-case four-digit backslash-u hex escape, and every
 * other character verbatim. Thumbprints computed over the canonical JWK therefore stay byte-identical
 * to an RFC 7638 implementation that escapes the same set.
 *
 * @since 1.0
 * @see <a href="https://www.rfc-editor.org/rfc/rfc8259#section-7">RFC 8259 §7 - Strings</a>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JsonStringEscaper {

    /**
     * Escapes {@code value} for embedding as a JSON string member.
     *
     * @param value the raw value to escape; must not be {@code null}
     * @return the escaped value, safe to embed between the surrounding quotes of a JSON string
     */
    public static String escape(String value) {
        var escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }
}
