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

import java.util.Base64;

/**
 * Decodes the Base64url parts of a JWS, a JWE and a DPoP proof without accepting padding.
 * <p>
 * RFC 7515 section 2 defines the encoding of these parts "with all trailing '=' characters omitted". The JDK
 * decoder takes padding, so one token would have several spellings that all verify, and a list of refused token
 * texts could be passed by with an appended {@code =}.
 * <p>
 * <strong>Known limit:</strong> bits of the last character that belong to no octet are ignored, as the JDK
 * decoder does, so up to three further spellings of the last character of a part decode to the same octets.
 * They do not change what a signature or an authentication tag covers, because both cover the encoded text
 * of the header and the payload; only the signature, tag or key part itself keeps them.
 * <p>
 * This class is stateless and thread-safe.
 *
 * @since 1.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StrictBase64Url {

    /**
     * Decodes a Base64url text.
     *
     * @param encoded the text, may be empty
     * @return the octets
     * @throws IllegalArgumentException if the text carries padding or is not valid Base64url
     */
    public static byte[] decode(String encoded) {
        if (encoded.indexOf('=') >= 0) {
            throw new IllegalArgumentException("Base64url text must not carry padding");
        }
        return Base64.getUrlDecoder().decode(encoded);
    }
}
