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

/**
 * A value that a tolerant comparison takes for the right one and an exact comparison refuses.
 * <p>
 * {@code state}, {@code nonce}, {@code sub} and {@code jkt} are compared exactly: OpenID Connect Core
 * section 2 calls {@code sub} a case-sensitive string, and in the others, which are base64url text, the case
 * is part of the value. A mismatch test that uses an unrelated value stays green when the comparison starts
 * to ignore the case or surrounding white space.
 */
public enum NearMiss {

    /** The right value with its first letter in the other case. */
    OTHER_CASE {
        @Override
        public String of(String value) {
            int index = (int) value.chars().takeWhile(c -> !Character.isLetter(c)).count();
            char letter = value.charAt(index);
            char otherCase = Character.isUpperCase(letter)
                    ? Character.toLowerCase(letter)
                    : Character.toUpperCase(letter);
            return value.substring(0, index) + otherCase + value.substring(index + 1);
        }
    },

    /** The right value with a space at its end. */
    TRAILING_SPACE {
        @Override
        public String of(String value) {
            return value + " ";
        }
    };

    /**
     * @param value the right value; it holds at least one letter
     * @return the near miss of {@code value}
     */
    public abstract String of(String value);
}
