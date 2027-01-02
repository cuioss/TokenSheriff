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

import com.dslplatform.json.JsonReader;
import com.dslplatform.json.JsonWriter;
import com.dslplatform.json.StringConverter;

/**
 * DSL-JSON field converter for {@code use} of a JWK (RFC 7517 section 4.2), which has to be a string.
 * <p>
 * A value of another type is read as the empty text, which names no use this library knows. So the one key
 * is not used, and the other keys of the set are read. {@code null} counts as an absent member.
 *
 * @since 1.0
 */
public final class JwkUseConverter {

    /** Reads the member. */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonReader.ReadObject<String> JSON_READER = reader -> {
        if (reader.wasNull()) {
            return null;
        }
        if (reader.last() == '"') {
            return reader.readString();
        }
        JsonValueReader.readOver(reader);
        return "";
    };

    /** Writes the member. */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonWriter.WriteObject<String> JSON_WRITER = (writer, value) ->
            StringConverter.serializeNullable(value, writer);

    private JwkUseConverter() {
        // converter holder, never instantiated
    }
}
