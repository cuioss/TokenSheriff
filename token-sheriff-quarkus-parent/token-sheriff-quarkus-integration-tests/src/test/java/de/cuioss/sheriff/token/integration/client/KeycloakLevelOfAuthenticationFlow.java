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
package de.cuioss.sheriff.token.integration.client;

import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.integration.client.KeycloakAdminSupport.*;

/**
 * A browser flow of the running Keycloak container that knows two levels of authentication, so that a
 * client can ask for one with {@code acr_values}. Without such a flow Keycloak ignores the parameter.
 * <p>
 * The flow is the one Keycloak documents for step-up authentication: a session cookie or a form, and below
 * the form one conditional part per level. Both levels ask for name and password, because the test user has
 * no second factor; what matters is that level 2 is asked for although level 1 was reached. The names of
 * the levels come from the client's attribute {@code acr.loa.map} in the realm import.
 * <p>
 * The flow is created through the admin API and bound to one client, so no other spec sees it.
 * {@link #close()} removes the binding and the flow.
 */
public final class KeycloakLevelOfAuthenticationFlow implements AutoCloseable {

    private static final String FLOWS = "/admin/realms/{realm}/authentication/flows";
    private static final String FLOW = "/admin/realms/{realm}/authentication/flows/{flow}";
    private static final String EXECUTIONS = "/admin/realms/{realm}/authentication/flows/{flow}/executions";
    private static final String ALIAS = "alias";
    private static final String REQUIREMENT = "requirement";
    private static final String REQUIRED = "REQUIRED";
    private static final String ALTERNATIVE = "ALTERNATIVE";
    private static final String BASIC_FLOW = "basic-flow";
    private static final String BROWSER = "browser";
    private static final String BINDINGS = "authenticationFlowBindingOverrides";

    /** The longest time a level lasts: level 1 for the session, level 2 for the one request. */
    private static final int LEVEL_1_SECONDS = 36_000;
    private static final int LEVEL_2_SECONDS = 0;

    private final String realm;
    private final String clientId;
    private final String adminToken = adminAccessToken();
    private final String flowId;

    private KeycloakLevelOfAuthenticationFlow(String realm, String clientId, String alias) {
        this.realm = realm;
        this.clientId = clientId;
        String location = post(FLOWS, Map.of(ALIAS, alias, "providerId", BASIC_FLOW, "topLevel", true,
                "builtIn", false), realm).extract().header("Location");
        flowId = location.substring(location.lastIndexOf('/') + 1);
    }

    /**
     * Creates the flow and binds it to a client.
     *
     * @param realm    the realm holding the client
     * @param clientId the {@code clientId} of the client whose logins use the flow
     * @param alias    the run-unique name of the flow
     * @return the flow; close it when the spec is done
     */
    public static KeycloakLevelOfAuthenticationFlow bindTo(String realm, String clientId, String alias) {
        KeycloakLevelOfAuthenticationFlow flow = new KeycloakLevelOfAuthenticationFlow(realm, clientId, alias);
        try {
            flow.addExecution(alias, "auth-cookie", ALTERNATIVE);
            String forms = alias + "-forms";
            flow.addSubFlow(alias, forms, ALTERNATIVE);
            flow.addLevel(forms, 1, LEVEL_1_SECONDS);
            flow.addLevel(forms, 2, LEVEL_2_SECONDS);
            flow.bind(flow.flowId);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException | AssertionError failure) {
            // The caller never learns that the flow exists: remove it before the failure is rethrown, and
            // attach a failing removal to it.
            try {
                flow.close();
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException | AssertionError cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        return flow;
    }

    /** Removes the binding of the client, which then uses the flow of the realm again, and the flow. */
    @Override
    public void close() {
        bind("");
        adminRequest().auth().oauth2(adminToken).delete(FLOW, realm, flowId).then().statusCode(204);
    }

    private void addLevel(String forms, int level, int maxAgeSeconds) {
        String alias = forms + "-level-" + level;
        addSubFlow(forms, alias, "CONDITIONAL");
        String condition = addExecution(alias, "conditional-level-of-authentication", REQUIRED);
        post("/admin/realms/{realm}/authentication/executions/{execution}/config",
                Map.of(ALIAS, alias + "-condition", "config", Map.of(
                        "loa-condition-level", String.valueOf(level),
                        "loa-max-age", String.valueOf(maxAgeSeconds))),
                realm, condition);
        addExecution(alias, "auth-username-password-form", REQUIRED);
    }

    private void addSubFlow(String parent, String alias, String requirement) {
        post(EXECUTIONS + "/flow", Map.of(ALIAS, alias, "type", BASIC_FLOW, "provider", "registration-page-form",
                "description", ""), realm, parent);
        require(parent, "displayName", alias, requirement);
    }

    private String addExecution(String parent, String provider, String requirement) {
        post(EXECUTIONS + "/execution", Map.of("provider", provider), realm, parent);
        return require(parent, "providerId", provider, requirement);
    }

    /** Sets the requirement of the one execution of a flow that has the value, and returns its id. */
    private String require(String flow, String member, String value, String requirement) {
        List<Map<String, Object>> executions = adminRequest().auth().oauth2(adminToken)
                .get(EXECUTIONS, realm, flow)
                .then().statusCode(200).extract().jsonPath().getList("");
        Map<String, Object> execution = executions.stream()
                .filter(candidate -> value.equals(candidate.get(member)))
                .findFirst().orElseThrow(() -> new IllegalStateException(
                "Flow '" + flow + "' has no execution with " + member + " '" + value + "'"));
        execution.put(REQUIREMENT, requirement);
        adminRequest().auth().oauth2(adminToken).contentType(ContentType.JSON).body(execution)
                .put(EXECUTIONS, realm, flow)
                .then().statusCode(204);
        return String.valueOf(execution.get("id"));
    }

    private void bind(String boundFlow) {
        String internalId = clientInternalId(adminToken, realm, clientId);
        Map<String, Object> client = clientRepresentation(adminToken, realm, internalId);
        client.put(BINDINGS, Map.of(BROWSER, boundFlow));
        adminRequest().auth().oauth2(adminToken).contentType(ContentType.JSON).body(client)
                .put(CLIENT_PATH, realm, internalId)
                .then().statusCode(204);
        Object stored = clientRepresentation(adminToken, realm, internalId).get(BINDINGS);
        String now = stored instanceof Map<?, ?> bindings && bindings.get(BROWSER) != null
                ? String.valueOf(bindings.get(BROWSER)) : "";
        if (!boundFlow.equals(now)) {
            throw new IllegalStateException("Keycloak did not bind the browser flow '" + boundFlow
                    + "' to client '" + clientId + "'; it is '" + now + "'");
        }
    }

    private ValidatableResponse post(String path, Map<String, Object> body, Object... pathParameters) {
        return adminRequest().auth().oauth2(adminToken).contentType(ContentType.JSON).body(body)
                .post(path, pathParameters)
                .then().statusCode(201);
    }
}
