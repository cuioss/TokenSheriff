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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.client.KeycloakAdminSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Token refresh behind the BFF extension against real Keycloak. The realm gives {@code bff-client} access
 * tokens of 40 seconds, and the extension refreshes 30 seconds before the end, so a request about ten
 * seconds after the login refreshes the session's tokens. The refresh is observed through its effect: a
 * group the user joins at Keycloak after the login becomes a role of the session, with the same cookie.
 */
@DisplayName("BFF token refresh against real Keycloak")
class BffTokenRefreshSpecIT extends BaseIntegrationTest {

    private static final String REALM = "integration";
    private static final String AUDITORS = "bff-auditors";
    private static final String AUDIT_PATH = "/bff-app/audit";

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void leaveGroupAndSignOut() {
        try {
            KeycloakAdminSupport.leaveGroup(REALM, BffBrowser.USERNAME, AUDITORS);
        } finally {
            browser.signOut();
        }
    }

    @Test
    @DisplayName("Should take a group the user joined after the login into the session with the next refresh")
    void shouldRefreshGroupsOfRunningSession() {
        browser.login(BffBrowser.ME_PATH);
        String sessionCookie = browser.sessionCookie();
        String reference = BffBrowser.liveSession(sessionCookie).getString("reference");
        assertEquals(403, browser.get(AUDIT_PATH).statusCode(),
                "the path is open to bff-auditors only, and the user is no member yet");

        KeycloakAdminSupport.joinGroup(REALM, BffBrowser.USERNAME, AUDITORS);

        await("the refresh that brings the new group").atMost(Duration.ofSeconds(60))
                .pollInterval(Duration.ofSeconds(2))
                .until(() -> browser.get(AUDIT_PATH).statusCode() == 200);
        assertAll("the session after the refresh",
                () -> assertEquals(sessionCookie, browser.sessionCookie(), "a refresh keeps the cookie"),
                () -> assertEquals(reference, BffBrowser.liveSession(sessionCookie).getString("reference"),
                        "and the session"),
                () -> assertTrue(browser.get(BffBrowser.ME_PATH).jsonPath().getList("roles", String.class)
                        .contains(AUDITORS), "the new group is a role of the identity"));
    }
}
