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
package de.cuioss.sheriff.token.integration.endpoint;

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * A bean behind {@code @BearerAuth} that {@link CallerEndpoint} calls from a method which is itself behind
 * {@code @BearerAuth}: the nested call of one request.
 */
@ApplicationScoped
@RegisterForReflection
public class CallerNameService {

    private final JsonWebToken caller;

    @Inject
    public CallerNameService(JsonWebToken caller) {
        this.caller = caller;
    }

    /**
     * @return the subject of the caller's token
     */
    @BearerAuth(requiredScopes = {"profile"})
    public String subject() {
        return caller.getSubject();
    }
}
