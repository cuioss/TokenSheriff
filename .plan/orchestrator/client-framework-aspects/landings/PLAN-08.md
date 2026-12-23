# Landing Analysis: PLAN-08 — `token-sheriff-bff-quarkus`: extension pair, endpoints, cookies, flow defaults, configuration

epic: client-framework-aspects
workstream: WS-04
pr: #1033 (https://github.com/cuioss/TokenSheriff/pull/1033), merged through the merge queue as `b58a0ba8`

> Landing record for one shipped plan. Written 2026-12-23 by the `analyze` verb (inbox scan, message
> `rb-08-bff-extension-core-001.md`) after checking the run's claims against git, the CI abstraction, the lane's
> progress file and the merged code. The run's own report is a lead, not a fact. The plan was run with `/land-spec`.

Paths: `R/` is `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/`,
`T/` the same package under `src/test/java`.

## Deliverable Fidelity vs Spec

Spec: `plans/archive/PLAN-08-bff-extension-core.md`. Evidence: the diff `b58a0ba8^..b58a0ba8` (64 files, +9472 −19).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Extension scaffold | shipped-as-specified | two modules; `bom/pom.xml:96`; `quarkus-bom` (line 58) before `token-sheriff-bom` (line 65) |
| 2. BFF-8 configuration | shipped-as-specified, one gap | `R/config/BffConfigMapper.java`; gap: L3-7 |
| 3. BFF-1, BFF-2, BFF-9 | shipped-as-specified, one deviation | `R/BffEndpoints.java:160-417`, `R/PendingLoginCookie.java:68`, `R/BffResponse.java:62`; deviation: L3-1 |
| 4. BFF-3 and native registration | shipped-as-specified | `R/ClientEngine.java`, `TokenSheriffBffProcessor.java:101-104`; native behaviour not shown by reading |
| 5. Tests | shipped-as-specified, with gaps | every case the spec names has a test; gaps: L2-1 to L2-4 |
| (not in spec) wording in four documents and the module list, three ArchUnit tests | added-unplanned, reported | explained by the report and the Standing Constraints |

## Three-Layer Analysis

The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf (`execution-context-level-3`, `orchestrator.analyze`) — reason: 9,472 new lines of
  browser-facing login code are the depth the dispatch rule exists for.
- **Re-read by the orchestrator** on `main` at `e8553529` (no code change since the merge): L3-1 to L3-8, L3-11 to L3-16,
  L2-1, L2-2 and the five questions below. L3-9, L3-10, L3-17, L2-3, L2-4 and the per-test trace stand as the leaf's reading.
- **Verdict:** layer 1 findings (2 minor, 1 info); layer 2 findings (2 minor, 2 info); layer 3 findings (8 minor,
  9 info; no blocker, no major).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 | The spec defers the logout check to PLAN-09 "with no release in between"; nothing enforces that, and the BOM exports the artifact | checked | refutes | `bom/pom.xml:96` |
| L1-2 | The `BFF-n` ids in the code point to no document yet: `doc/bff/` is PLAN-09 deliverable 5 | checked | confirms the split | `doc/bff/` is absent |
| L1-3 | The spec reads as if the step-up return had its own redirect URI; the client has one, so it arrives at the callback | checked | refutes | `R/BffEndpoints.java:202-224`; stated by the run |

**Layer 1 verdict:** findings — 3

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence |
|---------|-------|---------|----------|
| L2-1 (minor) | No test fails when the registrar stops scheduling the sweep | checked | `T/BffRoutesTest.java:340-368` calls `scheduleSweep` itself |
| L2-2 (minor) | The test for a refused code injects `ClientProtocolException`, which the token endpoint does not throw for a refusal; it hides L3-1 | checked | `T/BffEndpointsCallbackTest.java:237-249` |
| L2-3 (info) | A successful `ClientEngine.redeem` is never tested with the real engine; reported by the run, PLAN-10's integration tests are the first | checked by the leaf | — |
| L2-4 (info) | The fixture repeats the producer's skew wiring, so the step-up tests do not reach the producer's line | checked by the leaf | `T/BffFixture.java:115` |

**Layer 2 verdict:** findings — 4

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `R/BffEndpoints.java:373,401` | a callback whose code the provider refuses (`invalid_grant`), or a wrong client secret | `CredentialRejectedException` and `ClientAuthenticationFailedException` extend `TransportException`, so the answer is `502` and WARN "Identity provider unusable", not the documented `400` | minor |
| L3-2 | `R/BffEndpoints.java:234-254` | a form `POST` to the logout from another page | same-site sibling host: the session ends. Cross-site: the clearing `Set-Cookie` is answered although no session was found; whether a browser applies it is not shown by reading. Deferred by the spec to PLAN-09 BFF-4 | minor |
| L3-3 | no `recordAccess` call in either module | an active user, 30 minutes after login | the session expires however active the user is. PLAN-09 BFF-5 closes it | minor |
| L3-4 | `R/BffEndpoints.java:380` | `SameSite=Strict`, a new login while a session is live | the cross-site callback carries no session cookie, so the old session is not replaced; it lives until its idle timeout and counts against the bound of 10 per subject | minor |
| L3-5 | `R/BffRouteRegistrar.java:74` | shutdown, or a dev-mode reload | the sweep timer is never cancelled; that timers pile up in dev mode is not shown by reading | minor |
| L3-6 | `R/BffRoutes.java:63,101` | a `logout_token` over 2048 characters | the code allows 64 KiB, but Quarkus defaults `max-form-attribute-size` to 2048 and Vert.x applies it (read in the 3.40.1 and 5.2.3 class files): the logout is probably refused and the session survives. The refusal itself is not shown by reading | minor |
| L3-7 | `R/config/BffConfigMapper.java:230-263` | no `openid` in `sheriff.client.scopes` | the start succeeds and every login fails, since no ID token comes back; a boot check would catch it | minor |
| L3-8 | `R/BffEndpoints.java:171`, `R/SourceKeys.java:50` | a reverse proxy without `quarkus.http.proxy.*`, 256 login starts in 5 minutes | all users share one source key, so one client can push out everybody's pending logins. Nothing warns at start | minor |
| L3-9 | `R/BffEndpoints.java:164-171` | many anonymous login starts with PAR | one authenticated call to the provider per request, before the store admits it; reported by the run | info |
| L3-10 | `R/BffEndpoints.java:247-253` | a logout with a post-logout redirect | page script receives the raw ID token as `id_token_hint`; standard for RP-initiated logout, the session has ended | info |
| L3-11 | `R/BffEndpoints.java:73-79` | a refused callback | the problem page stays at the address with `code` and `state`; the Javadoc says the callback always leaves it | info |
| L3-12 | `R/BffRequest.java:107-134` | `?claims=a&claims=b` | the default view instead of a refusal; within the allowlist | info |
| L3-13 | `R/BffEndpoints.java:214-219` | step-up on, a login callback without its cookie | `401` instead of `400`, and no WARN when there is no session | info |
| L3-14 | `R/BffEndpoints.java:380` | a back-channel logout for a `sid` whose login is completing | the session is bound afterwards and survives; reported by the run | info |
| L3-15 | `R/ReturnAddresses.java:43` | `quarkus.http.root-path=/app`, a login without `return` | the browser lands on `/`, outside the application | info |
| L3-16 | `R/BffEndpoints.java:403` | a token-store failure during step-up | `400` "refused" although the server failed | info |
| L3-17 | `R/BffEndpoints.java:354-360` | polling after the ID token has expired | `claims` is empty while the session lives; follows SESSION-10, PLAN-09 BFF-10 narrows it | info |

**What held:** no login CSRF, session fixation, open redirect or HTML/JSON injection was found; `no-store` is central;
endpoints and sweep run off the event loop; no log argument carries a token, handle, cookie or query.

**Layer 3 not shown by reading:** native-image behaviour, browser behaviour, a real provider's answers, every timing
and test count of the run.

**Layer 3 verdict:** findings — 17

### Points the epic asked this landing to settle

| Point | Answer |
|-------|--------|
| Cross-site step-up start | refused with `403` before anything is stored (`R/BffEndpoints.java:299`). A browser that sends no `Sec-Fetch-Site` is refused too |
| Step-up allowance | none by default, at most 5 minutes (`R/config/BffConfigMapper.java:92`) |
| Expired-session sweep | present, every minute on a worker thread (`R/BffRouteRegistrar.java:74`); see L3-5 and L2-1 |
| PLAN-03 L3-1, cancelling a login in flight | closed at the edge: the `state` digest in the cookie is compared before `take` (`R/BffEndpoints.java:209-213`) |
| Session-info and the idle deadline | not renewed |

### The run's findings against other modules

Checked by reading: `endAll` counts a session as ended although clearing its tokens failed (WARN only,
`ServerSessionBinding.java:972-986`), so the provider is answered `200`; `PrivateKeyJwtAuth` does not check the key type
against the algorithm at construction (the extension's producer does); a login in flight can bind after a back-channel
logout (L3-14); a logout with a handle two re-issues old ends nothing, as `ServerSessionBinding.end` documents. Not
re-read: the missing reservation in `PendingAuthorizationStore` and Sonar S5738.

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec Standing Constraints | no `quarkus-oidc`; module boundaries; BOM order; boot-test group; not in `e2e-tests.yml`; 100 files or fewer | conforms | leaf; BOM order and file count re-read |
| spec Standing Constraints | problem bodies per COMMONS-11; no token, handle or cookie logged | conforms | leaf, `R/BffProblem.java` |
| `AGENTS.md` | log records documented, test classes at or under 500 lines, `@NullMarked` | conforms | leaf (largest class 499 lines) |

## Minors kept here (no deliverable)

All of the findings above stay here until the operator decides otherwise; L3-2 and L3-3 are already PLAN-09 scope.

## Metrics and Anomalies

- Tokens: `unknown` (the run measured none), so the landing is incomplete on that key.
- Model `claude-fable-5-2`, effort high, plugin 0.1.2315.
- CI time of a pull request, by the run's report: no job above 440 s, against ADR-0033's trigger of about 20 minutes.
- Anomalies: four collisions with PLAN-20 on the one integration-test stack, several builds killed for lack of memory,
  and three full gate rounds repeated because `main` moved.

## Routing and Merge Behavior

- Review: CodeRabbit, three reviews. `unresolved_review_threads` 0, reproduced. `review_body_findings_total`: the run
  counts 25, `review-gate` reports 0 — `undecidable`, as for PLAN-07 and PLAN-20. `review_body_findings_handled` 25: not
  re-verified. Sourcery refused the size.
- Commit no reviewer read, by the run's report: `846fe9a5` (one comment).
- CI/merge: merge queue; the merge-group run 51381734132 concluded `success`.
- Halt-answer provenance: none.
- Sonar: the run's 0 is **not re-verified**: `read_open_issues` answers `undecidable` after the merge
  (`head_revision_unavailable`); its analysis revision is the branch head `846fe9a5`.
- No security audit ran on this code, beyond the run's own reviewer and this reading.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled; two watches retired to `history.md`; defects and watches opened
- [x] PLAN-09 re-grounded on the merged code
- [x] resume anchor updated; `queue-view.md` regenerated

## Follow-Ups

Profile `default`: nothing becomes a spec without the operator's word.

- L3-1, L3-4 to L3-8, L2-1 and L2-2: Open Defect in `epic.md`, reported to the operator, proposed for PLAN-09.
- No release between PLAN-08 and PLAN-09: Watch.
- The run's findings against the session and client modules: Open Defect in `epic.md`.
