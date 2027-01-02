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
package de.cuioss.sheriff.token.validation.dpop;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * Configuration for DPoP (Demonstrating Proof of Possession) validation per RFC 9449.
 * <p>
 * This class is immutable after construction and thread-safe.
 * A {@code DpopConfig} instance is only created when DPoP validation is enabled
 * for a given issuer.
 * </p>
 * <p>
 * Configuration options:
 * <ul>
 *   <li>{@code required} - When {@code true}, tokens without {@code cnf.jkt} are rejected.
 *       When {@code false} (default), tokens without {@code cnf.jkt} pass normally (bearer mode).</li>
 *   <li>{@code proofMaxAgeSeconds} - Maximum age of a DPoP proof JWT's {@code iat} claim (default: 300s).</li>
 *   <li>{@code nonceCacheSize} - Soft cap on the number of jti entries for replay protection
 *       (default: 10000). It is not a maximum: a jti still inside its TTL window is never evicted,
 *       so the cache can exceed the cap by at most the number of jtis that arrive within one TTL
 *       window (arrival rate x TTL); those entries are reclaimed once their window has closed.</li>
 *   <li>{@code nonceCacheTtlSeconds} - Least time a jti stays in the replay cache (default: 360s). A value
 *       at or below zero, or above 86400, is rejected by {@code build()} with an
 *       {@link IllegalArgumentException}. A jti is kept longer when its proof stays acceptable longer: the
 *       {@code TokenValidator} keeps it for at least {@code proofMaxAgeSeconds} plus the clock skew of the
 *       issuer plus one second.</li>
 * </ul>
 * <p>
 * The replay cache belongs to one {@code TokenValidator} and is held in memory. A proof that one node has
 * accepted is accepted once more by every other node, and by the same node after a restart, for as long as
 * the proof is fresh. A short {@code proofMaxAgeSeconds} limits that time.
 *
 * @since 1.0
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9449">RFC 9449 - OAuth 2.0 Demonstrating Proof of Possession (DPoP)</a>
 */
@Getter
@EqualsAndHashCode
@ToString
public class DpopConfig {

    /** Default maximum age in seconds for DPoP proof {@code iat} claim. */
    public static final long DEFAULT_PROOF_MAX_AGE_SECONDS = 300;

    /** Default soft cap on the number of jti entries in the replay cache. */
    public static final int DEFAULT_NONCE_CACHE_SIZE = 10_000;

    /** Default least time in seconds a jti stays in the replay cache. */
    public static final long DEFAULT_NONCE_CACHE_TTL_SECONDS = 360;

    /**
     * Whether DPoP validation is required for this issuer.
     * <p>
     * When {@code true}, tokens without a {@code cnf.jkt} claim are rejected.
     * When {@code false} (default), tokens without {@code cnf.jkt} pass normally (bearer mode),
     * but tokens that do contain {@code cnf.jkt} must present a valid DPoP proof.
     * </p>
     */
    boolean required;

    /**
     * Maximum acceptable age in seconds for a DPoP proof JWT's {@code iat} claim.
     * Proofs older than this value are rejected as stale.
     */
    long proofMaxAgeSeconds;

    /**
     * Soft cap on the number of entries in the jti replay protection cache.
     * <p>
     * This is not a hard maximum. A jti still inside its TTL window is never evicted, because
     * forgetting it early would permit a replay, so the cache can exceed this value by at most the
     * number of jtis that arrive within one TTL window. Those entries are reclaimed by the periodic
     * expiry sweep or by an over-cap insert once their window has closed.
     * </p>
     */
    int nonceCacheSize;

    /**
     * Least time in seconds a jti stays in the replay cache. It stays longer while its proof can still be
     * accepted; see the class description.
     */
    long nonceCacheTtlSeconds;

    private DpopConfig(boolean required, long proofMaxAgeSeconds,
            int nonceCacheSize, long nonceCacheTtlSeconds) {
        this.required = required;
        this.proofMaxAgeSeconds = proofMaxAgeSeconds;
        this.nonceCacheSize = nonceCacheSize;
        this.nonceCacheTtlSeconds = nonceCacheTtlSeconds;
    }

    /**
     * Creates a new builder for DpopConfig.
     *
     * @return a new DpopConfigBuilder instance
     */
    public static DpopConfigBuilder builder() {
        return new DpopConfigBuilder();
    }

    /**
     * Builder for {@link DpopConfig} with sensible defaults.
     */
    public static class DpopConfigBuilder {
        private boolean required = false;
        private long proofMaxAgeSeconds = DEFAULT_PROOF_MAX_AGE_SECONDS;
        private int nonceCacheSize = DEFAULT_NONCE_CACHE_SIZE;
        private long nonceCacheTtlSeconds = DEFAULT_NONCE_CACHE_TTL_SECONDS;

        /**
         * Sets whether DPoP validation is required.
         *
         * @param required {@code true} to require DPoP for all tokens
         * @return this builder instance
         */
        public DpopConfigBuilder required(boolean required) {
            this.required = required;
            return this;
        }

        /**
         * Sets the maximum age for DPoP proof {@code iat} claims.
         *
         * @param proofMaxAgeSeconds maximum age in seconds
         * @return this builder instance
         */
        public DpopConfigBuilder proofMaxAgeSeconds(long proofMaxAgeSeconds) {
            this.proofMaxAgeSeconds = proofMaxAgeSeconds;
            return this;
        }

        /**
         * Sets the soft cap of the jti replay cache.
         *
         * @param nonceCacheSize soft cap on the number of entries; in-window entries are never evicted
         * @return this builder instance
         */
        public DpopConfigBuilder nonceCacheSize(int nonceCacheSize) {
            this.nonceCacheSize = nonceCacheSize;
            return this;
        }

        /**
         * Sets the least time a jti stays in the replay cache.
         *
         * @param nonceCacheTtlSeconds time in seconds
         * @return this builder instance
         */
        public DpopConfigBuilder nonceCacheTtlSeconds(long nonceCacheTtlSeconds) {
            this.nonceCacheTtlSeconds = nonceCacheTtlSeconds;
            return this;
        }

        /**
         * Builds the DpopConfig instance.
         *
         * @return a validated DpopConfig
         * @throws IllegalArgumentException if configuration values are invalid
         */
        public DpopConfig build() {
            if (proofMaxAgeSeconds <= 0) {
                throw new IllegalArgumentException("proofMaxAgeSeconds must be positive, got: " + proofMaxAgeSeconds);
            }
            if (proofMaxAgeSeconds > 3600) {
                throw new IllegalArgumentException("proofMaxAgeSeconds must not exceed 3600 (1 hour), got: " + proofMaxAgeSeconds);
            }
            if (nonceCacheSize <= 0) {
                throw new IllegalArgumentException("nonceCacheSize must be positive, got: " + nonceCacheSize);
            }
            if (nonceCacheTtlSeconds <= 0) {
                throw new IllegalArgumentException("nonceCacheTtlSeconds must be positive, got: " + nonceCacheTtlSeconds);
            }
            if (nonceCacheTtlSeconds > 86400) {
                throw new IllegalArgumentException("nonceCacheTtlSeconds must not exceed 86400 (24 hours), got: " + nonceCacheTtlSeconds);
            }
            return new DpopConfig(required, proofMaxAgeSeconds, nonceCacheSize, nonceCacheTtlSeconds);
        }
    }
}
