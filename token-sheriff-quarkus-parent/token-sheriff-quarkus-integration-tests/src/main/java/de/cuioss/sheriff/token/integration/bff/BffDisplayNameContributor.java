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

import de.cuioss.sheriff.token.bff.quarkus.SessionViewContributor;
import de.cuioss.sheriff.token.session.ResolvedSession;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Map;

/**
 * The application's {@link SessionViewContributor}: offers the member {@value #DISPLAY_NAME} to the
 * session-info view. The view discloses it only because
 * {@code sheriff.bff.session-info.allowed-claims} names it.
 *
 * @since 1.0
 */
// tag::session-view-contributor[]
@ApplicationScoped
public class BffDisplayNameContributor implements SessionViewContributor {

    /** The name of the contributed member. */
    public static final String DISPLAY_NAME = "display_name";

    @Override
    public Map<String, Object> contribute(ResolvedSession session) {
        return Map.of(DISPLAY_NAME, "Member of " + String.join(", ", session.sessionRecord().groups()));
    }
}
// end::session-view-contributor[]
