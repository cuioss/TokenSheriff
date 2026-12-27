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

import de.cuioss.sheriff.token.bff.quarkus.BffRequest.Proof;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The text of a {@link Proof} says which headers a request carries and holds none of their values
 * ({@code BFF-4}): the anti-CSRF token is a secret of the session, and a log line or an exception message
 * that prints the record must not carry it.
 */
@DisplayName("The text of the headers the anti-CSRF check reads")
class BffRequestProofTest {

    private static final String ORIGIN = "https://app.example.com";
    private static final String FETCH_SITE = "same-origin";
    private static final String CSRF_TOKEN = "csrf-9f2c7d1e-secret";

    @Test
    @DisplayName("holds none of the three values, and says that each header is present")
    void shouldHoldNoValue() {
        String text = new Proof(ORIGIN, FETCH_SITE, CSRF_TOKEN).toString();

        assertAll(
                () -> assertFalse(text.contains(CSRF_TOKEN), text),
                () -> assertFalse(text.contains(ORIGIN), text),
                () -> assertFalse(text.contains(FETCH_SITE), text),
                () -> assertEquals("Proof[origin=present, fetchSite=present, csrfToken=present]", text));
    }

    @Test
    @DisplayName("says which header is absent")
    void shouldSayWhichHeaderIsAbsent() {
        assertAll(
                () -> assertEquals("Proof[origin=absent, fetchSite=absent, csrfToken=absent]", Proof.NONE.toString()),
                () -> assertEquals("Proof[origin=absent, fetchSite=present, csrfToken=absent]",
                        new Proof(null, FETCH_SITE, null).toString()),
                () -> assertEquals("Proof[origin=absent, fetchSite=absent, csrfToken=present]",
                        new Proof(null, null, CSRF_TOKEN).toString()));
    }
}
