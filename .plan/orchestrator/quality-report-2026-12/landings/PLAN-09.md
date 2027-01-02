# Landing Analysis: PLAN-09 — Client tests, documents and Javadoc

epic: quality-report-2026-12
workstream: WS-02
pr: #1121 (merged 2027-01-02T15:24:24Z as `61e9f66a`, 91 files)

> Written by the `analyze` pass of 2027-01-02 from the landing message `rb-09-client-tests-documents-javadoc-001.md`, the
> provider's state of the pull request and of `main`, and a three-layer read of `61e9f66a`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

All twelve deliverables trace to code. One more piece of work came in on the user's word: the repair of `BffLoginSpecIT`.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 (coverage gate) | shipped-modified | four classes joined, `token-sheriff-client/pom.xml:389-395`; four `Token*` classes are exempted by name, one with a wrong reason (L3-1) |
| 2 (revocation doubles) | shipped-as-specified | `RefreshRevocationTest:85, 98, 109` |
| 3 (races) | shipped-as-specified | `RefreshConcurrencyTest:54`, `TokenLifecycleManagerConcurrencyTest:54`, `DpopProofGeneratorConcurrencyTest:49` |
| 4 (near misses) | shipped-as-specified | `NearMiss:28`, used at all seven places |
| 5 (TLS refusals name their cause) | shipped-as-specified | `TlsRefusals`, `WiredFlowHttpsTest:196`, `BackChannelHostnameVerificationTest:207, 258` |
| 6, 7 (documents) | shipped-as-specified | sampled by the read, not every cell |
| 8, 9 (Javadoc) | shipped-as-specified | one code line changed, a `catch` parameter without a use (`EndpointSchemePolicy.java:86`); the pull request says so |
| 10, 11, 12 (tests) | shipped-as-specified | traced by the three-layer read |
| outside the spec: `BffLoginSpecIT` | added | all five realm files define an HS512 and an AES key |

Findings closed: TL-4, TL-6, TL-7, TL-8, TL-11, TL-14, TL-16, TL-17, TL-18, DC-5, DC-22, TF-6, TF-10, TF-13, TF-14, CF-18, CF-20,
CL-18.

## Three-Layer Analysis

- **Dispatch:** one read-only leaf, its own, because merged code of one landing is read in depth.
- **Verdict:** layer 1 clean; layer 2 one thing not shown; layer 3 findings, one major.
- **Re-read by the orchestrator:** L3-1 to L3-5. The confirming rows of the leaf were not re-read and are leads.

### Layer 1 — Specified

**Layer 1 verdict:** clean. Every changed file belongs to a deliverable or to the repair of `BffLoginSpecIT`.

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence (file:line) |
|---------|-------|---------|----------------------|
| L2-1 | The "Done when" of deliverable 1 asks that the gate fails without the tests of one class. The pull request shows one combined run without the 30 test classes that name any of the four | not shown by reading | `token-sheriff-client/pom.xml:296`, body of #1121 |

**Layer 2 verdict:** findings — 1, not a defect of the product

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `RefreshPathCoverageGuardTest.java:89-90`; same claim `token-sheriff-client/pom.xml:343-347` | A change that drops tests of `TokenEndpointClient` | The class is exempted from the gate because it "decides nothing about a refresh". It does: it decides whether an answer is a rejected credential, a refused scope, sent again with a nonce, or already redeemed (`TokenEndpointClient.java:311-330, 574-597`), and `RefreshFlow.java:485-492` sorts by these types. Only the limit for the whole module guards it, and that one runs as a local diagnostic | major (test gate, no fault of the product) |
| L3-2 | `TokenLifecycleManager.java:327-336` | Lost tests of the nested record `Presentable` | the gate does not count a nested class, and the guard does not ask for it | minor |
| L3-3 | `token-sheriff-client/pom.xml:315` | — | the comment names `RedeemedResponseException` as an implementor of `RedeemedRefreshFailure`; it extends `TransportException` only | info |
| L3-4 | `doc/client/specification/token-handling.adoc:153-157` | — | one cause of CLIENT-112 is missing: a success answer that was read and refused and names a refresh token | info |
| L3-5 | `AGENTS.md:133` | — | says "five refresh-path classes"; the gate has 19 entries | info |

**Layer 3 not shown by reading:** whether every mutant of the report is caught (needs runs); whether `TokenEndpointClient` meets the
floors of the gate today; whether an issuer or `azp` comparison without case would fail a test.

**Layer 3 verdict:** findings — 5

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| epic | at most 100 changed files | conforms | 91 |
| AGENTS.md § Tests | test class of at most 500 lines, or the body says why | conforms | the body names the three that grew |
| spec, Sonar note | fix the findings of changed files, name the ones left | conforms | the body names the two `catch` parameters |
| AGENTS.md § Working Rules | ask before adding a dependency | conforms | none added |
| AGENTS.md § Pre-Commit Validation | the integration-test command succeeds | deviates | green locally at `7ed4e483`, not at the last head (host ports dead); the user accepted the CI run |

## Minors kept here (no deliverable)

L3-2 to L3-4. From the landing: old review labels (M8, H8, "deliverable 9") in test classes of the client; a double of its own in
`TokenLifecycleManagerApplyRefreshTest` that keeps the token only; no Keycloak log in the CI artifact of the integration tests.

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- `BffLoginSpecIT`: the realm files had no HS512 key, Keycloak creates one on first use, and two first requests at once create two.
  It had thrown #1115 and #1120 out of the merge queue as well.
- Ports 1090 and 1443: the cause is a stale DNAT rule in the Docker VM that stays when a stack is stopped.
- The Dependabot update run for `glob` is red on `main` (53317165319), not caused by this change (PLAN-14).

## Routing and Merge Behavior

- Review: 0 open threads (re-read). Four findings in a review body (re-read); "handled" comes from the landing. No CodeRabbit review
  covers the last two commits (`92d2b1c7`, `9dd9fd3c`, Javadoc and documents).
- CI: Maven Build, Integration Tests, End-to-End Tests and Scorecard are green on `main` at `61e9f66a`.
- Merge: queue.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] message archived, plan and row archived
- [x] epic.md, `findings-disposition.md` and `open-decisions.md` reconciled

## Follow-Ups

Profile `default`: nothing is staged without the operator's word.

- L3-1 (major): PLAN-13, deliverable 8, on the operator's word of 2027-01-02.
- L3-5: note of PLAN-03 (deliverable 21).
- Minors: kept in this record.
