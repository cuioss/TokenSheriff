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
package de.cuioss.sheriff.token.validation.jwks;

import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.jwks.http.HttpJwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.JWKSKeyLoader;
import de.cuioss.tools.logging.CuiLogger;
import lombok.experimental.UtilityClass;

/**
 * Factory for creating instances of {@link JwksLoader}.
 * <p>
 * Key features:
 * <ul>
 *   <li>One factory method per JWKS source, chosen by the caller: see the {@code create...Loader}
 *       methods of this class</li>
 *   <li>Creates loaders without a SecurityEventCounter: the counter is supplied afterwards through
 *       {@link JwksLoader#initJWKSLoader(de.cuioss.sheriff.token.commons.events.SecurityEventCounter)},
 *       which also starts loading the keys</li>
 * </ul>
 * <p>
 * Usage example (exercised by {@code JwksLoaderFactoryTest}):
 * {@snippet :
 * SecurityEventCounter securityEventCounter = new SecurityEventCounter();
 * HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
 *     .jwksUrl("https://auth.example.com/.well-known/jwks.json")
 *     .issuerIdentifier("https://auth.example.com") // required for a direct jwksUrl
 *     .refreshIntervalSeconds(60)
 *     .build();
 *
 * JwksLoader loader = JwksLoaderFactory.createHttpLoader(config);
 * CompletableFuture<LoaderStatus> initFuture = loader.initJWKSLoader(securityEventCounter);
 *
 * // getKeyInfo never triggers loading: wait for the asynchronous initial load first
 * initFuture.join();
 * // After initialization completes
 * Optional<KeyInfo> keyInfo = loader.getKeyInfo("kid123");
 * }
 * <p>
 * See specification: <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#jwks-integration">Technical Components Specification - JwksLoader</a>
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@UtilityClass
public class JwksLoaderFactory {

    private static final CuiLogger LOGGER = new CuiLogger(JwksLoaderFactory.class);

    /**
     * The parser configuration of a key set read from a file or given as a string. The
     * {@code ParserConfig} of the validator does not reach these loaders, and the default bound of a
     * decoded token part (8 KB) is too small for a key set with a few RSA keys: such a key set is
     * bound by the size an HTTP key set may have, {@link ParserConfig#DEFAULT_MAX_HTTP_RESPONSE_SIZE}.
     */
    private static final ParserConfig LOCAL_KEY_SET_PARSER_CONFIG = ParserConfig.builder()
            .maxPayloadSize(ParserConfig.DEFAULT_MAX_HTTP_RESPONSE_SIZE)
            .build();


    /**
     * Creates a JwksLoader that loads JWKS from an HTTP endpoint.
     * The SecurityEventCounter must be initialized separately via initJWKSLoader().
     *
     * @param config the configuration for the HTTP JWKS loader
     * @return an instance of JwksLoader
     */
   
    public static JwksLoader createHttpLoader(HttpJwksLoaderConfig config) {
        return new HttpJwksLoader(config);
    }


    /**
     * Creates a JwksLoader that loads JWKS from a file.
     * The SecurityEventCounter must be initialized separately via initJWKSLoader().
     *
     * @param filePath the path to the JWKS file
     * @return an instance of JwksLoader
     */
   
    public static JwksLoader createFileLoader(String filePath) {
        LOGGER.debug("Resolving key loader for JWKS file: %s", filePath);
        return JWKSKeyLoader.builder()
                .jwksFilePath(filePath) // Store the file path for deferred loading
                .parserConfig(LOCAL_KEY_SET_PARSER_CONFIG)
                .jwksType(JwksType.FILE)
                .build();
    }

    /**
     * Creates a JwksLoader that loads JWKS from in-memory string content.
     * The SecurityEventCounter must be initialized separately via initJWKSLoader().
     *
     * @param jwksContent the JWKS content as a string
     * @return an instance of JwksLoader
     */
   
    public static JwksLoader createInMemoryLoader(String jwksContent) {
        LOGGER.debug("Resolving key loader for in-memory JWKS data");
        return JWKSKeyLoader.builder()
                .jwksContent(jwksContent) // Store the content for deferred loading
                .parserConfig(LOCAL_KEY_SET_PARSER_CONFIG)
                .jwksType(JwksType.MEMORY)
                .build();
    }

}
