/**
 * @fileoverview E2E tests for the merged Status & Config Dev-UI page
 * Verifies that the qwc-jwt-status-config component shows the runtime data of the four JSON-RPC
 * methods (validation status, JWKS status, configuration, health) for the issuers the
 * integration-test application configures.
 *
 * Uses serial mode with a shared page — navigation happens once in the fixture. Every test first
 * requires the rendered container: a page that stays in its loading or error state fails each of them.
 */

import { readFileSync } from "fs";
import { serialStatusConfigTest as test, expect, takeStartScreenshot } from "../fixtures/test-fixtures.js";
import { CONSTANTS } from "../utils/constants.js";

test.describe.configure({ mode: "serial" });

/**
 * Reads the enabled issuers of the integration-test application from its configuration, as the
 * `dev` profile of the browser tests sees it: a `%dev.` entry wins over the plain one, the entries
 * of other profiles do not count.
 *
 * @returns {Record<string, string>} The issuer identifier of every enabled issuer, by its name
 */
function readConfiguredIssuers() {
    const properties = readFileSync(
        new URL(
            "../../token-sheriff-quarkus-integration-tests/src/main/resources/application.properties",
            import.meta.url,
        ),
        "utf8",
    );
    const plain = {};
    const dev = {};
    const key = /^(%dev\.)?sheriff\.token\.issuers\.([^.]+)\.(enabled|issuer-identifier)$/;
    for (const line of properties.split(/\r?\n/)) {
        const separator = line.indexOf("=");
        const match = separator < 0 ? null : key.exec(line.slice(0, separator).trim());
        if (match) {
            const [, profile, name, setting] = match;
            const target = profile ? dev : plain;
            target[name] = { ...target[name], [setting]: line.slice(separator + 1).trim() };
        }
    }
    const settings = Object.fromEntries(
        [...new Set([...Object.keys(plain), ...Object.keys(dev)])].map((name) => [
            name,
            { ...plain[name], ...dev[name] },
        ]),
    );
    return Object.fromEntries(
        Object.entries(settings)
            .filter(([, issuer]) => issuer.enabled === "true")
            .map(([name, issuer]) => [name, issuer["issuer-identifier"]]),
    );
}

/** The enabled issuers of the integration-test application, by their configuration name. */
const CONFIGURED_ISSUERS = readConfiguredIssuers();

/** The issuers the tests below name, by the identifier the page shows for them. */
const ISSUERS = {
    KEYCLOAK: CONFIGURED_ISSUERS.keycloak,
    INTEGRATION: CONFIGURED_ISSUERS.integration,
    TOKEN_KINDS: CONFIGURED_ISSUERS["token-kinds"],
};

/** The default of `sheriff.token.parser.max-token-size`, which the application does not override. */
const MAX_TOKEN_SIZE = "8192 bytes";
// The application sets no response size, so the default of ParserConfig shows
const MAX_HTTP_RESPONSE_SIZE = "262144 bytes";

/**
 * Finds the card of one issuer.
 *
 * @param {import('@playwright/test').Page} page the status page
 * @param {string} issuer the issuer identifier
 * @returns {import('@playwright/test').Locator} the card
 */
const issuerCard = (page, issuer) =>
    page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ISSUER_CARD).filter({
        has: page.locator(".issuer-name").getByText(issuer, { exact: true }),
    });

test.describe("01 - Status & Config Page", () => {
    test.beforeEach(async ({ page, _statusConfigState }, testInfo) => {
        await takeStartScreenshot(page, testInfo);
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_CONTAINER)).toBeVisible({
            timeout: CONSTANTS.TIMEOUTS.ELEMENT_VISIBLE,
        });
    });

    // --- Status Overview section ---

    test("should show RUNTIME data (not BUILD_TIME placeholders)", async ({ page }) => {
        await expect(page.locator("qwc-jwt-status-config")).not.toContainText("BUILD_TIME");
    });

    test("should show an active validator", async ({ page }) => {
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_STATUS_INDICATOR)).toHaveClass(/status-active/);
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_STATUS_MESSAGE)).toHaveText(
            "JWT validation is active and ready",
        );
    });

    test("should show the three status metrics", async ({ page }) => {
        await expect(page.locator(CONSTANTS.SELECTORS.METRIC_ENABLED).locator(".metric-value")).toHaveText("Yes");
        await expect(page.locator(CONSTANTS.SELECTORS.METRIC_VALIDATOR_PRESENT).locator(".metric-value")).toHaveText(
            "Yes",
        );
        await expect(page.locator(CONSTANTS.SELECTORS.METRIC_OVERALL_STATUS).locator(".metric-value")).toHaveText(
            "ACTIVE",
        );
    });

    // --- Issuers section ---

    test("should list the configured issuers by their identifier", async ({ page }) => {
        const names = page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ISSUER_CARD).locator(".issuer-name");

        const configured = Object.values(CONFIGURED_ISSUERS);
        expect(configured).toEqual(expect.arrayContaining(Object.values(ISSUERS)));
        await expect(names).toHaveCount(configured.length);
        const listed = await names.allTextContents();
        expect(listed.map((name) => name.trim()).sort((a, b) => a.localeCompare(b))).toEqual(
            [...configured].sort((a, b) => a.localeCompare(b)),
        );
    });

    test("should show the loaded keys and the audience settings of each issuer", async ({ page }) => {
        for (const issuer of Object.values(CONFIGURED_ISSUERS)) {
            await expect(issuerCard(page, issuer).locator(".loader-status .detail-value")).toHaveText("ok");
        }

        await expect(
            issuerCard(page, ISSUERS.KEYCLOAK).locator('[data-testid="issuer-audience-required"]'),
        ).toHaveText("not required");
        await expect(
            issuerCard(page, ISSUERS.INTEGRATION).locator('[data-testid="issuer-audience-required"]'),
        ).toHaveText("required");
        await expect(issuerCard(page, ISSUERS.INTEGRATION)).toContainText("https://api.integration.example");
        await expect(issuerCard(page, ISSUERS.TOKEN_KINDS)).toContainText("https://api.token-kinds.example");
        await expect(issuerCard(page, ISSUERS.TOKEN_KINDS)).toContainText("token-kind-client");
    });

    // --- Parser and HTTP sections ---

    test("should show the configured parser limits", async ({ page }) => {
        const parserSection = page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_PARSER_SECTION);

        await expect(parserSection.locator(".config-item").filter({ hasText: "Max Token Size" })).toContainText(
            MAX_TOKEN_SIZE,
        );
        await expect(parserSection.locator(".config-item").filter({ hasText: "Clock Skew" })).toContainText(
            "60 seconds",
        );
        await expect(
            page
                .locator(CONSTANTS.SELECTORS.STATUS_CONFIG_HTTP_SECTION)
                .locator('[data-testid="status-config-http-size-limit"]'),
        ).toHaveText(MAX_HTTP_RESPONSE_SIZE);
    });

    // --- Health indicator ---

    test("should show a healthy state while every issuer has its keys", async ({ page }) => {
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_HEALTH_INDICATOR)).toHaveText("Healthy");
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_HEALTH_INDICATOR)).toHaveClass(/health-healthy/);
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ISSUES_SECTION)).toHaveCount(0);
    });

    // --- Refresh (mutating - keep last) ---

    test("should show the same data after a refresh", async ({ page }) => {
        const refreshButton = page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_REFRESH_BUTTON);
        await expect(refreshButton).toBeEnabled();

        await refreshButton.click();

        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_CONTAINER)).toBeVisible({
            timeout: CONSTANTS.TIMEOUTS.ELEMENT_VISIBLE,
        });
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ERROR)).toHaveCount(0);
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_STATUS_MESSAGE)).toHaveText(
            "JWT validation is active and ready",
        );
        await expect(page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ISSUER_CARD)).toHaveCount(
            Object.keys(CONFIGURED_ISSUERS).length,
        );
    });
});
