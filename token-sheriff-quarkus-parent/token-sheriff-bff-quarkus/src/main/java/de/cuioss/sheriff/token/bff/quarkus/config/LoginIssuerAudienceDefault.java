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
package de.cuioss.sheriff.token.bff.quarkus.config;

import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.config.ConfigValueParser;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorContext;
import io.smallrye.config.ConfigValue;
import io.smallrye.config.Converters;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.util.List;

/**
 * Gives the issuer entry of the login its ID-token audience ({@code BFF-12}): the client id.
 * <p>
 * The validation extension checks the audience of an ID token against
 * {@code sheriff.token.issuers.<name>.expected-id-token-audience} when that key is set, and against
 * {@code expected-audience} otherwise ({@code VALIDATION-8.8}). An application that logs users in and takes
 * bearer tokens as well would have to name its client id in {@code expected-audience} for the login, and
 * the ID token of a login would then pass as a bearer token. This interceptor answers the key of the
 * ID-token audience with {@code sheriff.client.client-id} instead, so that {@code expected-audience} names
 * the API alone.
 * <p>
 * It answers only when all of this holds, and passes every other request on unchanged:
 * <ul>
 *   <li>the key has no value of the integrator's, which wins;</li>
 *   <li>{@link BffRuntimeConfig#ENABLED} is {@code true};</li>
 *   <li>the entry is that of the login: its {@code issuer-identifier} is {@code sheriff.client.issuer};</li>
 *   <li>the entry names an audience for access tokens, {@code expected-audience} or
 *       {@code expected-access-token-audience}. An entry without one is that of an application that only logs
 *       users in or has not decided on the audience yet, and stays as it is;</li>
 *   <li>{@code expected-audience} is not the integrator's list for ID tokens already. It is when
 *       {@code expected-access-token-audience} takes its place for access tokens and it names the client id;
 *       the client id alone would then drop the other values of that list.</li>
 * </ul>
 * The other keys are read through the whole configuration, so an expression in one of them is resolved
 * before the values are compared.
 * <p>
 * The class is registered as a service of SmallRye Config, which is how Quarkus finds an interceptor of an
 * extension; it is no bean.
 *
 * @since 1.0
 */
public class LoginIssuerAudienceDefault implements ConfigSourceInterceptor {

    @Serial
    private static final long serialVersionUID = 1L;

    /** What a reader of the configuration is told the value comes from. */
    static final String SOURCE_NAME = "Token-Sheriff BFF: the client id as the ID-token audience of the login's issuer";

    private static final String ENTRY_PLACEHOLDER = "%s";

    /** {@code sheriff.token.issuers.}: what the key of an issuer entry starts with. */
    private static final String ENTRY_PREFIX = JwtPropertyKeys.ISSUERS.BASE.substring(0,
            JwtPropertyKeys.ISSUERS.BASE.indexOf(ENTRY_PLACEHOLDER));

    /** {@code .expected-id-token-audience}: what the key this interceptor answers ends with. */
    private static final String ID_TOKEN_AUDIENCE_SUFFIX = JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE
            .substring(ENTRY_PREFIX.length() + ENTRY_PLACEHOLDER.length());

    @Override
    public @Nullable ConfigValue getValue(ConfigSourceInterceptorContext context, String name) {
        ConfigValue configured = context.proceed(name);
        if (isSet(configured) || !isIdTokenAudienceOfAnEntry(name)) {
            return configured;
        }
        String entry = name.substring(ENTRY_PREFIX.length(), name.length() - ID_TOKEN_AUDIENCE_SUFFIX.length());
        String clientId = clientIdOfLogin(context, entry);
        if (clientId == null) {
            return configured;
        }
        return ConfigValue.builder().withName(name).withValue(clientId).withRawValue(clientId)
                .withConfigSourceName(SOURCE_NAME).build();
    }

    private static boolean isIdTokenAudienceOfAnEntry(String name) {
        return name.startsWith(ENTRY_PREFIX) && name.endsWith(ID_TOKEN_AUDIENCE_SUFFIX)
                && name.length() > ENTRY_PREFIX.length() + ID_TOKEN_AUDIENCE_SUFFIX.length();
    }

    /**
     * @return the client id, if {@code entry} is the entry of the login, names an audience for access tokens
     *         and has no list for ID tokens in {@code expected-audience}; {@code null} otherwise
     */
    private static @Nullable String clientIdOfLogin(ConfigSourceInterceptorContext context, String entry) {
        if (!isEnabled(context)) {
            return null;
        }
        String issuer = value(context, ClientRuntimeConfig.ISSUER);
        String clientId = value(context, ClientRuntimeConfig.CLIENT_ID);
        if (issuer == null || clientId == null
                || !issuer.equals(value(context, JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(entry)))) {
            return null;
        }
        List<String> general = list(context, JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(entry));
        List<String> ofAccessTokens = list(context,
                JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(entry));
        if (ofAccessTokens.isEmpty()) {
            return general.isEmpty() ? null : clientId;
        }
        return general.contains(clientId) ? null : clientId;
    }

    /** The values of a list key, as the validation extension reads them. */
    private static List<String> list(ConfigSourceInterceptorContext context, String key) {
        String list = value(context, key);
        return list == null ? List.of() : ConfigValueParser.splitCsv(list);
    }

    private static boolean isEnabled(ConfigSourceInterceptorContext context) {
        String enabled = value(context, BffRuntimeConfig.ENABLED);
        return enabled != null && Boolean.TRUE.equals(Converters.getImplicitConverter(Boolean.class).convert(enabled));
    }

    /** The value of another key, read through the whole configuration; {@code null} when it has none. */
    private static @Nullable String value(ConfigSourceInterceptorContext context, String key) {
        ConfigValue value = context.restart(key);
        return isSet(value) ? value.getValue() : null;
    }

    /** MicroProfile Config reads an empty value as not set. */
    private static boolean isSet(@Nullable ConfigValue value) {
        return value != null && value.getValue() != null && !value.getValue().isEmpty();
    }
}
