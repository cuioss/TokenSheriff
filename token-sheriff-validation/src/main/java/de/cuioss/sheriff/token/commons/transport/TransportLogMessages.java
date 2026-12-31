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
package de.cuioss.sheriff.token.commons.transport;

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

/**
 * Log messages emitted by the {@code commons} transport layer (OIDC discovery and JWKS
 * retrieval / parsing).
 * <p>
 * These records were split out of {@code JWTValidationLogMessages} when the transport cluster
 * moved into {@code commons.transport} (Plan 05). They keep the global {@code TokenSheriff-}
 * prefix and their original identifiers so the {@code doc/LogMessages.adoc} registry and any
 * log-identifier assertions remain unchanged — only the owning Java class differs.
 * <p>
 * As part of the {@code commons} base layer, this class must not depend on the
 * {@code de.cuioss.sheriff.token.validation} packages (the ArchUnit boundary).
 *
 * @since 1.0
 */
@UtilityClass
public final class TransportLogMessages {

    private static final String PREFIX = "TokenSheriff";

    /**
     * Warn-level transport messages (WARN range 100-199).
     */
    @UtilityClass
    public static final class WARN {
        public static final LogRecord INVALID_JWKS_URI = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(116)
                .template("Creating HttpJwksLoaderConfig with invalid JWKS URI. build() throws an IllegalArgumentException and creates no configuration.")
                .build();

        public static final LogRecord JWKS_JSON_PARSE_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(130)
                .template("Failed to parse JWKS JSON: %s")
                .build();

        public static final LogRecord INVALID_BASE64_URL_ENCODING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(132)
                .template("Invalid Base64 URL encoding detected for JWK field: %s")
                .build();

        public static final LogRecord INSECURE_HTTP_WELLKNOWN = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(129)
                .template("Using insecure HTTP protocol for well-known discovery endpoint: %s - HTTPS should be used in production")
                .build();

        public static final LogRecord INSECURE_HTTP_JWKS = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(139)
                .template("Using insecure HTTP protocol for JWKS endpoint: %s - HTTPS should be used in production")
                .build();

        public static final LogRecord JWKS_PARSE_NULL_RESULT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(140)
                .template("DSL-JSON returned null for JWKS parsing")
                .build();

        public static final LogRecord JWKS_PARSE_IO_ERROR = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(141)
                .template("Failed to parse JWKS content: %s")
                .build();

        /**
         * The SSRF egress guard ({@link EgressPolicy}) blocked the well-known discovery fetch because
         * the discovery host resolved to a disallowed address: loopback ({@code 127.0.0.0/8},
         * {@code ::1}), link-local ({@code 169.254.0.0/16}, {@code fe80::/10}), site-local
         * ({@code 10.0.0.0/8}, {@code 172.16.0.0/12}, {@code 192.168.0.0/16}), IPv6 unique-local
         * ({@code fc00::/7}), shared address space ({@code 100.64.0.0/10}), "this network"
         * ({@code 0.0.0.0/8}) and the IPv6 wildcard {@code ::}, limited broadcast
         * ({@code 255.255.255.255}) or multicast ({@code 224.0.0.0/4}, {@code ff00::/8}).
         */
        public static final LogRecord SSRF_EGRESS_BLOCKED_DISCOVERY = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(168)
                .template("SSRF egress guard blocked well-known discovery fetch: %s")
                .build();

        /**
         * Logged once by {@code HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#build()} when the
         * refresh interval is 0. The argument is the host of the configured JWKS or discovery
         * endpoint. With this setting the keys of the first load are never fetched again.
         */
        public static final LogRecord JWKS_REFRESH_SWITCHED_OFF = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(178)
                .template("JWKS refresh is switched off for the key source on host '%s' (refreshIntervalSeconds is 0): the keys of the first load are never fetched again, so a rotated key is not found and a withdrawn key stays trusted")
                .build();
    }

    /**
     * Error-level transport messages (ERROR range 200-299).
     */
    @UtilityClass
    public static final class ERROR {
        public static final LogRecord JSON_PARSE_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(204)
                .template("Failed to parse JSON from %s: %s")
                .build();
    }
}
