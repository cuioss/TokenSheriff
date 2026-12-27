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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;

import static de.cuioss.sheriff.token.validation.TokenKindFixture.*;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry.CREATE_ACCESS_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ACCESS_TOKEN_AT_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ACCESS_TOKEN_JWT;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * States which spellings of a {@code typ} header name the same type, for the two comparisons of the token type
 * check. The refusal of another kind of token reads a value generously: the long form, another case, blanks and
 * a media type parameter all name that kind. The issuer's expected token type is compared on case and the prefix
 * {@code application/} alone, the two forms RFC 9068, section 4, names.
 */
@EnableGeneratorController
@DisplayName("Spelling of the typ header against createAccessToken and createIdToken")
class TokenKindSpellingTest {

    private static final String OTHER_TYP_REASON = "only logout+jwt, dpop+jwt, secevent+jwt, token-introspection+jwt"
            + " and, for an ID token, at+jwt are refused as another kind; any other value passes, the type of a"
            + " further kind of JWT included (limit named in row S5 of doc/validation/threat-model.adoc)";

    private final List<TokenValidator> validators = new ArrayList<>();

    @AfterEach
    void closeValidators() {
        validators.forEach(TokenValidator::close);
    }

    @ParameterizedTest(name = "typ \"{1}\" through {0}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
            CREATE_ACCESS_TOKEN|application/logout+jwt
            CREATE_ACCESS_TOKEN|Logout+JWT
            CREATE_ACCESS_TOKEN|Application/Logout+Jwt
            CREATE_ACCESS_TOKEN|application/dpop+jwt
            CREATE_ACCESS_TOKEN|DPoP+JWT
            CREATE_ACCESS_TOKEN|Application/DPoP+Jwt
            CREATE_ACCESS_TOKEN| logout+jwt\s
            CREATE_ACCESS_TOKEN|dpop+jwt;v=1
            CREATE_ACCESS_TOKEN|application/logout+jwt ; v=1
            CREATE_ACCESS_TOKEN|application/ logout+jwt
            CREATE_ACCESS_TOKEN|secevent+jwt
            CREATE_ACCESS_TOKEN|Application/SecEvent+JWT
            CREATE_ACCESS_TOKEN|token-introspection+jwt
            CREATE_ACCESS_TOKEN|application/token-introspection+jwt;v=1
            CREATE_ID_TOKEN|application/logout+jwt
            CREATE_ID_TOKEN|Logout+JWT
            CREATE_ID_TOKEN|Application/Logout+Jwt
            CREATE_ID_TOKEN|application/dpop+jwt
            CREATE_ID_TOKEN|DPoP+JWT
            CREATE_ID_TOKEN|Application/DPoP+Jwt
            CREATE_ID_TOKEN|application/at+jwt
            CREATE_ID_TOKEN|AT+JWT
            CREATE_ID_TOKEN|Application/At+Jwt
            CREATE_ID_TOKEN| at+jwt\s
            CREATE_ID_TOKEN|logout+jwt;v=1
            CREATE_ID_TOKEN|application/at+jwt ; v=1
            CREATE_ID_TOKEN|application/ dpop+jwt
            CREATE_ID_TOKEN|application/secevent+jwt
            CREATE_ID_TOKEN| SECEVENT+JWT\s
            CREATE_ID_TOKEN|Token-Introspection+JWT
            CREATE_ID_TOKEN|application/token-introspection+jwt
            """)
    @DisplayName("The long form (RFC 7515 section 4.1.9), another case, blanks and a parameter name the same foreign kind")
    void shouldRefuseForeignKindInEverySpelling(Entry entry, String typ) {
        TokenValidator validator = validator(null);
        String token = signed(ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()), typ);

        assertTypeMismatch(validator, () -> entry.call(validator, token));
    }

    @ParameterizedTest(name = "typ \"{1}\" through {0}")
    @CsvSource(delimiter = '|', textBlock = """
            CREATE_ACCESS_TOKEN|jwt
            CREATE_ACCESS_TOKEN|application/jwt
            CREATE_ACCESS_TOKEN|application/at+jwt
            CREATE_ACCESS_TOKEN|text/logout+jwt
            CREATE_ACCESS_TOKEN|logout
            CREATE_ACCESS_TOKEN|logout+jwt+x
            CREATE_ACCESS_TOKEN|logout +jwt
            CREATE_ACCESS_TOKEN|application/application/dpop+jwt
            CREATE_ACCESS_TOKEN|secevent
            CREATE_ACCESS_TOKEN|entity-statement+jwt
            CREATE_ID_TOKEN|jwt
            CREATE_ID_TOKEN|application/jwt
            CREATE_ID_TOKEN|text/at+jwt
            CREATE_ID_TOKEN|at
            CREATE_ID_TOKEN|xat+jwt
            CREATE_ID_TOKEN|application/application/logout+jwt
            CREATE_ID_TOKEN|text/token-introspection+jwt
            CREATE_ID_TOKEN|oauth-authz-req+jwt
            """)
    @DisplayName("A typ that names none of the foreign kinds is accepted")
    void shouldAcceptOtherTyp(Entry entry, String typ) {
        TokenValidator validator = validator(null);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(ACCESS_TOKEN_JWT.claims(subject), typ);

        TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token), OTHER_TYP_REASON);

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "a provider's own typ through {0}")
    @EnumSource(Entry.class)
    @DisplayName("A provider's own typ is accepted")
    void shouldAcceptProviderTyp(Entry entry) {
        TokenValidator validator = validator(null);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(ACCESS_TOKEN_JWT.claims(subject), "x-" + Generators.letterStrings(4, 12).next());

        TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token),
                "a provider's own typ names none of the foreign kinds");

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "expected \"{0}\" accepts typ \"{1}\"")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
            at+jwt|application/at+jwt
            at+jwt|Application/AT+JWT
            application/at+jwt|at+jwt
            application/at+jwt|application/at+jwt
            AT+JWT|at+jwt
            Application/At+Jwt|AT+JWT
             at+jwt\s|at+jwt
            """)
    @DisplayName("An access token matches the expected type in the short and the long form (RFC 9068 section 4)")
    void shouldAcceptExpectedTypeInEitherForm(String expectedTokenType, String typ) {
        TokenValidator validator = validator(expectedTokenType);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(ACCESS_TOKEN_AT_JWT.claims(subject), typ);

        TokenContent content = assertDoesNotThrow(() -> CREATE_ACCESS_TOKEN.call(validator, token),
                "at+jwt and application/at+jwt are the same media type, in any case");

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "expected \"{0}\" refuses typ \"{1}\"")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
            application/at+jwt|JWT
            application/at+jwt|application/jwt
            at+jwt|text/at+jwt
            at+jwt|application/application/at+jwt
            at+jwt|at+jwt;v=1
            at+jwt|application/at+jwt; v=1
            at+jwt| at+jwt\s
            at+jwt|application/ at+jwt
            """)
    @DisplayName("An access token of another type is refused; a parameter or a blank makes it another type (RFC 9068 section 4)")
    void shouldRefuseOtherTypeThanExpected(String expectedTokenType, String typ) {
        TokenValidator validator = validator(expectedTokenType);
        String token = signed(ACCESS_TOKEN_AT_JWT.claims(Generators.letterStrings(8, 16).next()), typ);

        assertTypeMismatch(validator, () -> CREATE_ACCESS_TOKEN.call(validator, token));
    }

    private TokenValidator validator(@Nullable String expectedTokenType) {
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig(expectedTokenType)).build();
        validators.add(validator);
        return validator;
    }
}
