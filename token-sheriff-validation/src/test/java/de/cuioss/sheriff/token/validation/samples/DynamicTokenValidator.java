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
package de.cuioss.sheriff.token.validation.samples;

import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

// tag::dynamic-token-validator[]
public class DynamicTokenValidator implements AutoCloseable {
    /** Longer than the longest validation, a wait for the first key load included. */
    private static final long GRACE_SECONDS = 30;

    private final Supplier<List<IssuerConfig>> issuerSource;
    private final ScheduledExecutorService scheduler;
    private volatile TokenValidator validator;
    private boolean closed; // guarded by this
    private final List<TokenValidator> unscheduled = new ArrayList<>(); // guarded by this

    public DynamicTokenValidator(Supplier<List<IssuerConfig>> issuerSource, ScheduledExecutorService scheduler) {
        this.issuerSource = issuerSource;
        this.scheduler = scheduler;
        reloadIssuers();
    }

    public final synchronized void reloadIssuers() {
        if (closed) {
            throw new IllegalStateException("closed: a validator built now would never be closed");
        }
        TokenValidator.TokenValidatorBuilder builder = TokenValidator.builder();
        // The source builds every IssuerConfig anew on each call, with a new loader
        // configuration: a configuration and its key loader belong to one validator
        for (IssuerConfig issuer : issuerSource.get()) {
            builder.issuerConfig(issuer);
        }
        TokenValidator previous = this.validator;
        this.validator = builder.build();
        if (previous != null) {
            // Not at once: a call that still runs on the previous validator is refused when its
            // keys are gone
            try {
                scheduler.schedule(previous::close, GRACE_SECONDS, TimeUnit.SECONDS);
            } catch (RejectedExecutionException e) {
                unscheduled.add(previous); // closed by close()
            }
        }
    }

    public AccessTokenContent validate(String token) {
        return validator.createAccessToken(AccessTokenRequest.of(token));
    }

    @Override
    public synchronized void close() {
        closed = true;
        unscheduled.add(validator);
        closeAll(0);
    }

    // Every close is attempted, also when an earlier one throws
    private void closeAll(int from) {
        if (from < unscheduled.size()) {
            try {
                unscheduled.get(from).close();
            } finally {
                closeAll(from + 1);
            }
        }
    }
}
// end::dynamic-token-validator[]
