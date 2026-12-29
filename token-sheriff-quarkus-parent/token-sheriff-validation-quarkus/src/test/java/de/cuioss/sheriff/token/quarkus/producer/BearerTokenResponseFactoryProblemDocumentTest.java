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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.quarkus.error.ProblemDetailExceptionMapper;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * COMMONS-11: a rejection of the validation edge is a problem document (RFC 9457) with the members
 * {@code type}, {@code title}, {@code status} and {@code detail}, written as a finished string so that
 * no JSON provider is needed to send it.
 */
@DisplayName("BearerTokenResponseFactory answers each rejection with a problem document")
class BearerTokenResponseFactoryProblemDocumentTest {

    private static final String TYPE_BASE = "https://cuioss.github.io/TokenSheriff/problems/";

    private static String body(Response response) {
        assertEquals("application/problem+json", String.valueOf(response.getMediaType()),
                "COMMONS-11: the media type of RFC 9457");
        return assertInstanceOf(String.class, response.getEntity(),
                "the body is a finished string: no JSON provider is needed");
    }

    private static String document(String slug, String title, int status, String detail) {
        return "{\"type\":\"" + TYPE_BASE + slug + "\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"" + detail + "\"}";
    }

    private static BearerTokenResult violation(Set<String> scopes, Set<String> roles, Set<String> groups) {
        return BearerTokenResult.builder().status(BearerTokenStatus.CONSTRAINT_VIOLATION)
                .requiredScopes(scopes).missingScopes(scopes).requiredRoles(roles).missingRoles(roles)
                .requiredGroups(groups).missingGroups(groups).build();
    }

    @Test
    @DisplayName("missing token: 401 token-missing")
    void shouldDescribeMissingToken() {
        Response response = BearerTokenResponseFactory
                .createResponse(BearerTokenResult.noTokenGiven(Set.of(), Set.of(), Set.of()));

        assertEquals(401, response.getStatus());
        assertEquals(document("token-missing", "Bearer token required", 401,
                "The request carries no bearer token."), body(response));
    }

    @Test
    @DisplayName("invalid token: 401 token-invalid, without the text of the failure")
    void shouldDescribeInvalidToken() {
        var failure = new TokenValidationException(SecurityEventCounter.EventType.TOKEN_EXPIRED,
                "exp=1700000000 sub=secret-subject");

        Response response = BearerTokenResponseFactory
                .createResponse(BearerTokenResult.parsingError(failure, Set.of(), Set.of(), Set.of()));

        assertEquals(401, response.getStatus());
        assertEquals(document("token-invalid", "Token validation failed", 401,
                "The presented token could not be validated."), body(response));
    }

    @Test
    @DisplayName("a refused token gets the same document and headers from the exception mapper")
    void shouldAnswerLikeTheExceptionMapper() {
        var failure = new TokenValidationException(SecurityEventCounter.EventType.TOKEN_EXPIRED, "expired");

        Response fromFactory = BearerTokenResponseFactory
                .createResponse(BearerTokenResult.parsingError(failure, Set.of(), Set.of(), Set.of()));
        Response fromMapper = new ProblemDetailExceptionMapper().toResponse(failure);

        assertAll(
                () -> assertEquals(fromFactory.getStatus(), fromMapper.getStatus()),
                () -> assertEquals(fromFactory.getEntity(), fromMapper.getEntity()),
                () -> assertEquals(fromFactory.getHeaderString("WWW-Authenticate"),
                        fromMapper.getHeaderString("WWW-Authenticate")),
                () -> assertEquals(fromFactory.getHeaderString("Cache-Control"),
                        fromMapper.getHeaderString("Cache-Control")),
                () -> assertEquals(fromFactory.getHeaderString("Pragma"), fromMapper.getHeaderString("Pragma")));
    }

    @Test
    @DisplayName("missing scope: its own document, not the one of an invalid token")
    void shouldDescribeMissingScope() {
        Response response = BearerTokenResponseFactory.createResponse(violation(Set.of("read"), Set.of(), Set.of()));

        assertEquals(401, response.getStatus());
        assertEquals(document("insufficient-rights", "Insufficient rights", 401,
                "The token does not grant a scope this request requires."), body(response));
    }

    @Test
    @DisplayName("missing role or group: 403 with its own document")
    void shouldDescribeMissingRoleOrGroup() {
        String expected = document("insufficient-rights", "Insufficient rights", 403,
                "The token does not carry a role or group this request requires.");

        Response role = BearerTokenResponseFactory.createResponse(violation(Set.of(), Set.of("admin"), Set.of()));
        Response group = BearerTokenResponseFactory.createResponse(violation(Set.of(), Set.of(), Set.of("staff")));

        assertAll(
                () -> assertEquals(403, role.getStatus()),
                () -> assertEquals(expected, body(role)),
                () -> assertEquals(403, group.getStatus()),
                () -> assertEquals(expected, body(group)));
    }

    @Test
    @DisplayName("the document names no scope, role or group of the application")
    void shouldNotNameTheRights() {
        Response response = BearerTokenResponseFactory
                .createResponse(violation(Set.of("orders:write"), Set.of("chief-admin"), Set.of("board")));

        String body = body(response);
        assertAll(
                () -> assertFalse(body.contains("orders:write")),
                () -> assertFalse(body.contains("chief-admin")),
                () -> assertFalse(body.contains("board")));
    }

    @Test
    @DisplayName("malformed request: 400 invalid-request with the reason as detail")
    void shouldDescribeInvalidRequest() {
        Response response = BearerTokenResponseFactory.createResponse(
                BearerTokenResult.invalidRequest(BearerTokenProducer.EMPTY_TOKEN_MESSAGE, Set.of(), Set.of(), Set.of()));

        assertEquals(400, response.getStatus());
        assertEquals(document("invalid-request", "Malformed request", 400, BearerTokenProducer.EMPTY_TOKEN_MESSAGE),
                body(response));
    }

    @Test
    @DisplayName("a reason that is no constant is escaped, so the body stays one JSON document")
    void shouldEscapeReason() {
        Response response = BearerTokenResponseFactory.createResponse(BearerTokenResult.invalidRequest(
                "a \"quoted\" \\ reason\nwith a line, a tab\t, \u0001 and \u00e9\u2028", Set.of(), Set.of(), Set.of()));

        assertEquals(document("invalid-request", "Malformed request", 400,
                "a \\\"quoted\\\" \\\\ reason\\u000Awith a line, a tab\\u0009, \\u0001 and \\u00E9\\u2028"),
                body(response));
    }

    @Test
    @DisplayName("RFC 6750 §3: the error_description of the challenge holds no quote, backslash, control or non-ASCII character")
    void shouldKeepReasonInsideTheChallengeParameter() {
        Response response = BearerTokenResponseFactory.createResponse(BearerTokenResult.invalidRequest(
                "x\", error=\"invalid_token\" \\ a\r\nSet-Cookie: b=c \u00e9\u2028", Set.of(), Set.of(), Set.of()));

        assertEquals("Bearer realm=\"protected-resource\", error=\"invalid_request\","
                + " error_description=\"x?, error=?invalid_token? ? a??Set-Cookie: b=c ??\"",
                response.getHeaderString("WWW-Authenticate"));
    }

    @Test
    @DisplayName("a scope the challenge cannot carry: 500 internal-error")
    void shouldDescribeServerMisconfiguration() {
        Response response = BearerTokenResponseFactory
                .createErrorResponse(violation(Set.of("not a scope"), Set.of(), Set.of()));

        assertEquals(500, response.getStatus());
        assertEquals(document("internal-error", "Request could not be processed", 500,
                BearerTokenResponseFactory.SERVER_MISCONFIGURATION), body(response));
    }
}
