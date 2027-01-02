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

import java.util.List;

/**
 * DSL-JSON field converter for {@code key_ops} of a JWK (RFC 7517 section 4.3), which has to be an array of
 * strings.
 * <p>
 * An element that is no string is left out, and a value that is no array is read as the empty list, which
 * permits no operation. So the one key is not used, and the other keys of the set are read. {@code null}
 * counts as an absent member.
 *
 * @since 1.0
 */
public final class JwkKeyOpsConverter {

    /** Reads the member. */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonReader.ReadObject<List<String>> JSON_READER = reader -> {
        if (reader.wasNull()) {
            return null;
        }
        return List.copyOf(JsonValueReader.readStrings(reader));
    };

    /** Writes the member. */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonWriter.WriteObject<List<String>> JSON_WRITER = (writer, value) -> {
        if (value == null) {
            writer.writeNull();
        } else {
            StringConverter.serialize(value, writer);
        }
    };

    private JwkKeyOpsConverter() {
        // converter holder, never instantiated
    }
}
