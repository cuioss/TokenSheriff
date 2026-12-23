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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.pending.InMemoryPendingAuthorizationStore;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * A started application that brings a {@link PendingAuthorizationStore} bean of its own: the bean takes the
 * place of the extension's in-memory store, which is a reserve ({@code BFF-8}).
 * <p>
 * Without the reserve declaration on the extension's producer the application's bean and the producer both
 * satisfy the injection points of the type, the deployment fails as ambiguous, and this test does not start.
 */
@Tag("quarkus-boot")
@DisplayName("An application's pending-login store replaces the extension's")
class BffPendingStoreReplacementBootTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, ApplicationStore.class));

    @Inject
    PendingAuthorizationStore store;

    @Test
    @DisplayName("is the bean every injection point of the type receives")
    void shouldInjectApplicationStore() {
        Object injected = ClientProxy.unwrap(store);

        assertInstanceOf(ApplicationStore.class, injected, "the application's bean, not the extension's reserve");
    }

    /** The application's store: the in-memory one behind a type of its own. */
    @ApplicationScoped
    static class ApplicationStore implements PendingAuthorizationStore {

        private final PendingAuthorizationStore delegate = new InMemoryPendingAuthorizationStore();

        @Override
        public String put(String sourceKey, String binding, FlowContext context) {
            return delegate.put(sourceKey, binding, context);
        }

        @Override
        public Optional<FlowContext> take(@Nullable String reference, @Nullable String binding) {
            return delegate.take(reference, binding);
        }

        @Override
        public boolean release(@Nullable String reference) {
            return delegate.release(reference);
        }
    }
}
