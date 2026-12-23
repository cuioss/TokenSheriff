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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.session.SessionRecord;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Builds the session record of a login from the claims of its validated ID token ({@code BFF-1}).
 * <p>
 * The claims are read in their JSON types, as {@code TokenValidator.getRawClaims} hands them out: {@code iss}
 * and {@code sub} are required strings; {@code sid} and {@code acr} are strings; {@code amr} is an array of
 * strings, or a single string; {@code auth_time} is a number of seconds since the epoch. A claim in another
 * JSON type is not converted: the login fails, with a message that names the claim and never its value. The
 * groups are the ones the validated token reports, so a claim mapper configured for the issuer applies to
 * them as it does everywhere else.
 *
 * @since 1.0
 */
@UtilityClass
class LoginRecords {

    private static final String ISS = "iss";
    private static final String SUB = "sub";
    private static final String SID = "sid";
    private static final String ACR = "acr";
    private static final String AMR = "amr";
    private static final String AUTH_TIME = "auth_time";

    /**
     * @param claims the claims of a validated ID token, in their JSON types
     * @param groups the groups the validated token reports
     * @return the record of the session the login opens
     * @throws IllegalStateException if {@code iss} or {@code sub} is missing, or a claim has another JSON type
     *                               than the one listed in the class comment
     */
    static SessionRecord from(Map<String, Object> claims, Collection<String> groups) {
        return SessionRecord.builder()
                .iss(required(claims, ISS))
                .sub(required(claims, SUB))
                .sid(string(claims, SID))
                .acr(string(claims, ACR))
                .amr(strings(claims, AMR))
                .authTime(instant(claims, AUTH_TIME))
                .groups(List.copyOf(groups))
                .build();
    }

    private static String required(Map<String, Object> claims, String name) {
        String value = string(claims, name);
        if (value == null) {
            throw new IllegalStateException("ID token carries no '" + name + "' claim");
        }
        return value;
    }

    private static @Nullable String string(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw unreadable(name, "a non-empty string");
    }

    private static List<String> strings(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value == null) {
            return List.of();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        if (value instanceof List<?> elements && elements.stream().allMatch(String.class::isInstance)) {
            return elements.stream().map(String.class::cast).toList();
        }
        throw unreadable(name, "a string or an array of strings");
    }

    private static @Nullable Instant instant(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Number seconds) {
            try {
                return Instant.ofEpochSecond(seconds.longValue());
            } catch (DateTimeException _) {
                throw unreadable(name, "a time an Instant can hold");
            }
        }
        throw unreadable(name, "a number of seconds");
    }

    private static IllegalStateException unreadable(String name, String expected) {
        return new IllegalStateException("ID token carries a '" + name + "' claim that is not " + expected);
    }
}
