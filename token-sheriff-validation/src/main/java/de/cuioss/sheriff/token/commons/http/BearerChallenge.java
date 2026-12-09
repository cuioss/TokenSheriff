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
package de.cuioss.sheriff.token.commons.http;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Builds the {@code WWW-Authenticate} field value of an RFC 6750 §3.1 {@code insufficient_scope} challenge
 * or of an RFC 9470 {@code insufficient_user_authentication} (step-up) challenge.
 * <p>
 * The value has the form
 * {@code Bearer realm="...", error="insufficient_scope", error_description="...", scope="..."}, where
 * {@code realm}, {@code error_description} and {@code scope} are optional and appear only when set. The
 * builder returns a plain {@link String}; it never decides an HTTP status, so the caller pairs the value
 * with the status its own contract prescribes (RFC 6750 recommends 403, an integration may answer 401).
 * <p>
 * Inputs are checked so that a caller-supplied value can neither split the header nor add a parameter,
 * and so that the output is always a value the sibling client parser
 * ({@code InsufficientScopeChallengeParser}) accepts:
 * <ul>
 *   <li>Scopes are sorted and duplicates are collapsed; an empty scope set omits the {@code scope}
 *       attribute. Every scope name must match the RFC 6749 §3.3 {@code scope-token} grammar
 *       ({@code %x21 / %x23-5B / %x5D-7E}, at least one character); any other name - one holding a space,
 *       a quote, a backslash, a control character or a non-ASCII character, or an empty name - is refused
 *       with {@link IllegalArgumentException}, never escaped.</li>
 *   <li>{@code realm} and {@code error_description} are written as RFC 9110 §5.6.4 quoted strings:
 *       {@code "} and {@code \} are escaped with a backslash. A value holding CR, LF, NUL, any other C0
 *       control character (horizontal tab included) or DEL is refused with
 *       {@link IllegalArgumentException}.</li>
 *   <li>At most {@value #MAX_SCOPE_TOKENS} distinct scope tokens and at most {@value #MAX_LENGTH}
 *       characters of output are produced, matching the bounds the client parser reads; a challenge
 *       beyond either is refused with {@link IllegalArgumentException} when it is built.</li>
 * </ul>
 * <p>
 * The builder bounds its own work on hostile input as well. It holds at most
 * {@value #MAX_SCOPE_TOKENS}{@code + 1} distinct scopes: every further name is still checked against the
 * grammar but not kept, since one scope past the bound already makes {@link Builder#build()} refuse. It
 * scans at most {@value #MAX_LENGTH} characters of a {@code realm} or {@code error_description}, and
 * {@code build()} refuses a value longer than {@value #MAX_LENGTH} characters before copying it - a
 * {@code realm}, an {@code error_description}, or a scope text whose space-joined length, computed without
 * joining it, exceeds the bound. A control
 * character past that point is therefore not reported by the setter; the value is refused by
 * {@code build()} for its length instead.
 * <p>
 * The class is framework-neutral (it depends on {@code java.util} and JSpecify only). The static entry
 * points are stateless and thread-safe; a {@link Builder} or {@link UserAuthenticationBuilder} is a mutable,
 * single-use object that must not be shared between threads.
 * <p>
 * Example:
 * {@snippet :
 * String wwwAuthenticate = BearerChallenge.insufficientScope()
 *         .realm("protected-resource")
 *         .errorDescription("The request requires higher privileges than provided by the access token")
 *         .scopes(Set.of("write", "read"))
 *         .build();
 * // Bearer realm="protected-resource", error="insufficient_scope",
 * //     error_description="The request requires higher privileges than provided by the access token",
 * //     scope="read write"
 * }
 * <p>
 * The second challenge form is the RFC 9470 step-up challenge,
 * {@code Bearer realm="...", error="insufficient_user_authentication", error_description="...",
 * acr_values="...", max_age="..."}, built by {@link #insufficientUserAuthentication()}. Its
 * {@code realm}, {@code error_description} and {@code acr_values} are checked and quoted exactly as above
 * ({@code acr_values} must also not be blank), {@code max_age} must be non-negative and is written as a
 * quoted decimal, and a challenge carrying neither {@code acr_values} nor {@code max_age} is refused when
 * it is built, since it would constrain nothing. The output is a value the sibling client parser
 * ({@code StepUpChallengeParser}) accepts, and it is bounded by the same {@value #MAX_LENGTH} characters:
 * {@snippet :
 * String wwwAuthenticate = BearerChallenge.insufficientUserAuthentication()
 *         .acrValues("mfa")
 *         .maxAge(300)
 *         .build();
 * // Bearer error="insufficient_user_authentication", acr_values="mfa", max_age="300"
 * }
 *
 * @since 1.0
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6750#section-3.1">RFC 6750 §3.1</a>
 * @see <a href="https://www.rfc-editor.org/rfc/rfc9470#section-3">RFC 9470 §3</a>
 */
public final class BearerChallenge {

    /** Largest number of distinct {@code scope} tokens a challenge may carry. */
    public static final int MAX_SCOPE_TOKENS = 64;

    /** Longest challenge value produced, in characters. */
    public static final int MAX_LENGTH = 8192;

    /** The RFC 6750 error code of the challenge. */
    public static final String INSUFFICIENT_SCOPE = "insufficient_scope";

    /**
     * The RFC 9470 error code of the step-up challenge.
     *
     * @since 1.0
     */
    public static final String INSUFFICIENT_USER_AUTHENTICATION = "insufficient_user_authentication";

    private static final String SCHEME = "Bearer";
    private static final String PARAM_REALM = "realm";
    private static final String PARAM_ERROR_DESCRIPTION = "error_description";

    private static final char DELETE = 0x007F;

    private BearerChallenge() {
        // utility class - never instantiated
    }

    /**
     * Starts an {@code insufficient_scope} challenge.
     *
     * @return a new, empty builder
     */
    public static Builder insufficientScope() {
        return new Builder();
    }

    /**
     * Starts an RFC 9470 {@code insufficient_user_authentication} (step-up) challenge.
     *
     * @return a new, empty builder
     * @since 1.0
     */
    public static UserAuthenticationBuilder insufficientUserAuthentication() {
        return new UserAuthenticationBuilder();
    }

    /**
     * Collects the optional attributes of one {@code insufficient_scope} challenge. Each setter checks its
     * argument immediately; {@link #build()} checks the bounds of the whole value.
     *
     * @since 1.0
     */
    public static final class Builder {

        private @Nullable String realm;

        private @Nullable String errorDescription;

        private final SortedSet<String> scopes = new TreeSet<>();

        private Builder() {
        }

        /**
         * @param realm the protection realm, or {@code null} to omit the attribute
         * @return this builder
         * @throws IllegalArgumentException if the first {@value BearerChallenge#MAX_LENGTH} characters of
         *                                  {@code realm} hold CR, LF, NUL, another C0 control character or DEL
         */
        public Builder realm(@Nullable String realm) {
            this.realm = checkQuotable(realm, PARAM_REALM);
            return this;
        }

        /**
         * @param errorDescription the human-readable {@code error_description}, or {@code null} to omit the
         *                         attribute
         * @return this builder
         * @throws IllegalArgumentException if the first {@value BearerChallenge#MAX_LENGTH} characters of
         *                                  {@code errorDescription} hold CR, LF, NUL, another C0 control
         *                                  character or DEL
         */
        public Builder errorDescription(@Nullable String errorDescription) {
            this.errorDescription = checkQuotable(errorDescription, PARAM_ERROR_DESCRIPTION);
            return this;
        }

        /**
         * Adds one required scope.
         *
         * @param scope the scope name
         * @return this builder
         * @throws IllegalArgumentException if {@code scope} is not an RFC 6749 §3.3 {@code scope-token}
         */
        public Builder scope(String scope) {
            Objects.requireNonNull(scope, "scope");
            if (!isScopeToken(scope)) {
                throw new IllegalArgumentException(
                        "Scope name is not an RFC 6749 section 3.3 scope-token (length " + scope.length() + ")");
            }
            // One distinct scope past the bound is enough for build() to refuse; holding more would only
            // let a hostile caller grow the set without limit before the refusal.
            if (scopes.size() <= MAX_SCOPE_TOKENS) {
                scopes.add(scope);
            }
            return this;
        }

        /**
         * Adds every given required scope.
         *
         * @param requiredScopes the scope names
         * @return this builder
         * @throws IllegalArgumentException if any name is not an RFC 6749 §3.3 {@code scope-token}
         */
        public Builder scopes(Collection<String> requiredScopes) {
            Objects.requireNonNull(requiredScopes, "requiredScopes");
            for (String scope : requiredScopes) {
                scope(scope);
            }
            return this;
        }

        /**
         * Builds the {@code WWW-Authenticate} field value.
         *
         * @return the challenge value, never {@code null}
         * @throws IllegalArgumentException if more than {@value BearerChallenge#MAX_SCOPE_TOKENS} distinct
         *                                  scopes were added or the value would be longer than
         *                                  {@value BearerChallenge#MAX_LENGTH} characters
         */
        public String build() {
            if (scopes.size() > MAX_SCOPE_TOKENS) {
                throw new IllegalArgumentException("A challenge carries at most " + MAX_SCOPE_TOKENS
                        + " scope tokens, got more than " + MAX_SCOPE_TOKENS);
            }
            // The quoted values are only ever longer once written, so a value longer than the bound on its
            // own - the realm, the error_description or the space-joined scope text - is refused before it
            // is copied.
            if (length(realm) > MAX_LENGTH || length(errorDescription) > MAX_LENGTH
                    || scopeTextLength() > MAX_LENGTH) {
                throw new IllegalArgumentException("A challenge is at most " + MAX_LENGTH
                        + " characters long, got more than " + MAX_LENGTH);
            }
            StringBuilder value = new StringBuilder(SCHEME).append(' ');
            if (realm != null) {
                appendQuoted(value, PARAM_REALM, realm).append(", ");
            }
            appendQuoted(value, "error", INSUFFICIENT_SCOPE);
            if (errorDescription != null) {
                appendQuoted(value.append(", "), PARAM_ERROR_DESCRIPTION, errorDescription);
            }
            if (!scopes.isEmpty()) {
                appendQuoted(value.append(", "), "scope", String.join(" ", scopes));
            }
            if (value.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("A challenge is at most " + MAX_LENGTH
                        + " characters long, got " + value.length());
            }
            return value.toString();
        }

        /**
         * Package-private so a test can observe the retention bound of {@link #scope(String)}.
         *
         * @return the number of distinct scopes this builder retains, at most
         *         {@value BearerChallenge#MAX_SCOPE_TOKENS}{@code + 1}
         */
        int retainedScopeCount() {
            return scopes.size();
        }

        /**
         * @return the length of the space-joined scope text, computed without building it; a {@code long} so
         *         that the sum of up to {@value BearerChallenge#MAX_SCOPE_TOKENS} very long names cannot
         *         overflow
         */
        private long scopeTextLength() {
            if (scopes.isEmpty()) {
                return 0;
            }
            long total = scopes.size() - 1L;
            for (String scope : scopes) {
                total += scope.length();
            }
            return total;
        }

        /**
         * @return whether {@code token} is non-empty and every character is in {@code %x21 / %x23-5B / %x5D-7E}
         */
        private static boolean isScopeToken(String token) {
            if (token.isEmpty()) {
                return false;
            }
            for (int i = 0; i < token.length(); i++) {
                char c = token.charAt(i);
                boolean allowed = c == 0x21 || (c >= 0x23 && c <= 0x5B) || (c >= 0x5D && c <= 0x7E);
                if (!allowed) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Collects the attributes of one RFC 9470 {@code insufficient_user_authentication} challenge. Each
     * setter checks its argument immediately; {@link #build()} checks the whole value.
     * <p>
     * The value has the form
     * {@code Bearer realm="...", error="insufficient_user_authentication", error_description="...",
     * acr_values="...", max_age="..."}: the attributes always appear in this order, {@code realm},
     * {@code error_description}, {@code acr_values} and {@code max_age} only when set, and at least one of
     * {@code acr_values} and {@code max_age} must be set. Every value is written as an RFC 9110 §5.6.4
     * quoted string, {@code max_age} as a quoted non-negative decimal, as the RFC 9470 §3 example shows.
     *
     * @since 1.0
     */
    public static final class UserAuthenticationBuilder {

        private @Nullable String realm;

        private @Nullable String errorDescription;

        private @Nullable String acrValues;

        private @Nullable Integer maxAge;

        private UserAuthenticationBuilder() {
        }

        /**
         * @param realm the protection realm, or {@code null} to omit the attribute
         * @return this builder
         * @throws IllegalArgumentException if the first {@value BearerChallenge#MAX_LENGTH} characters of
         *                                  {@code realm} hold CR, LF, NUL, another C0 control character or DEL
         */
        public UserAuthenticationBuilder realm(@Nullable String realm) {
            this.realm = checkQuotable(realm, PARAM_REALM);
            return this;
        }

        /**
         * @param errorDescription the human-readable {@code error_description}, or {@code null} to omit the
         *                         attribute
         * @return this builder
         * @throws IllegalArgumentException if the first {@value BearerChallenge#MAX_LENGTH} characters of
         *                                  {@code errorDescription} hold CR, LF, NUL, another C0 control
         *                                  character or DEL
         */
        public UserAuthenticationBuilder errorDescription(@Nullable String errorDescription) {
            this.errorDescription = checkQuotable(errorDescription, PARAM_ERROR_DESCRIPTION);
            return this;
        }

        /**
         * @param acrValues the space-separated authentication context class values the resource server
         *                  requires
         * @return this builder
         * @throws NullPointerException     if {@code acrValues} is {@code null}
         * @throws IllegalArgumentException if {@code acrValues} is blank, or its first
         *                                  {@value BearerChallenge#MAX_LENGTH} characters hold CR, LF, NUL,
         *                                  another C0 control character or DEL
         */
        public UserAuthenticationBuilder acrValues(String acrValues) {
            Objects.requireNonNull(acrValues, "acrValues");
            if (acrValues.isBlank()) {
                throw new IllegalArgumentException("The acr_values value is blank");
            }
            this.acrValues = checkQuotable(acrValues, "acr_values");
            return this;
        }

        /**
         * @param maxAge the largest acceptable time since the end-user authenticated, in seconds
         * @return this builder
         * @throws IllegalArgumentException if {@code maxAge} is negative
         */
        public UserAuthenticationBuilder maxAge(int maxAge) {
            if (maxAge < 0) {
                throw new IllegalArgumentException("The max_age value is negative: " + maxAge);
            }
            this.maxAge = maxAge;
            return this;
        }

        /**
         * Builds the {@code WWW-Authenticate} field value.
         *
         * @return the challenge value, never {@code null}
         * @throws IllegalStateException    if neither {@code acr_values} nor {@code max_age} was set: such a
         *                                  challenge constrains nothing
         * @throws IllegalArgumentException if the value would be longer than
         *                                  {@value BearerChallenge#MAX_LENGTH} characters
         */
        public String build() {
            if (acrValues == null && maxAge == null) {
                throw new IllegalStateException(
                        "An insufficient_user_authentication challenge carries acr_values, max_age or both");
            }
            // The quoted values are only ever longer once written, so a value longer than the bound on its
            // own is refused before it is copied.
            if (length(realm) > MAX_LENGTH || length(errorDescription) > MAX_LENGTH
                    || length(acrValues) > MAX_LENGTH) {
                throw new IllegalArgumentException("A challenge is at most " + MAX_LENGTH
                        + " characters long, got more than " + MAX_LENGTH);
            }
            StringBuilder value = new StringBuilder(SCHEME).append(' ');
            if (realm != null) {
                appendQuoted(value, PARAM_REALM, realm).append(", ");
            }
            appendQuoted(value, "error", INSUFFICIENT_USER_AUTHENTICATION);
            if (errorDescription != null) {
                appendQuoted(value.append(", "), PARAM_ERROR_DESCRIPTION, errorDescription);
            }
            if (acrValues != null) {
                appendQuoted(value.append(", "), "acr_values", acrValues);
            }
            if (maxAge != null) {
                appendQuoted(value.append(", "), "max_age", maxAge.toString());
            }
            if (value.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("A challenge is at most " + MAX_LENGTH
                        + " characters long, got " + value.length());
            }
            return value.toString();
        }
    }

    private static int length(@Nullable String value) {
        return value == null ? 0 : value.length();
    }

    /**
     * Checks the characters of a quoted value. Only the first {@value #MAX_LENGTH} characters are scanned:
     * a longer value is refused by the builder's {@code build()} whatever it holds.
     */
    private static @Nullable String checkQuotable(@Nullable String value, String attribute) {
        if (value == null) {
            return null;
        }
        int scanned = Math.min(value.length(), MAX_LENGTH);
        for (int i = 0; i < scanned; i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == DELETE) {
                throw new IllegalArgumentException(
                        "The " + attribute + " value holds a control character at index " + i);
            }
        }
        return value;
    }

    private static StringBuilder appendQuoted(StringBuilder target, String name, String value) {
        target.append(name).append("=\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                target.append('\\');
            }
            target.append(c);
        }
        return target.append('"');
    }
}
