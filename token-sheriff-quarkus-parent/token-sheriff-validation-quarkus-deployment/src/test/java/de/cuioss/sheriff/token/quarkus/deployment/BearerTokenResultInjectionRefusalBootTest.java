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
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that an application fails augmentation when a bean that may outlive the request injects
 * {@link BearerTokenResult} directly, and that the failure names each such injection point and none of the
 * permitted forms in the same archive.
 * <p>
 * {@link BearerTokenResultInjectionBootTest} boots the permitted forms and shows that each of them validates
 * every request anew.
 */
@Tag("quarkus-boot")
@DisplayName("An application whose longer-lived bean injects BearerTokenResult directly fails augmentation")
class BearerTokenResultInjectionRefusalBootTest {

    private static final String REFUSAL = "BearerTokenResult is injected directly into ";

    /** The refused beans, each with the injection point and the scope the message must name. */
    private static final List<Refused> REFUSED = List.of(
            new Refused(ResourceWithoutScope.class, "%s#tokenResult", "@Singleton"),
            new Refused(SingletonConstructor.class, "parameter 'tokenResult' of %s constructor", "@Singleton"),
            new Refused(ApplicationScopedField.class, "%s#tokenResult", "@ApplicationScoped"),
            new Refused(ApplicationScopedInitializer.class, "parameter 'result' of %s#initialize()", "@ApplicationScoped"),
            new Refused(DependentField.class, "%s#tokenResult", "@Dependent"),
            new Refused(ProducerParameter.class, "parameter 'tokenResult' of %s#produce()", "@ApplicationScoped"));

    private static final List<Class<?>> PERMITTED = List.of(RequestScopedField.class, SingletonProvider.class,
            ApplicationScopedInstance.class, SingletonObserver.class);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> {
                REFUSED.forEach(refused -> jar.addClass(refused.bean()));
                PERMITTED.forEach(jar::addClass);
                jar.addClass(Produced.class);
            })
            .withConfigurationResource("application-integration.properties")
            // ArC drops a bean nobody uses before the check runs; every fixture has to stay
            .overrideConfigKey("quarkus.arc.remove-unused-beans", "false")
            .assertException(BearerTokenResultInjectionRefusalBootTest::assertInjectionRefusal);

    private record Refused(Class<?> bean, String injectionPoint, String scope) {

        String expectedStart() {
            return REFUSAL + injectionPoint.formatted(bean.getName()) + ", which belongs to a " + scope + " bean.";
        }
    }

    private static void assertInjectionRefusal(Throwable thrown) {
        List<String> refusals = refusals(thrown);
        assertAll("refusals: " + refusals + " of " + thrown,
                () -> assertAll(REFUSED.stream().map(refused -> () -> assertEquals(1,
                        refusals.stream().filter(message -> message.startsWith(refused.expectedStart())
                                && message.contains("Provider<BearerTokenResult>")).count(),
                        "one refusal must name " + refused))),
                () -> assertAll(PERMITTED.stream().map(permitted -> () -> assertTrue(
                        refusals.stream().noneMatch(message -> message.contains(permitted.getName())),
                        permitted.getName() + " is a permitted form"))),
                () -> assertEquals(REFUSED.size(), refusals.size(), "no other bean may be refused"));
    }

    /** Collects the refusals from the cause chain and the suppressed exceptions Quarkus attaches. */
    private static List<String> refusals(Throwable thrown) {
        List<String> refusals = new ArrayList<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> pending = new ArrayDeque<>();
        pending.push(thrown);
        while (!pending.isEmpty()) {
            Throwable current = pending.pop();
            if (!seen.add(current)) {
                continue;
            }
            if (current instanceof DeploymentException && current.getMessage() != null
                    && current.getMessage().startsWith(REFUSAL)) {
                refusals.add(current.getMessage());
            }
            if (current.getCause() != null) {
                pending.push(current.getCause());
            }
            for (Throwable suppressed : current.getSuppressed()) {
                pending.push(suppressed);
            }
        }
        return refusals;
    }

    @Test
    @DisplayName("Should not build the application")
    void shouldFailAugmentation() {
        // Never invoked: QuarkusExtensionTest skips test methods once assertException is set, and the
        // augmentation failure itself is asserted in assertInjectionRefusal.
        fail("Augmentation should have failed for a directly injected BearerTokenResult");
    }

    /** RESTEasy makes a resource class without a scope annotation a singleton. */
    @Path("/without-scope")
    public static class ResourceWithoutScope {

        @Inject
        @BearerToken
        BearerTokenResult tokenResult;

        @GET
        public String get() {
            return tokenResult.getStatus().name();
        }
    }

    @Singleton
    public static class SingletonConstructor {

        final BearerTokenResult tokenResult;

        @Inject
        public SingletonConstructor(@BearerToken BearerTokenResult tokenResult) {
            this.tokenResult = tokenResult;
        }
    }

    @ApplicationScoped
    public static class ApplicationScopedField {

        @Inject
        @BearerToken(requiredScopes = "read")
        BearerTokenResult tokenResult;
    }

    @ApplicationScoped
    public static class ApplicationScopedInitializer {

        BearerTokenResult tokenResult;

        @Inject
        void initialize(@BearerToken BearerTokenResult result) {
            tokenResult = result;
        }
    }

    /** Lives as long as the bean it is injected into. */
    @Dependent
    public static class DependentField {

        @Inject
        @BearerToken
        BearerTokenResult tokenResult;
    }

    public static class Produced {
    }

    @RequestScoped
    public static class ProducerParameter {

        @Produces
        @ApplicationScoped
        Produced produce(@BearerToken BearerTokenResult tokenResult) {
            return new Produced();
        }
    }

    @RequestScoped
    public static class RequestScopedField {

        @Inject
        @BearerToken
        BearerTokenResult tokenResult;
    }

    @Singleton
    public static class SingletonProvider {

        @Inject
        @BearerToken
        Provider<BearerTokenResult> tokenResult;
    }

    @ApplicationScoped
    public static class ApplicationScopedInstance {

        @Inject
        @BearerToken
        Instance<BearerTokenResult> tokenResult;
    }

    /** The parameter is resolved for each event and not kept. */
    @Singleton
    public static class SingletonObserver {

        void onEvent(@Observes Produced event, @BearerToken BearerTokenResult tokenResult) {
            assertNotNull(tokenResult);
        }
    }
}
