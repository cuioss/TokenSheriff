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
package de.cuioss.sheriff.token.client.token;

import com.dslplatform.json.CompiledJson;
import com.dslplatform.json.JsonAttribute;
import com.dslplatform.json.JsonReader;
import com.dslplatform.json.JsonWriter;

import java.io.IOException;
import java.util.Optional;

/**
 * The normalized OpenID Connect userinfo response (OIDC Core §5.3.2).
 * <p>
 * Produced by {@link UserInfoClient} from a successful userinfo request. The {@code sub} claim is the
 * identity-critical field: it MUST be bound back to the validated ID token's {@code sub} by
 * {@link SubBindingValidator} before any claim here is trusted — an unsigned userinfo document is
 * transport-authenticated only, so its identity is never taken on its own.
 * <p>
 * Parsing uses DSL-JSON's compile-time {@code @CompiledJson} mapping. Fields are {@code public}
 * because DSL-JSON class-based deserialization requires it; after deserialization the object is
 * treated as read-only and callers should use the accessor methods.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#UserInfoResponse">OIDC Core §5.3.2</a>
 */
@CompiledJson
@SuppressWarnings("java:S1104") // Public fields required by DSL-JSON @CompiledJson for class-based deserialization
public class UserInfoResponse {

    /**
     * The subject identifier — the identity-critical claim bound back to the ID token {@code sub}.
     * <p>
     * Read by {@link StrictSubjectConverter}: a {@code sub} that is not a JSON string (a number,
     * boolean, object or array) refuses the whole response instead of being read as a subject.
     */
    @JsonAttribute(converter = StrictSubjectConverter.class)
    public String sub;

    /** The end-user's display name, if released. */
    public String name;

    /** The end-user's email address, if released. */
    public String email;

    /**
     * Whether the provider states the email address as verified.
     * <p>
     * Read by {@link LooseBooleanConverter}: the JSON boolean {@code true} and the JSON string
     * {@code "true"} read as {@code true}. Everything else reads as {@code false}, like an absent
     * claim: {@code false}, {@code "false"}, {@code null}, a number, any other string, an object and an
     * array. No value of this claim refuses the response.
     */
    @JsonAttribute(name = "email_verified", converter = LooseBooleanConverter.class)
    public boolean emailVerified;

    /**
     * @return the subject identifier, or {@link Optional#empty()} if absent
     */
    public Optional<String> getSub() {
        return Optional.ofNullable(sub);
    }

    /**
     * @return the display name, or {@link Optional#empty()} if absent
     */
    public Optional<String> getName() {
        return Optional.ofNullable(name);
    }

    /**
     * @return the email address, or {@link Optional#empty()} if absent
     */
    public Optional<String> getEmail() {
        return Optional.ofNullable(email);
    }

    /**
     * @return {@code true} when the provider sent {@code email_verified} as the JSON boolean
     *         {@code true} or as the JSON string {@code "true"}; {@code false} for every other value
     *         and for a response without the claim, so "not verified" and "not stated" read the same
     */
    public boolean isEmailVerified() {
        return emailVerified;
    }

    /**
     * DSL-JSON converter for {@link #sub} that accepts only a JSON string or an explicit JSON
     * {@code null} (read as an absent {@code sub}, which the caller refuses separately). Any other
     * JSON type fails the parse with {@value #NON_STRING_SUB_MESSAGE}, so the userinfo binding only
     * ever compares a subject the provider sent as a string (RFC 7519 §4.1.2, OIDC Core §5.1).
     * <p>
     * It is {@code public} only because the DSL-JSON annotation processor requires a converter and
     * its {@code JSON_READER} / {@code JSON_WRITER} fields to be; it is not meant for direct use.
     */
    public static final class StrictSubjectConverter {

        /** The refusal reported when the userinfo {@code sub} is not a JSON string. */
        public static final String NON_STRING_SUB_MESSAGE = "userinfo 'sub' is not a JSON string";

        /** Reads a JSON string or {@code null}; refuses every other JSON type. */
        public static final JsonReader.ReadObject<String> JSON_READER = reader -> {
            if (reader.wasNull()) {
                return null;
            }
            if (reader.last() != '"') {
                throw reader.newParseError(NON_STRING_SUB_MESSAGE);
            }
            return reader.readString();
        };

        /** Writes the subject as a JSON string, or {@code null} when absent. */
        public static final JsonWriter.WriteObject<String> JSON_WRITER = (writer, value) -> {
            if (value == null) {
                writer.writeNull();
            } else {
                writer.writeString(value);
            }
        };

        private StrictSubjectConverter() {
        }
    }

    /**
     * DSL-JSON converter for {@link #emailVerified}. Some providers send the claim as a string, and a
     * claim that names no identity is no reason to refuse the response, so the value is read whatever
     * its JSON type is: the boolean {@code true} and the string {@code "true"} are {@code true},
     * everything else is {@code false}.
     * <p>
     * A value that is not {@code true} is passed over and not converted: a number is never turned into a
     * Java number, on the top level or inside an array or object, so a number the library would refuse to
     * convert (more digits than its limit) is no reason to refuse the document either. The value is
     * consumed to its end and no further, so the member after it, or the end of the document, is read
     * as usual.
     * <p>
     * An array or object is passed over with one call per level. {@code UserInfoClient} hands the
     * converter only a document that {@code ProviderAnswerLimits.requireWellFormed} has accepted, which is
     * well-formed JSON nested no deeper than the limit of the parser configuration: that limit bounds the
     * recursion. A value that is not well-formed ends in an {@link IOException} of the reader, as every
     * other unreadable document does.
     * <p>
     * It is {@code public} only because the DSL-JSON annotation processor requires a converter and
     * its {@code JSON_READER} / {@code JSON_WRITER} fields to be; it is not meant for direct use.
     */
    public static final class LooseBooleanConverter {

        private static final String TRUE = "true";

        /**
         * Reads a JSON value of any type without converting a number; only {@code true} and
         * {@code "true"} are {@code true}.
         */
        public static final JsonReader.ReadObject<Boolean> JSON_READER = LooseBooleanConverter::looseValue;

        /** Writes the value as a JSON boolean. */
        public static final JsonWriter.WriteObject<Boolean> JSON_WRITER =
                (writer, value) -> writer.writeAscii(Boolean.toString(Boolean.TRUE.equals(value)));

        private LooseBooleanConverter() {
        }

        /**
         * The reader stands on the first byte of the value and is left so that its next
         * {@link JsonReader#getNextToken()} gives the token after the value, which is what the generated
         * code calls after a converter.
         */
        private static Boolean looseValue(JsonReader<?> reader) throws IOException {
            if (reader.last() == '"') {
                return TRUE.equals(reader.readString());
            }
            if (reader.last() == 't') {
                return reader.wasTrue();
            }
            skipValue(reader);
            return Boolean.FALSE;
        }

        /**
         * Passes over one value of any type. The reader is left so that its next
         * {@link JsonReader#getNextToken()} gives the token after the value.
         */
        private static void skipValue(JsonReader<?> reader) throws IOException {
            switch (reader.last()) {
                case '"' -> reader.readString();
                case '{' -> skipObject(reader);
                case '[' -> skipArray(reader);
                case 't' -> reader.wasTrue();
                case 'f' -> reader.wasFalse();
                case 'n' -> reader.wasNull();
                // A number. scanNumber() looks for its end, converts nothing and applies no digit limit. It
                // stops in front of the byte after the number, which the next getNextToken() then reads.
                default -> reader.scanNumber();
            }
        }

        private static void skipArray(JsonReader<?> reader) throws IOException {
            if (reader.getNextToken() == ']') {
                return;
            }
            skipValue(reader);
            while (reader.getNextToken() == ',') {
                reader.getNextToken();
                skipValue(reader);
            }
            reader.checkArrayEnd();
        }

        private static void skipObject(JsonReader<?> reader) throws IOException {
            if (reader.getNextToken() == '}') {
                return;
            }
            skipMember(reader);
            while (reader.getNextToken() == ',') {
                reader.getNextToken();
                skipMember(reader);
            }
            reader.checkObjectEnd();
        }

        private static void skipMember(JsonReader<?> reader) throws IOException {
            reader.readString();
            reader.semicolon();
            reader.getNextToken();
            skipValue(reader);
        }
    }
}
