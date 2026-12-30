/**
 * @fileoverview E2E tests for JWT Token Debugger Dev-UI card
 * Verifies the qwc-jwt-debugger component for token validation functionality.
 *
 * Uses serial mode with a shared page — navigation happens once in the fixture.
 * Tests are ordered: read-only checks first, then mutating interactions.
 */

import { serialTokenDebuggerTest as test, expect, takeStartScreenshot } from "../fixtures/test-fixtures.js";
import { CONSTANTS } from "../utils/constants.js";
import { getKeycloakTokenInsecure } from "../utils/keycloak-token-service.js";

test.describe.configure({ mode: "serial" });

/** The issuer of the realm `benchmark`, as the application is configured to expect it. */
const KEYCLOAK_ISSUER = "https://localhost:1443/realms/benchmark";

test.describe("03 - Token Debugger Card", () => {
    test.beforeEach(async ({ page, _tokenDebuggerState }, testInfo) => {
        await takeStartScreenshot(page, testInfo);
    });

    // --- Read-only checks ---

    test("should display the token debugger container", async ({ page }) => {
        const container = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_CONTAINER,
        );
        await expect(container).toBeVisible({
            timeout: CONSTANTS.TIMEOUTS.ELEMENT_VISIBLE,
        });
    });

    test("should have an empty textarea initially", async ({ page }) => {
        const textarea = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT,
        );
        await expect(textarea).toBeVisible();
        const value = await textarea.inputValue();
        expect(value).toBe("");
    });

    test("should display validate, clear, and sample buttons", async ({
        page,
    }) => {
        const validateButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON,
        );
        const clearButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_CLEAR_BUTTON,
        );
        const sampleButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_SAMPLE_BUTTON,
        );

        await expect(validateButton).toBeVisible();
        await expect(clearButton).toBeVisible();
        await expect(sampleButton).toBeVisible();
    });

    // --- Mutating interactions ---

    test("should show error when validating empty token", async ({ page }) => {
        const validateButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON,
        );
        await validateButton.click();

        const result = page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT);
        await expect(result).toBeVisible({ timeout: CONSTANTS.TIMEOUTS.SHORT });

        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT_TITLE),
        ).toHaveText("Token is Invalid");
        await expect(result.locator(".error-message")).toHaveText(
            "Please enter a JWT token",
        );
    });

    test("should load sample token via button", async ({ page }) => {
        // Clear first to reset state from previous test
        const clearButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_CLEAR_BUTTON,
        );
        await clearButton.click();

        const sampleButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_SAMPLE_BUTTON,
        );
        await sampleButton.click();

        // Textarea should now have content
        const textarea = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT,
        );
        const value = await textarea.inputValue();
        expect(value.length).toBeGreaterThan(0);
        // JWT has 3 parts separated by dots
        expect(value.split(".").length).toBe(3);
    });

    test("should clear token and result via clear button", async ({ page }) => {
        // First, load a sample
        const sampleButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_SAMPLE_BUTTON,
        );
        await sampleButton.click();

        // Validate it to show a result
        const validateButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON,
        );
        await validateButton.click();
        // The sample is signed with a key no issuer knows, so the service refuses it
        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT_TITLE),
        ).toHaveText("Token is Invalid", {
            timeout: CONSTANTS.TIMEOUTS.JSON_RPC,
        });

        // Clear everything
        const clearButton = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_CLEAR_BUTTON,
        );
        await clearButton.click();

        // Textarea should be empty
        const textarea = page.locator(
            CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT,
        );
        const value = await textarea.inputValue();
        expect(value).toBe("");

        // Result should be gone
        const result = page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT);
        await expect(result).not.toBeVisible();
    });

    test("should accept a real Keycloak token and show its claims", async ({
        page,
    }) => {
        // A failed token fetch fails the test: without the token nothing is checked
        const token = await getKeycloakTokenInsecure({ realm: "benchmark" });

        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT)
            .fill(token);
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON)
            .click();

        const result = page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT);
        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT_TITLE),
        ).toHaveText("Token is Valid", {
            timeout: CONSTANTS.TIMEOUTS.JSON_RPC,
        });
        await expect(result.locator(".info-value")).toHaveText("ACCESS_TOKEN");
        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_CLAIMS),
        ).toContainText(KEYCLOAK_ISSUER);
        await expect(result.locator(".error-message")).toHaveCount(0);
    });

    test("should refuse a real Keycloak token with a changed signature", async ({
        page,
    }) => {
        const token = await getKeycloakTokenInsecure({ realm: "benchmark" });
        const signatureStart = token.lastIndexOf(".") + 1;
        const changed =
            token.slice(0, signatureStart) +
            [...token.slice(signatureStart)].reverse().join("");

        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT)
            .fill(changed);
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON)
            .click();

        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT_TITLE),
        ).toHaveText("Token is Invalid", {
            timeout: CONSTANTS.TIMEOUTS.JSON_RPC,
        });
        await expect(
            page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_CLAIMS),
        ).toHaveCount(0);
        // The refusal comes from the validator: a call that failed on its way shows
        // "Failed to validate token" and no details
        const result = page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT);
        await expect(result).toContainText("Access token validation failed");
        await expect(result.locator(".error-message")).not.toContainText(
            "Failed to validate token",
        );
    });
});
