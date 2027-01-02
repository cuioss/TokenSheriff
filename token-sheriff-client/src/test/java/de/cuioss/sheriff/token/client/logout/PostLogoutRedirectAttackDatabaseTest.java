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
package de.cuioss.sheriff.token.client.logout;

import de.cuioss.http.security.database.ApacheCVEAttackDatabase;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.ModSecurityCRSAttackDatabase;
import de.cuioss.http.security.database.OWASPTop10AttackDatabase;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives the curated {@code http.security} attack corpora through the {@code post_logout_redirect_uri}
 * comparison and asserts it fails closed ({@code CLIENT-13}, {@code CLIENT-29}, {@code T-LOGOUT}).
 * <p>
 * Each payload is appended to the registered address, so a comparison by prefix would accept every one of them.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("post_logout_redirect_uri fail-closed against http.security attack corpora")
class PostLogoutRedirectAttackDatabaseTest {

    private static final String REGISTERED = "https://rp.example.com/postlogout";

    private final PostLogoutRedirectValidator validator =
            new PostLogoutRedirectValidator(Set.of(REGISTERED));

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should reject an OWASP Top 10 attack payload appended to the registered address")
    void rejectsOwaspAttacks(AttackTestCase testCase) {
        assertRejected(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ApacheCVEAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should reject an Apache CVE attack payload appended to the registered address")
    void rejectsApacheCveAttacks(AttackTestCase testCase) {
        assertRejected(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should reject a ModSecurity CRS attack payload appended to the registered address")
    void rejectsModSecurityAttacks(AttackTestCase testCase) {
        assertRejected(testCase.attackString());
    }

    private void assertRejected(String attackPayload) {
        String candidate = REGISTERED + attackPayload;

        assertFalse(validator.isRegistered(candidate), "the registered address with an appended string is another one");
        var refusal = assertThrows(ClientProtocolException.class, () -> validator.validate(candidate));
        assertEquals("post_logout_redirect_uri does not exactly match a registered URI; refusing RP-initiated logout",
                refusal.getMessage());
    }
}
