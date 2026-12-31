# Landing Analysis: PLAN-04 — Validation: key loading and configuration

epic: quality-report-2026-12
workstream: WS-01
pr: #1114 (merged 2026-12-31T07:11:51Z as `656295c9`, 70 files), #1115 (merged 2026-12-31T12:53:37Z as `8696934d`, 73 files)

> Written by the `analyze` pass of 2026-12-31 from the landing message `rb-04-validation-key-loading-and-configuration-001.md`,
> the provider's state of the two pull requests and of `main`, and a three-layer read of the two merge commits. By
> reading: no build, no test run. The session that ran the plan also wrote this record; the three-layer read was made by
> a leaf of its own.

## Deliverable Fidelity vs Spec

All 34 deliverables are built (landing message). Not every one is traced to a test that can fail: the leaf did not read
several test files.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 to 19 (#1114) | shipped-as-specified | three-layer read of `656295c9` |
| 20 to 34 (#1115) | shipped-as-specified | three-layer read of `8696934d`; the Quarkus samples of deliverable 20 came with `faa2117f` (PLAN-12) |
| 5 (deadline, discovery included) | shipped-as-specified | `HttpWellKnownResolver.java:251-252`; no test stalls a discovery answer (L2-1) |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf, its own, because about 140 files of one landing are read in depth.
- **Verdict:** layer 1 clean as corrected by the spec's notes; layer 2 findings; layer 3 findings, minor and info only. No
  blocker and no major by reading.
- **Re-read by the orchestrator:** L2-1, L2-2, L3-1, L3-2. The other rows are the leaf's and are leads.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | The text of deliverable 5 includes discovery, its "Done when" asks only for the stall of the initial load and the refresh | lead | refutes | spec, part B |

**Layer 1 verdict:** findings — 1 (info)

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence (file:line) |
|---------|-------|---------|----------------------|
| L2-1 | The discovery deadline has no test: a return to the unbounded call would fail nothing | checked | `HttpWellKnownResolver.java:251-252`; no stall in any discovery test |
| L2-2 | `requireDistinctIdentifiers` is new public API, missing from the landing's API list and without a requirement id | checked | `IssuerConfigCache.java:114`; no match under `doc/` |
| L2-3 | The landing's list of finding ids omits TB-8 and TB-15, which deliverables 8 and 9 meet | lead | spec, part B |

**Layer 2 verdict:** findings — 3 (minor)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `ExpirationValidator.java:112, 143, 178` | a token not valid yet, too old, or issued in the future | the exception message carries the token's `nbf` or `iat`; the landing said messages carry no claim content | info |
| L3-2 | `AccessTokenRequest.java:84` | a request method with a line break | `toString()` appends it as it is, header names are sanitised | info |

**Layer 3 not shown by reading:** the "fails at `04ecda64`" halves of the "Done when", and every test run.

**Layer 3 verdict:** findings — 2 (info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec, Standing Constraints | a new public API is named and gets a requirement id | deviates | L2-2 |
| AGENTS.md § Pre-Commit Validation | the integration-test command succeeds | deviates | no local run behind either pull request; CI's runs accepted by the operator |
| AGENTS.md § Essential Build Commands | Java 21 only in the validation module | conforms | by reading |
| AGENTS.md § Working Rules | no new dependency | conforms | no `pom.xml` in either commit |
| spec, Standing Constraints | at most 100 changed files per pull request | conforms | 70 and 73 |

## Minors kept here (no deliverable)

L2-1, L2-2 (minor), L1-1, L2-3, L3-1, L3-2 (info). Further leads of the leaf, not re-read: the level check of log records
reads only the first record of a statement; `jwt_errors.json` of the benchmark fixtures still names a removed event type;
records `MapRepresentation` and `JwtHeader` keep a generated `toString()`. Residue of the landing: the two documents of
PLAN-08 that cite RFC 7519 for `sub`; test classes above 500 lines; `java:S7467` cannot be met with `_` in the Java 21
module.

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- `BffLoginSpecIT.shouldStartLoginAtIdentityProvider` failed once on #1114 and once in the merge queue of #1115. The cause
  is not read further.
- The merge queue removed #1115 once although its check had succeeded (GitHub read it as in progress two seconds later).

## Routing and Merge Behavior

- Review: 0 open threads on both (re-read). Body findings: 2 on #1114 (re-read), 0 on #1115; "handled 2" is not
  re-verified, no disposition record survives.
- CI: all four runs on `main` at `8696934d` are green.
- Merge: queue; #1115 three times (test failure, status race, merged).
- Sonar: 0 open at the merge head (landing); re-read undecidable, the head branches are deleted.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] message archived, plan and row archived
- [x] epic.md and `findings-disposition.md` reconciled

## Follow-Ups

Profile `default`: nothing is staged without the operator's word.

- Consumer-visible behaviour of the two merges is in the landing message; API Sheriff, Audit Notary and the NiFi
  extensions take it with the next release.
- Minors: kept in this record.
