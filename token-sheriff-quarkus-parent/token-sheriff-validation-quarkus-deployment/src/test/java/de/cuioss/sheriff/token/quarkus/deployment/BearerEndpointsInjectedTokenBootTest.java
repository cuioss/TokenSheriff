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

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.deployment.builditem.RunTimeConfigurationDefaultBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.security.Principal;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The injection points of an application that the build lists as places taking a bearer token without a
 * required scope ({@link TokenSheriffProcessor#findInjectedTokensWithoutScope}): those that receive the
 * {@code JsonWebToken} of this extension, directly, through {@code Provider} and at a constructor.
 * <p>
 * The application replaces the producer of {@code Principal}, so no injected {@code Principal} is a place: it
 * is not the bearer token of this extension. The build step of the test consumes the item, as an extension
 * that judges the places does, and hands the list to the started application as a configuration value.
 */
@Tag("quarkus-boot")
@DisplayName("Injected JsonWebToken and Principal as places that take a bearer token without a scope")
class BearerEndpointsInjectedTokenBootTest {

    private static final String KEY = "test.bearer-endpoints-without-scope";

    private static final String SEPARATOR = " | ";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(FieldHolder.class, ProviderHolder.class,
                    ConstructorHolder.class, ProducerParameterHolder.class, ScopedClassHolder.class,
                    ScopedMethodsHolder.class, ScopedMethodsWithCallbackHolder.class, PartlyScopedHolder.class,
                    PrincipalHolder.class, ApplicationPrincipalProducer.class))
            .withConfigurationResource("application-integration.properties")
            .addBuildChainCustomizer(handingOverThePlaces());

    private static Consumer<BuildChainBuilder> handingOverThePlaces() {
        return chain -> chain.addBuildStep(context -> context.produce(new RunTimeConfigurationDefaultBuildItem(KEY,
                String.join(SEPARATOR, context.consume(BearerEndpointsWithoutScopeBuildItem.class).getEndpoints()))))
                .consumes(BearerEndpointsWithoutScopeBuildItem.class)
                .produces(RunTimeConfigurationDefaultBuildItem.class)
                .build();
    }

    private static String injectedJsonWebToken(String member) {
        return "an injected JsonWebToken at " + member;
    }

    @Test
    @DisplayName("lists the JsonWebToken of the extension where no scope guards it, and no Principal of the application")
    void shouldListInjectedTokensWithoutScope() {
        String places = ConfigProvider.getConfig().getOptionalValue(KEY, String.class).orElse("");

        assertEquals(List.of(
                injectedJsonWebToken("field " + FieldHolder.class.getName() + "#token"),
                injectedJsonWebToken("field " + PartlyScopedHolder.class.getName() + "#token"),
                injectedJsonWebToken("field " + ProviderHolder.class.getName() + "#token"),
                injectedJsonWebToken("field " + ScopedMethodsWithCallbackHolder.class.getName() + "#token"),
                injectedJsonWebToken("parameter 0 of method " + ConstructorHolder.class.getName() + "#<init>"),
                injectedJsonWebToken("parameter 0 of method " + ProducerParameterHolder.class.getName() + "#produce")),
                List.of(places.split(" \\| ")));
    }

    @ApplicationScoped
    public static class FieldHolder {

        @Inject
        JsonWebToken token;
    }

    @ApplicationScoped
    public static class ProviderHolder {

        @Inject
        Provider<JsonWebToken> token;
    }

    @ApplicationScoped
    public static class ConstructorHolder {

        private final JsonWebToken token;

        @Inject
        ConstructorHolder(JsonWebToken token) {
            this.token = token;
        }

        String subject() {
            return token.getSubject();
        }
    }

    /** The container calls a producer method without the interceptor of the class. */
    @ApplicationScoped
    @BearerAuth(requiredScopes = "read")
    public static class ProducerParameterHolder {

        @Produces
        Integer produce(JsonWebToken token) {
            return token.getClaimNames().size();
        }
    }

    @ApplicationScoped
    @BearerAuth(requiredScopes = "read")
    public static class ScopedClassHolder {

        @Inject
        JsonWebToken token;

        public String subject() {
            return token.getSubject();
        }
    }

    @ApplicationScoped
    public static class ScopedMethodsHolder {

        @Inject
        Instance<JsonWebToken> token;

        @BearerAuth(requiredScopes = "read")
        public String subject() {
            return token.get().getSubject();
        }

        @BearerAuth(requiredScopes = "write")
        public String issuer() {
            return token.get().getIssuer();
        }
    }

    /** No interceptor guards the callback, which can read the token of the request the bean is created in. */
    @RequestScoped
    public static class ScopedMethodsWithCallbackHolder {

        @Inject
        JsonWebToken token;

        @PostConstruct
        void init() {
            // reads nothing here
        }

        @BearerAuth(requiredScopes = "read")
        public String subject() {
            return token.getSubject();
        }
    }

    @ApplicationScoped
    public static class PartlyScopedHolder {

        @Inject
        JsonWebToken token;

        @BearerAuth(requiredScopes = "read")
        public String subject() {
            return token.getSubject();
        }

        public String issuer() {
            return token.getIssuer();
        }
    }

    @ApplicationScoped
    public static class PrincipalHolder {

        @Inject
        Principal principal;

        @Inject
        Instance<Principal> lookedUp;
    }

    @ApplicationScoped
    public static class ApplicationPrincipalProducer {

        @Produces
        @Alternative
        @Priority(1)
        @RequestScoped
        Principal principal() {
            return () -> "of the application";
        }
    }
}
