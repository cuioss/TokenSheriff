envelope_version=1
sender_type=plan
sender_id=rb-07-quarkus-dev-ui-tests-guides
epic=quality-report-2026-12
kind=finding
created=2026-12-30T18:18:29Z

# HIGH PRIORITY (set by the user, 2026-12-30): two defects of `start-integration-container.sh`

**Priority: high.** The user asked for this item and set its priority. It replaces
`rb-07-quarkus-dev-ui-tests-guides-002.md`, which holds the same two findings without a priority.

Why high: both defects cost every session that runs the integration tests or the browser tests on the build machine.
On 2026-12-30 they misled two sessions (worktrees 05 and 07) and blocked the local gate of PR #1106.

Both concern `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh`
as it is on `main` at `052a659e`. Neither was changed by PLAN-07. Both were observed on 2026-12-30 in runs of two
worktrees (07 and 05).

## 1. A dead host port is reported as a Keycloak that did not start

- The readiness loop (lines 269 to 284) polls `https://localhost:1090/health/ready` for 120 seconds and then prints
  "Error: Keycloak failed to start within 120 seconds" and "Check logs with: docker compose logs keycloak".
- Observed: the container was `healthy` and its port 9000 was open inside the container; on the host,
  127.0.0.1:1090 was listed as listening and every request to it timed out with 0 bytes, while 1443 and 10443
  answered. The message sent both sessions to Keycloak's logs, where nothing was wrong.
- Wanted: when the wait runs out, the script reads the health state of the container (`docker inspect`) and says
  which of the two it is: Keycloak not ready, or Keycloak ready and the published port not reachable from the host.

## 2. A failed start leaves the stack running

- Every failure path of the script after `docker compose up` ends with `exit 1` and no teardown (no `trap`).
- The stop script is bound to `post-integration-test` (`pom.xml`, execution `stop-integration-app`), which Maven
  does not reach when `pre-integration-test` fails.
- Observed: after each failed start the three containers stayed up. With one stack per machine, the leftover stack
  of worktree 05 stopped the next run of worktree 07 at the ownership guard until the owning session took it down.
- Wanted: the script takes down the stack it started when it fails after `up` (after saving the container logs),
  or the build stops it on a failed start.

The browser tests have the same wait on port 1090 (`e-2-e-playwright`, start script, "[1/4] Keycloak did not become
ready"); the first point holds there too.
