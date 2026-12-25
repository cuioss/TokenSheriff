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
package de.cuioss.sheriff.token.client.quarkus.deployment;

import de.cuioss.sheriff.token.client.quarkus.ClientExceptionMapper;
import de.cuioss.sheriff.token.client.quarkus.JoinedRefreshExceptionMapper;
import de.cuioss.sheriff.token.client.quarkus.TokenSheriffClientProducer;
import de.cuioss.sheriff.token.client.quarkus.TokenSheriffClientRecorder;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.resteasy.common.spi.ResteasyJaxrsProviderBuildItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link TokenSheriffClientProcessor}.
 */
@EnableTestLogger
class TokenSheriffClientProcessorTest {

    private final TokenSheriffClientProcessor processor = new TokenSheriffClientProcessor();

    @Test
    @DisplayName("Should register the token-sheriff-client feature")
    void shouldRegisterTokenSheriffClientFeature() {
        FeatureBuildItem featureItem = processor.feature();

        assertNotNull(featureItem, "the feature build item must be produced");
        assertEquals("token-sheriff-client", featureItem.getName(), "the feature name must be stable");
    }

    @Test
    @DisplayName("Should contribute the client producer to the CDI bean archive")
    void shouldRegisterClientProducerBean() {
        AdditionalBeanBuildItem beanItem = processor.additionalBeans();

        assertNotNull(beanItem, "the additional-bean build item must be produced");
        assertTrue(beanItem.getBeanClasses().contains(TokenSheriffClientProducer.class.getName()),
                "the producer bean class must be registered so the engine beans are discoverable");
    }

    @Test
    @DisplayName("Should register the ClientExceptionMapper as a JAX-RS provider")
    void shouldRegisterClientExceptionMapperProvider() throws Exception {
        ResteasyJaxrsProviderBuildItem providerItem = processor.registerClientExceptionMapper();

        assertNotNull(providerItem, "the JAX-RS provider build item must be produced");
        assertEquals(ClientExceptionMapper.class.getName(), providerItem.getName(),
                "the ClientExceptionMapper must be registered because the runtime jar is not indexed");
        assertTrue(TokenSheriffClientProcessor.class.getDeclaredMethod("registerClientExceptionMapper")
                        .isAnnotationPresent(BuildStep.class),
                "registerClientExceptionMapper must be a @BuildStep, otherwise Quarkus never invokes it");
    }

    @Test
    @DisplayName("Should register the JoinedRefreshExceptionMapper as a JAX-RS provider")
    void shouldRegisterJoinedRefreshExceptionMapperProvider() throws Exception {
        assertEquals(JoinedRefreshExceptionMapper.class.getName(),
                processor.registerJoinedRefreshExceptionMapper().getName());
        assertTrue(TokenSheriffClientProcessor.class.getDeclaredMethod("registerJoinedRefreshExceptionMapper")
                .isAnnotationPresent(BuildStep.class), "Quarkus only invokes a @BuildStep");
    }

    @Test
    @DisplayName("Should record the discovery cache injection check at runtime init")
    void shouldRecordDiscoveryCacheInjectionCheckAtRuntimeInit() throws Exception {
        Method buildStep = TokenSheriffClientProcessor.class.getDeclaredMethod("requireDiscoveryCacheForInjection",
                ValidationPhaseBuildItem.class, TokenSheriffClientRecorder.class);
        Record recording = buildStep.getAnnotation(Record.class);

        assertAll("discovery cache injection check build step",
                () -> assertTrue(buildStep.isAnnotationPresent(BuildStep.class),
                        "requireDiscoveryCacheForInjection must be a @BuildStep, otherwise Quarkus never invokes it"),
                () -> assertNotNull(recording, "the check must be recorded, because it reads runtime configuration"),
                () -> assertEquals(ExecutionTime.RUNTIME_INIT, recording.value(),
                        "the enabled property is runtime configuration, so the check runs at runtime init"));
    }
}
