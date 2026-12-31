/**
 * @fileoverview Self-test of the screenshot taken at the start of a test.
 * The picture is a diagnosis: a capture that fails is logged and fails no test.
 * Needs a browser, but neither Quarkus nor Keycloak.
 */

import {
    test,
    expect,
    takeStartScreenshot,
} from "../fixtures/test-fixtures.js";
import { testLogger } from "../utils/test-logger.js";

test.describe("self-start-screenshot: a failed picture fails no test", () => {
    test("A start screenshot that throws is logged and the test goes on", async ({
        page,
    }, testInfo) => {
        // The page fixture has started the log of this test; the capture itself is replaced by
        // one that fails as Chromium does.
        expect(page.isClosed()).toBe(false);
        const failure =
            "page.screenshot: Protocol error (Page.captureScreenshot): Unable to capture screenshot";
        const failingPage = {
            screenshot: () => Promise.reject(new Error(failure)),
        };

        await takeStartScreenshot(failingPage, testInfo);

        const entries = testLogger
            .getLogs()
            .filter((entry) => entry.source === "Screenshot");
        expect(entries).toHaveLength(1);
        expect(entries[0].level).toBe("warn");
        expect(entries[0].message).toContain(failure);
    });
});
