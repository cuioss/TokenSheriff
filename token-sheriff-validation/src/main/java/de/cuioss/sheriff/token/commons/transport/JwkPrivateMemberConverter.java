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
import com.dslplatform.json.ObjectConverter;

/**
 * DSL-JSON field converter that notices a private member of a JWK and forgets its value.
 * <p>
 * The value, of whatever JSON type, is read over and never kept: {@link JwkKey#privateMember()} says only that
 * the member was there. The converter is called for a member that is present, {@code null} included.
 *
 * @since 1.0
 */
public final class JwkPrivateMemberConverter {

    /**
     * Reads over the value and answers {@code true}. {@code JsonReader.skip()} does not serve here: it also
     * consumes the token behind the value, which the generated reader of the record expects to find.
     */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonReader.ReadObject<Boolean> JSON_READER = reader -> {
        ObjectConverter.deserializeObject(reader);
        return Boolean.TRUE;
    };

    /** Writes {@code null}: there is no value to write. */
    @SuppressWarnings("java:S2386") // DSL-JSON resolves converters through these public static fields
    public static final JsonWriter.WriteObject<Boolean> JSON_WRITER = (writer, value) -> writer.writeNull();

    private JwkPrivateMemberConverter() {
        // converter holder, never instantiated
    }
}
