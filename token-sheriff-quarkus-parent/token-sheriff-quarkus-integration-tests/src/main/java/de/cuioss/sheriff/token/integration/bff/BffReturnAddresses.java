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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.bff.quarkus.ReturnAddressPolicy;
import jakarta.enterprise.context.ApplicationScoped;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * The application's {@link ReturnAddressPolicy}: after a login or a step-up the browser is sent to a path
 * of the application's own area only, and to its start page for everything else.
 * <p>
 * A bean of this type replaces the extension's default, so the whole rule is here: an address the policy
 * returns is used unchanged as the target of a redirect.
 *
 * @since 1.0
 */
// tag::return-address-policy[]
@ApplicationScoped
public class BffReturnAddresses implements ReturnAddressPolicy {

    /** Where the browser goes when the requested address is not allowed. */
    static final String START_PAGE = "/bff-app/me";

    private static final String OWN_AREA = "/bff-app/";
    private static final int MAX_LENGTH = 512;

    /**
     * What a browser resolves to a path outside the area it starts with: a dot segment, plain or
     * percent-encoded, and an encoded separator.
     */
    private static final List<String> LEAVES_THE_AREA = List.of("/.", "%2e", "%2f", "%5c");

    @Override
    public String allowed(@Nullable String requested) {
        if (requested == null || requested.length() > MAX_LENGTH || !requested.startsWith(OWN_AREA)
                || requested.indexOf('\\') >= 0 || !requested.chars().allMatch(c -> c > 0x20 && c < 0x7f)
                || leavesTheArea(requested)) {
            return START_PAGE;
        }
        return requested;
    }

    private static boolean leavesTheArea(String requested) {
        // Only the path can leave the area: a query is not resolved.
        int query = requested.indexOf('?');
        String path = (query < 0 ? requested : requested.substring(0, query)).toLowerCase(Locale.ROOT);
        return LEAVES_THE_AREA.stream().anyMatch(path::contains);
    }
}
// end::return-address-policy[]
