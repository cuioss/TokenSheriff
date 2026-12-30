/**
 * @fileoverview WCAG 2.1 Level AA accessibility compliance tests
 * Uses @axe-core/playwright for automated accessibility auditing.
 */

import {
    accessibilityTest as test,
    expect,
    takeStartScreenshot,
} from "../fixtures/test-fixtures.js";
import { CONSTANTS } from "../utils/constants.js";
import { getKeycloakTokenInsecure } from "../utils/keycloak-token-service.js";
import {
    goToStatusConfig,
    goToTokenDebugger,
} from "../utils/devui-navigation.js";

test.describe("Accessibility - WCAG 2.1 AA Compliance", () => {
    test.beforeEach(async ({ page }, testInfo) => {
        await takeStartScreenshot(page, testInfo);
    });

    test("Full Dev-UI page WCAG compliance", async ({
        page,
        accessibilityHelper,
    }) => {
        await page.goto(CONSTANTS.URLS.DEVUI, {
            waitUntil: "networkidle",
            timeout: CONSTANTS.TIMEOUTS.NAVIGATION,
        });
        await page.waitForLoadState("networkidle");

        const results = await accessibilityHelper.analyze();
        // Log violations for debugging but don't fail on known Dev-UI framework issues
        if (results.violations.length > 0) {
            console.log(
                "Dev-UI page violations:",
                results.violations.map((v) => `${v.id}: ${v.description}`),
            );
        }
        // This page is rendered by the Dev-UI framework. Its own findings are outside the
        // extension and are logged above; only a critical one fails here. What the extension
        // renders is held to `serious` by the two page scans below.
        // Known and not the extension's to fix: the overview of the framework (qwc-extensions)
        // shows the logos of other extensions without a text alternative, on a card and beside
        // it (rule image-alt, Quarkus 4.0.2.1; seen for the Mutiny and the CDI logo). The
        // extension sets no logo, and its own elements are held to the stricter rule below.
        const critical = results.violations
            .filter((v) => v.impact === "critical")
            .map((v) => ({
                id: v.id,
                targets: v.nodes
                    .map((node) => node.target.flat().join(" >>> "))
                    .filter(
                        (target) =>
                            !(
                                v.id === "image-alt" &&
                                target.startsWith("qwc-extensions >>> ")
                            ),
                    ),
            }))
            .filter((v) => v.targets.length > 0);
        expect(critical).toEqual([]);
        expect(accessibilityHelper.extensionViolations(results)).toEqual([]);
    });

    test("Status & Config page accessibility", async ({
        page,
        accessibilityHelper,
    }) => {
        await goToStatusConfig(page);
        // The scan must cover the rendered page: the component shows only a loading text
        // until its four JSON-RPC calls have answered.
        await expect(
            page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_CONTAINER),
        ).toBeVisible({ timeout: CONSTANTS.TIMEOUTS.ELEMENT_VISIBLE });
        await expect(
            page.locator(CONSTANTS.SELECTORS.STATUS_CONFIG_ISSUER_CARD).first(),
        ).toBeVisible();

        const results = await accessibilityHelper.analyze();

        expect(accessibilityHelper.extensionViolations(results)).toEqual([]);
    });

    test("Token Debugger page accessibility", async ({
        page,
        accessibilityHelper,
    }) => {
        await goToTokenDebugger(page);
        // The scan must cover the rendered debugger: a scan of a component that has not
        // rendered yet finds no form controls and passes without checking them.
        await expect(page.getByTestId("jwt-debugger-token-input")).toBeVisible();
        await expect(
            page.getByTestId("jwt-debugger-validate-button"),
        ).toBeVisible();

        const results = await accessibilityHelper.analyze();

        expect(accessibilityHelper.extensionViolations(results)).toEqual([]);
    });

    test("Token Debugger result accessibility", async ({
        page,
        accessibilityHelper,
    }) => {
        await goToTokenDebugger(page);
        const title = page.locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_RESULT_TITLE);

        // The card of a refusal: no token of Keycloak is needed for it
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT)
            .fill("not-a-token");
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON)
            .click();
        await expect(title).toHaveText("Token is Invalid", {
            timeout: CONSTANTS.TIMEOUTS.JSON_RPC,
        });
        const refused = await accessibilityHelper.analyze();
        expect(accessibilityHelper.extensionViolations(refused)).toEqual([]);

        // The card of an accepted token
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_TOKEN_INPUT)
            .fill(await getKeycloakTokenInsecure({ realm: "benchmark" }));
        await page
            .locator(CONSTANTS.SELECTORS.JWT_DEBUGGER_VALIDATE_BUTTON)
            .click();
        await expect(title).toHaveText("Token is Valid", {
            timeout: CONSTANTS.TIMEOUTS.JSON_RPC,
        });
        const accepted = await accessibilityHelper.analyze();
        expect(accessibilityHelper.extensionViolations(accepted)).toEqual([]);
    });

    test("The scan reports an unlabelled control in an extension component", async ({
        page,
        accessibilityHelper,
    }) => {
        await goToTokenDebugger(page);
        await expect(page.getByTestId("jwt-debugger-token-input")).toBeVisible();
        // Proves that the two scans above can fail: a control without a label is planted
        // in the rendered component and must come back as a violation of the extension.
        await page.locator("qwc-jwt-debugger").evaluate((component) => {
            const control = document.createElement("input");
            control.type = "text";
            control.className = "planted-unlabelled-control";
            component.shadowRoot.append(control);
        });

        const results = await accessibilityHelper.analyze();
        const violations = accessibilityHelper.extensionViolations(results);

        expect(violations.map((violation) => violation.id)).toContain("label");
        expect(
            violations
                .find((violation) => violation.id === "label")
                .targets.some((target) =>
                    target.includes("planted-unlabelled-control"),
                ),
        ).toBe(true);
    });

    test("Keyboard navigation works on Token Debugger", async ({ page }) => {
        await goToTokenDebugger(page);
        // Tabbing before the debugger has rendered would land on Dev-UI chrome instead.
        await expect(page.getByTestId("jwt-debugger-token-input")).toBeVisible();

        // Tab through interactive elements
        await page.keyboard.press("Tab");
        await page.keyboard.press("Tab");
        await page.keyboard.press("Tab");

        // Verify focus is on an interactive element (not stuck).
        // Traverse shadow roots to find the deepest active element,
        // since Dev-UI Lit components use shadow DOM.
        const focusedTag = await page.evaluate(() => {
            let el = document.activeElement;
            while (el?.shadowRoot?.activeElement) {
                el = el.shadowRoot.activeElement;
            }
            return el?.tagName?.toLowerCase();
        });
        // Should be on a focusable element (or a shadow host like the custom element)
        expect([
            "button",
            "textarea",
            "input",
            "a",
            "select",
            "qwc-jwt-debugger",
        ]).toContain(focusedTag);
    });
});
