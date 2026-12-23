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

import de.cuioss.sheriff.token.bff.quarkus.BffAuthenticationMechanism;
import de.cuioss.sheriff.token.bff.quarkus.BffEndpoints;
import de.cuioss.sheriff.token.bff.quarkus.BffIdentityProvider;
import de.cuioss.sheriff.token.bff.quarkus.BffRouteRegistrar;
import de.cuioss.sheriff.token.bff.quarkus.TokenSheriffBffProducer;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;

/**
 * Build-time processor of the Token-Sheriff BFF extension.
 * <p>
 * At augmentation it
 * <ul>
 *   <li>registers the {@code token-sheriff-bff} feature;</li>
 *   <li>contributes {@link TokenSheriffBffProducer}, {@link BffRouteRegistrar},
 *       {@link BffAuthenticationMechanism} and {@link BffIdentityProvider} to the CDI bean archive — the
 *       extension's runtime jar is not part of the application's bean-discovery archive, so none would be
 *       found otherwise;</li>
 *   <li>registers the extension's own classes for the native image ({@code BFF-8}).</li>
 * </ul>
 * <p>
 * <strong>Native image.</strong> The registration covers the extension's own types only. The client
 * engine's types — its JSON converters and the classes it initialises at run time — are registered by the
 * client jar itself ({@code CLIENT-30}), and the session module needs none. Of the extension's own types
 * <ul>
 *   <li>none is read reflectively: the configuration is read key by key through MicroProfile Config, and
 *       the JSON bodies are written by the extension's own writer, so there is no reflection build item;</li>
 *   <li>{@link BffEndpoints} holds the {@link java.security.SecureRandom} the browser-binding values of the
 *       pending-login cookie come from. The class is initialised at run time, so no state of it — and no
 *       seeded generator — can be captured in the image heap, also should the class ever gain a static
 *       field.</li>
 * </ul>
 *
 * @since 1.0
 */
public class TokenSheriffBffProcessor {

    /** The feature name of the Token-Sheriff BFF extension. */
    static final String FEATURE = "token-sheriff-bff";

    private static final CuiLogger LOGGER = new CuiLogger(TokenSheriffBffProcessor.class);

    /** LogRecord for feature registration. */
    private static final LogRecord TOKEN_SHERIFF_BFF_FEATURE_REGISTERED = LogRecordModel.builder()
            .template("Token-Sheriff BFF feature registered")
            .prefix("TokenSheriffBff_Q_D")
            .identifier(1)
            .build();

    /**
     * Registers the Token-Sheriff BFF feature.
     *
     * @return a {@link FeatureBuildItem} for the {@code token-sheriff-bff} feature
     */
    @BuildStep
    public FeatureBuildItem feature() {
        LOGGER.info(TOKEN_SHERIFF_BFF_FEATURE_REGISTERED);
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Contributes the extension's producer, its route registrar and the two halves of its identity filter
     * ({@code BFF-5}) as beans. The registrar observes the router and is therefore never removed as unused,
     * and Quarkus keeps every authentication mechanism and identity provider; the beans of the producer are
     * created only when the extension is switched on.
     *
     * @return the {@link AdditionalBeanBuildItem} carrying the bean classes
     */
    @BuildStep
    public AdditionalBeanBuildItem additionalBeans() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(TokenSheriffBffProducer.class)
                .addBeanClass(BffRouteRegistrar.class)
                .addBeanClass(BffAuthenticationMechanism.class)
                .addBeanClass(BffIdentityProvider.class)
                .build();
    }

    /**
     * Has the class that holds the extension's {@link java.security.SecureRandom} initialised at run time
     * in a native image.
     *
     * @return the {@link RuntimeInitializedClassBuildItem} for {@link BffEndpoints}
     */
    @BuildStep
    public RuntimeInitializedClassBuildItem runtimeInitializedClasses() {
        return new RuntimeInitializedClassBuildItem(BffEndpoints.class.getName());
    }
}
