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

import de.cuioss.sheriff.token.bff.quarkus.BffEndpoints;
import de.cuioss.sheriff.token.bff.quarkus.BffRouteRegistrar;
import de.cuioss.sheriff.token.bff.quarkus.TokenSheriffBffProducer;
import de.cuioss.sheriff.token.quarkus.deployment.BearerEndpointsWithoutScopeBuildItem;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.resteasy.common.spi.ResteasyJaxrsProviderBuildItem;
import io.quarkus.resteasy.reactive.spi.ContainerResponseFilterBuildItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The build steps of the BFF extension, called as plain methods: the feature, the beans the runtime jar
 * contributes, and the native-image registration of the extension's own classes ({@code BFF-8}).
 */
@EnableTestLogger
@DisplayName("TokenSheriffBffProcessor build steps")
class TokenSheriffBffProcessorTest {

    private final TokenSheriffBffProcessor processor = new TokenSheriffBffProcessor();

    @Test
    @DisplayName("registers the token-sheriff-bff feature")
    void shouldRegisterFeature() {
        FeatureBuildItem feature = processor.feature();

        assertEquals("token-sheriff-bff", feature.getName());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                "TokenSheriffBff_Q_D-1: Token-Sheriff BFF feature registered");
    }

    @Test
    @DisplayName("contributes the producer, the route registrar, the identity filter's pair and the HTTP security as beans")
    void shouldContributeBeans() {
        AdditionalBeanBuildItem beans = processor.additionalBeans();

        assertEquals(Set.of(TokenSheriffBffProducer.class.getName(), BffRouteRegistrar.class.getName(),
                        "de.cuioss.sheriff.token.bff.quarkus.BffAuthenticationMechanism",
                        "de.cuioss.sheriff.token.bff.quarkus.BffHttpSecurity",
                        "de.cuioss.sheriff.token.bff.quarkus.BffIdentityProvider"),
                Set.copyOf(beans.getBeanClasses()));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "-", value = {
            "io.quarkus.resteasy, 1, 1, 0", "io.quarkus.resteasy.reactive, 1, 0, 1", "io.quarkus.unrelated, 0, 0, 0"})
    @DisplayName("registers the challenge filter with the application's REST stack only")
    void shouldRegisterChallengeFilterWithRestStack(String capability, int beanCount, int classicCount, int restCount) {
        List<AdditionalBeanBuildItem> beans = new ArrayList<>();
        List<ResteasyJaxrsProviderBuildItem> classic = new ArrayList<>();
        List<ContainerResponseFilterBuildItem> rest = new ArrayList<>();

        processor.registerChallengeFilter(new Capabilities(Set.of(capability)), beans::add, classic::add, rest::add);

        assertEquals(List.of(beanCount, classicCount, restCount), List.of(beans.size(), classic.size(), rest.size()));
    }

    @Test
    @DisplayName("registers the places that take a bearer token without a required scope as a bean")
    void shouldRegisterBearerEndpointsWithoutScope() {
        List<String> endpoints = List.of("@BearerAuth on method org.example.Orders#list");

        // What the bean holds in a started application is asserted by the BffBearerKindSeparation boot tests
        SyntheticBeanBuildItem bean = processor
                .bearerEndpointsWithoutScope(new BearerEndpointsWithoutScopeBuildItem(endpoints));

        assertNotNull(bean, "the build step registers the bean");
    }

    @Test
    @DisplayName("initialises the class that holds the extension's SecureRandom at run time in a native image")
    void shouldInitialiseEndpointsAtRunTime() {
        RuntimeInitializedClassBuildItem item = processor.runtimeInitializedClasses();

        assertEquals(BffEndpoints.class.getName(), item.getClassName());
    }

    @Test
    @DisplayName("declares every method as a build step, and none that registers a class for reflection")
    void shouldDeclareBuildSteps() {
        List<Method> methods = Arrays.stream(TokenSheriffBffProcessor.class.getDeclaredMethods())
                .filter(method -> !method.isSynthetic()).toList();

        assertFalse(methods.isEmpty(), "the processor declares its build steps as methods");
        assertEquals(List.of(), methods.stream().filter(method -> !method.isAnnotationPresent(BuildStep.class))
                .map(Method::getName).toList(), "a method without @BuildStep is never invoked by Quarkus");
        assertTrue(methods.stream().noneMatch(method -> method.getReturnType() == ReflectiveClassBuildItem.class),
                "the extension reads none of its own types reflectively; the engine's are the client jar's");
    }
}
