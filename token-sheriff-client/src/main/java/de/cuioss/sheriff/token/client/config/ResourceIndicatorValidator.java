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
package de.cuioss.sheriff.token.client.config;

import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Decides whether a value is an acceptable RFC 8707 resource indicator, and whether a list of them is
 * an acceptable {@code resource} parameter set.
 * <p>
 * RFC 8707 §2 requires each {@code resource} value to be an absolute URI without a fragment. This
 * class is the single rule the client engine applies to the configured
 * {@link ClientConfiguration#getResources() resources}, the per-call authorization-request options and
 * the per-call refresh resources. The resource-bearing transport methods
 * ({@code TokenEndpointClient.requestToken} and {@code ParClient.pushAuthorizationRequest}) send the
 * list they are given and do not validate it. A value is accepted when it
 * <ul>
 *   <li>is not {@code null} and not blank;</li>
 *   <li>consists of printable ASCII only, without whitespace or control characters — checked before
 *       the value is parsed, so a {@code CR}, {@code LF} or {@code NUL} never reaches the parser;</li>
 *   <li>parses as an absolute URI whose authority names a host — the host rule of
 *       {@link EndpointSchemePolicy}, which also accepts a name that is not a valid server host name,
 *       such as {@code my_service};</li>
 *   <li>has no port other than a numeric one;</li>
 *   <li>carries no user-info, since the value is placed in the front-channel authorization URL;</li>
 *   <li>carries no fragment; and</li>
 *   <li>uses the {@code https} scheme, or {@code http} only when insecure http is allowed. The scheme
 *       rule is the one {@link EndpointSchemePolicy} enforces for front-channel endpoints, applied by
 *       calling it rather than by a second copy of it.</li>
 * </ul>
 * A query is accepted. A list is accepted when every entry is accepted, it holds at most
 * {@link #MAX_RESOURCES} entries and no entry repeats an earlier one exactly.
 * <p>
 * {@link #structuralRefusal(String)} applies every rule except the insecure-http opt-in and accepts
 * both {@code http} and {@code https}: it serves per-call options, which are built without knowing the
 * configuration they are later used with and are re-checked against it through
 * {@link #refusal(String, boolean)} before any request is built.
 * <p>
 * A refusal of one value is one of the fixed texts declared here, and a list refusal caused by one
 * entry adds its zero-based index; a list over the bound is refused with the bound and the entry count.
 * No refusal echoes a value or carries a cause whose message could. The class is stateless and safe for concurrent use.
 *
 * @see <a href="https://www.rfc-editor.org/rfc/rfc8707#section-2">RFC 8707 §2</a>
 * @since 1.0
 * @author Oliver Wolff
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ResourceIndicatorValidator {

    /** The largest number of resource indicators a single request may carry. */
    public static final int MAX_RESOURCES = 16;

    /** Refusal text for a {@code null} value. */
    static final String NULL_RESOURCE = "a resource indicator must not be null";

    /** Refusal text for a blank value. */
    static final String BLANK_RESOURCE = "a resource indicator must not be blank";

    /** Refusal text for a value holding a whitespace, control or non-ASCII character. */
    static final String ILLEGAL_CHARACTER =
            "a resource indicator must consist of printable ASCII without whitespace or control characters";

    /** Refusal text for a value that does not parse as a URI. */
    static final String UNPARSABLE = "a resource indicator must be a valid absolute URI";

    /** Refusal text for a relative URI or a URI without a host. */
    static final String NOT_ABSOLUTE_WITH_HOST = "a resource indicator must be an absolute URI with a host";

    /** Refusal text for a URI carrying user-info. */
    static final String USER_INFO = "a resource indicator must not carry user-info";

    /** Refusal text for a URI carrying a fragment. */
    static final String FRAGMENT = "a resource indicator must not carry a fragment";

    /** Refusal text for a scheme other than {@code http} or {@code https}. */
    static final String NOT_HTTP_SCHEME = "a resource indicator must use the https or http scheme";

    /** Refusal text for an {@code http} value when insecure http is not allowed. */
    static final String INSECURE_SCHEME =
            "a resource indicator must be a TLS (https) URI unless insecure http is allowed";

    /** Refusal text for a value that repeats an earlier entry of the same list. */
    static final String DUPLICATE = "a resource indicator must not repeat an earlier entry";

    /** A bracketed IP literal or a name without a colon, optionally followed by a numeric port. */
    private static final Pattern HOST_AND_PORT = Pattern.compile("(?:\\[[^\\]]*\\]|[^:\\[\\]]+)(?::\\d*)?");

    /** The label {@link EndpointSchemePolicy} names in its refusal; the refusal itself is translated. */
    private static final String POLICY_LABEL = "resource indicator";

    /**
     * Checks whether a value is an acceptable resource indicator.
     *
     * @param resource          the value to check; may be {@code null}
     * @param allowInsecureHttp whether an {@code http} value is tolerated for a local test setup
     * @return empty when the value is accepted, otherwise the fixed refusal text; the text never
     *         contains the value
     */
    public static Optional<String> refusal(@Nullable String resource, boolean allowInsecureHttp) {
        Optional<String> structural = structuralRefusal(resource);
        if (structural.isPresent()) {
            return structural;
        }
        try {
            EndpointSchemePolicy.requireTls(Objects.requireNonNull(resource), POLICY_LABEL, allowInsecureHttp);
        } catch (ClientProtocolException e) {
            // The structural check already established an http(s) URI with a host, so the only
            // refusal left is an http value without the opt-in. The policy's message is not reused.
            return Optional.of(INSECURE_SCHEME);
        }
        return Optional.empty();
    }

    /**
     * Checks every rule of {@link #refusal(String, boolean)} except the insecure-http opt-in: both
     * {@code http} and {@code https} are accepted.
     *
     * @param resource the value to check; may be {@code null}
     * @return empty when the value is structurally accepted, otherwise the fixed refusal text; the text
     *         never contains the value
     */
    public static Optional<String> structuralRefusal(@Nullable String resource) {
        if (resource == null) {
            return Optional.of(NULL_RESOURCE);
        }
        if (resource.isBlank()) {
            return Optional.of(BLANK_RESOURCE);
        }
        if (!resource.chars().allMatch(ResourceIndicatorValidator::isPrintableAsciiWithoutSpace)) {
            return Optional.of(ILLEGAL_CHARACTER);
        }
        final URI uri;
        try {
            uri = new URI(resource);
        } catch (URISyntaxException e) {
            // Neither the exception nor its reason or index is propagated: the message repeats the
            // input verbatim, and the reason and index locate content inside it.
            return Optional.of(UNPARSABLE);
        }
        // Read from the raw authority, not URI.getHost(): that returns null for a host name holding an
        // underscore, which is common for container service names.
        String authority = uri.getRawAuthority();
        if (!uri.isAbsolute() || !EndpointSchemePolicy.hasHost(authority)) {
            return Optional.of(NOT_ABSOLUTE_WITH_HOST);
        }
        if (Objects.requireNonNull(authority).indexOf('@') >= 0) {
            return Optional.of(USER_INFO);
        }
        // The parser accepts a malformed port by reading the whole authority as a registry name.
        if (!HOST_AND_PORT.matcher(authority).matches()) {
            return Optional.of(UNPARSABLE);
        }
        if (uri.getRawFragment() != null) {
            return Optional.of(FRAGMENT);
        }
        String scheme = uri.getScheme();
        if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            return Optional.of(NOT_HTTP_SCHEME);
        }
        return Optional.empty();
    }

    /**
     * Validates a resource list against {@link #refusal(String, boolean)}, the list bound and the
     * no-duplicate rule.
     *
     * @param resources         the list to validate, in request order; must not be {@code null}
     * @param allowInsecureHttp whether an {@code http} value is tolerated for a local test setup
     * @return an immutable copy of the list, in the given order
     * @throws NullPointerException     if {@code resources} is {@code null}
     * @throws IllegalArgumentException if the list holds more than {@link #MAX_RESOURCES} entries, an
     *                                  entry is refused or repeats an earlier one; the message never
     *                                  holds an entry, and names the entry index when one entry is at fault
     */
    public static List<String> validateResources(List<String> resources, boolean allowInsecureHttp) {
        return validate(resources, resource -> refusal(resource, allowInsecureHttp));
    }

    /**
     * Validates a resource list against {@link #structuralRefusal(String)}, the list bound and the
     * no-duplicate rule, accepting both {@code http} and {@code https}.
     *
     * @param resources the list to validate, in request order; must not be {@code null}
     * @return an immutable copy of the list, in the given order
     * @throws NullPointerException     if {@code resources} is {@code null}
     * @throws IllegalArgumentException if the list holds more than {@link #MAX_RESOURCES} entries, an
     *                                  entry is refused or repeats an earlier one; the message never
     *                                  holds an entry, and names the entry index when one entry is at fault
     */
    public static List<String> validateStructure(List<String> resources) {
        return validate(resources, ResourceIndicatorValidator::structuralRefusal);
    }

    private static List<String> validate(List<String> resources,
            Function<@Nullable String, Optional<String>> rule) {
        Objects.requireNonNull(resources, "resources must not be null");
        if (resources.size() > MAX_RESOURCES) {
            throw new IllegalArgumentException("resources must hold at most %d entries, but held %d"
                    .formatted(MAX_RESOURCES, resources.size()));
        }
        Set<String> seen = new HashSet<>();
        int index = 0;
        for (String resource : resources) {
            Optional<String> refusal = rule.apply(resource);
            if (refusal.isEmpty() && !seen.add(resource)) {
                refusal = Optional.of(DUPLICATE);
            }
            if (refusal.isPresent()) {
                throw new IllegalArgumentException(
                        "resources entry %d is refused: %s".formatted(index, refusal.get()));
            }
            index++;
        }
        return List.copyOf(resources);
    }

    /** Whether a character is printable ASCII other than space ({@code 0x21}–{@code 0x7E}). */
    private static boolean isPrintableAsciiWithoutSpace(int character) {
        return character >= 0x21 && character <= 0x7E;
    }
}
