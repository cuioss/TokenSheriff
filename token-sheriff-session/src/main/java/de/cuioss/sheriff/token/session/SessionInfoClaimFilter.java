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
package de.cuioss.sheriff.token.session;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The operator's claim allowlist of the session-info view ({@code SESSION-10}; ADR-0033 Q11): the cap on
 * every claim the view discloses to the browser.
 * <p>
 * <strong>Closed by default.</strong> A claim outside the allowlist never leaves the view, whether the
 * validated ID token carries it or a {@link SessionInfoContributor} supplies it. An empty allowlist discloses
 * no claim at all. The operator is the only party that widens disclosure; the browser client and the
 * application's contributors cannot.
 * <p>
 * <strong>Validated at construction.</strong> The default view — the claims returned when a request names
 * none — must be a subset of the allowlist. A default view that names a claim outside it is a configuration
 * error and is refused, never silently narrowed, so a start-up that hands this class its configuration fails
 * on it. A blank claim name is refused in either list.
 * <p>
 * Instances are immutable and thread-safe.
 *
 * @param allowedClaims the operator's allowlist, in the order it was given, never {@code null}; empty
 *                      discloses nothing. The accessor returns it unmodifiable
 * @param defaultView   the claims disclosed when a request names none, in the order they were given, never
 *                      {@code null}; a duplicate is kept once. The accessor returns it unmodifiable, a subset
 *                      of {@code allowedClaims}
 * @since 1.0
 */
public record SessionInfoClaimFilter(Set<String> allowedClaims, List<String> defaultView) {

    private static final String ALLOWED_CLAIMS_REQUIRED = "allowedClaims must not be null";
    private static final String DEFAULT_VIEW_REQUIRED = "defaultView must not be null";

    /**
     * @throws NullPointerException     if an argument or an element is {@code null}
     * @throws IllegalArgumentException if a claim name is blank, or if {@code defaultView} names a claim
     *                                  that is not in {@code allowedClaims}; the message names the claim
     */
    public SessionInfoClaimFilter {
        Objects.requireNonNull(allowedClaims, ALLOWED_CLAIMS_REQUIRED);
        Objects.requireNonNull(defaultView, DEFAULT_VIEW_REQUIRED);
        Set<String> allowed = new LinkedHashSet<>();
        for (String claim : allowedClaims) {
            allowed.add(requireName(claim, "allowedClaims"));
        }
        Set<String> view = new LinkedHashSet<>();
        for (String claim : defaultView) {
            if (!allowed.contains(requireName(claim, "defaultView"))) {
                throw new IllegalArgumentException(
                        "defaultView names the claim '" + claim + "', which is not in allowedClaims");
            }
            view.add(claim);
        }
        allowedClaims = Collections.unmodifiableSet(allowed);
        defaultView = List.copyOf(view);
    }

    /**
     * Creates a filter from any two collections, with the rules of the canonical constructor.
     *
     * @param allowedClaims the operator's allowlist, never {@code null}; empty discloses nothing
     * @param defaultView   the claims disclosed when a request names none, in this order, never
     *                      {@code null}; a duplicate is kept once
     * @throws NullPointerException     if an argument or an element is {@code null}
     * @throws IllegalArgumentException if a claim name is blank, or if {@code defaultView} names a claim
     *                                  that is not in {@code allowedClaims}; the message names the claim
     */
    public SessionInfoClaimFilter(Collection<String> allowedClaims, Collection<String> defaultView) {
        this(new LinkedHashSet<>(Objects.requireNonNull(allowedClaims, ALLOWED_CLAIMS_REQUIRED)),
                new ArrayList<>(Objects.requireNonNull(defaultView, DEFAULT_VIEW_REQUIRED)));
    }

    /**
     * @param claim the claim name to test, never {@code null}
     * @return {@code true} if the operator allows the claim to be disclosed
     */
    public boolean isAllowed(String claim) {
        return allowedClaims.contains(Objects.requireNonNull(claim, "claim must not be null"));
    }

    /**
     * Reduces a claim map to the selected claims the operator allows, in the order of the selection. A
     * selected claim that is not allowed, or that {@code source} does not hold, is left out.
     *
     * @param source    the candidate claims, never {@code null}
     * @param selection the claim names selected for this answer, never {@code null}
     * @return the disclosed claims in selection order; unmodifiable
     */
    public Map<String, Object> filter(Map<String, ?> source, Collection<String> selection) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(selection, "selection must not be null");
        Map<String, Object> disclosed = new LinkedHashMap<>();
        for (String claim : selection) {
            Object value = allowedClaims.contains(claim) ? source.get(claim) : null;
            if (value != null) {
                disclosed.put(claim, value);
            }
        }
        return Collections.unmodifiableMap(disclosed);
    }

    private static String requireName(String claim, String list) {
        Objects.requireNonNull(claim, list + " must not hold null");
        if (claim.isBlank()) {
            throw new IllegalArgumentException(list + " must not hold a blank claim name");
        }
        return claim;
    }

    /**
     * @return the number of allowed claims and of default-view claims; the names are configuration, not
     *         identity, but are left out all the same
     */
    @Override
    public String toString() {
        return "SessionInfoClaimFilter[allowedClaims=" + allowedClaims.size() + ", defaultView="
                + defaultView.size() + "]";
    }
}
