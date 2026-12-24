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

import de.cuioss.sheriff.token.bff.quarkus.SessionAugmentor;
import de.cuioss.sheriff.token.session.SessionRecord;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Map;

/**
 * The application's {@link SessionAugmentor}: derives a tenant from the identity once, at login. The value
 * is kept with the session and becomes the attribute {@value #TENANT} of the request's
 * {@code SecurityIdentity}.
 *
 * @since 1.0
 */
// tag::session-augmentor[]
@ApplicationScoped
public class BffTenantAugmentor implements SessionAugmentor {

    /** The name of the attribute. */
    public static final String TENANT = "tenant";

    @Override
    public Map<String, Object> augment(SessionRecord sessionRecord) {
        return Map.of(TENANT, sessionRecord.groups().contains("bff-readers") ? "readers" : "guests");
    }
}
// end::session-augmentor[]
