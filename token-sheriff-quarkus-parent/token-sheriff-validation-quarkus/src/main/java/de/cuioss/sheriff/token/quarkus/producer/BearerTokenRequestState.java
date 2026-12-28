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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import jakarta.enterprise.context.RequestScoped;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Holds the outcome of the token validation of one request, so that the request is validated once.
 * <p>
 * The interceptor of {@code @BearerAuth} and the producers of {@code BearerTokenResult},
 * {@code JsonWebToken} and {@code Principal} all ask {@link BearerTokenProducer}, which validates the
 * token on the first call of a request and keeps the {@link Outcome} here. Every later call of the same
 * request applies its own scopes, roles and groups to the held outcome. A DPoP proof is therefore checked
 * once per request, and its {@code jti} is stored once; the same proof in a second request is still
 * refused as a replay.
 * <p>
 * The bean is internal to the extension. It is public because the container creates a proxy for it.
 *
 * @since 1.0
 */
@RequestScoped
public class BearerTokenRequestState {

    /**
     * What the validation of the token of a request ended in, before any requirement of a caller is
     * applied.
     *
     * @since 1.0
     */
    public sealed interface Outcome {

        /**
         * The token is valid.
         *
         * @param content the validated token
         */
        record Verified(AccessTokenContent content) implements Outcome {
        }

        /** The request carries no token. */
        record NoToken() implements Outcome {
        }

        /**
         * The request presents credentials that are not usable (RFC 6750 §3.1 {@code invalid_request}).
         *
         * @param reason a constant text that says why
         */
        record InvalidRequest(String reason) implements Outcome {
        }

        /**
         * The token was refused by the validation.
         *
         * @param failure the refusal
         */
        record Refused(TokenValidationException failure) implements Outcome {
        }
    }

    private @Nullable Outcome outcome;

    private boolean attempted;

    /**
     * Returns the outcome of this request, running the validation on the first call only.
     *
     * <p>
     * A validation that ends with an exception leaves no outcome. It is not run a second time: by then a
     * DPoP proof may be stored as used, and a second run would report a replay in place of the first
     * failure. Every later call of the request is refused with an {@link IllegalStateException}.
     *
     * @param validation validates the token of the current request; called at most once per request
     * @return the outcome of the request, never {@code null}
     * @throws IllegalStateException if the validation of this request ended with an exception before
     */
    public synchronized Outcome resolve(Supplier<Outcome> validation) {
        if (!attempted) {
            attempted = true;
            outcome = validation.get();
        }
        Outcome held = outcome;
        if (held == null) {
            throw new IllegalStateException(
                    "The token validation of this request ended with an exception; it is not run again");
        }
        return held;
    }
}
