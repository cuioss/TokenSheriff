# Landing Analysis: PLAN-06 — Keys, DPoP proofs, JWE and the access-token cache

epic: quality-report-2026-12
workstream: WS-01
pr: #1122 (merged 2027-01-02T16:17:35Z as `947c391b`, 79 files)

> Written by the `analyze` pass of 2027-01-02 from the landing message `rb-06-validation-keys-dpop-jwe-001.md`, the provider's
> state of the pull request and of `main`, and a three-layer read of `947c391b`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

All 21 deliverables trace to code, and all but the two documentation ones (10, 15) to a test.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1, 2 (coordinates, unusable keys) | shipped-as-specified | `JwkKeyHandler.java:192, 216`, `KeyProcessor.java:170`; `UnusableKeyRefusalTest` |
| 3 (limits for a `Jwks` object) | shipped-as-specified | `JwksParser.java:154`; see L2-1 |
| 4 to 7 (DPoP proof) | shipped-as-specified | `DpopProofValidator.java:282-306, 342, 374, 426-447, 637, 711`; `DpopProofRefusalTest`, `DpopConfirmationClaimTest` |
| 8 (retention of a `jti`) | shipped-as-specified | `TokenValidator.java:444`; the wiring is not tested (L2-2) |
| 9, 10 (replay store) | shipped-as-specified | `DpopReplayProtection.java:118`; `doc/validation/requirements.adoc:470-480` |
| 11 to 14 (JWE) | shipped-as-specified | `JweDecryptionConfig.java:83, 216`, `JweDecryptor.java:100, 200, 621`; `JweDecryptorRefusalTest` |
| 15 (decryption document) | shipped-modified | the spec's "order of the property names" is not guaranteed; documented as the first key the configuration reports |
| 16 to 18 (`use`, `alg`, private member) | shipped-as-specified | `KeyProcessor.java:81, 86`, `TokenSignatureValidator.java:328`; see L3-1, L3-2 |
| 19 (key check on a cache hit) | shipped-as-specified | `AccessTokenCache.java:254`; `CachedTokenSigningKeyTest` |
| 20, 21 (large `exp`, shutdown test) | shipped-as-specified | `ValidationContext.java:156`, `AccessTokenCacheTest:774` |

Findings closed: VC-1, VC-3, VC-4, VC-6 to VC-13, VC-16, VC-20, VC-21, VC-22, SA-2, SA-5, SA-7, SA-8, SA-9, SD-2, SD-5, TA-1, TA-3,
TA-5 to TA-8, TA-11, DV-11.

## Three-Layer Analysis

- **Dispatch:** one read-only leaf, its own, because merged code of one landing is read in depth.
- **Verdict:** layer 1 clean; layer 2 two minor findings; layer 3 three minor or informational ones. No blocker, no major.
- **Re-read by the orchestrator:** L2-1, L2-2, L3-1 to L3-3. The confirming rows of the leaf were not re-read and are leads.

### Layer 1 — Specified

**Layer 1 verdict:** clean.

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence (file:line) |
|---------|-------|---------|----------------------|
| L2-1 | The limit of 50 keys now holds for a fetched key set too. A set above it is refused whole: a first load installs nothing, a refresh keeps the old keys. Before, it loaded. Neither the landing's consumer notes nor a document names the limit | checked | `JwksParser.java:52, 169`, `JWKSKeyLoader.java:404-409`, `HttpJwksLoader.java:1419-1427` |
| L2-2 | The test of deliverable 8 calls the static computation only. If `createDpopReplayProtection` went back to the configured time, no test the read found would fail | checked | `TokenValidator.java:432`, `TokenValidatorTest.java:575-582` |

**Layer 2 verdict:** findings — 2, both minor

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `JWKSKeyLoader.java:424`, `TokenSignatureValidator.java:328` | A key set with two entries of the same `kid`, one `RS256`, a later one `PS256`, and an `RS256` token | the later entry wins and its `alg` must match exactly, so the token is refused; the earlier family rule accepted it. Logged as a duplicate `kid` only | minor |
| L3-2 | `JwkPrivateMemberConverter.java:38`, `KeyProcessor.java:81` | A published key with `"d": null` | TokenSheriff-185 says that private key material is published. A false alarm; the key stays usable | minor |
| L3-3 | `DpopProofValidator.java:290-295` | A certificate-bound token at an issuer with DPoP configured | TokenSheriff-183 is written for every request | info |

**Layer 3 not shown by reading:** whether the JDK refuses an RSA exponent of 1 and an Edwards value that is no curve point (a test
asserts the second). The nesting check was read only; the landing reports 6 million forged headers without a bypass.

**Layer 3 verdict:** findings — 3

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| epic | at most 100 changed files | conforms | 79 |
| AGENTS.md § Pre-Commit Validation | pre-commit and integration tests | conforms | the body: 4140 tests of the module, 241 integration tests |
| AGENTS.md § Tests | test class of at most 500 lines, or the body says why | conforms | the body names the six that grew |
| AGENTS.md § Code Standards | remove, do not deprecate | conforms | the old accessors are gone |
| AGENTS.md § Working Rules | ask before adding a dependency | conforms | no POM changed |

## Minors kept here (no deliverable)

L2-1, L2-2, L3-1 to L3-3. From the landing: an unknown member nested tens of thousands of levels deep in a key set overflows in
`skip()` of DSL-JSON (older than this change; only the issuer or the operator controls that text); a malformed string, or a number with
too many digits, still fails a whole key set.

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- An EC coordinate with a leading zero octet was accepted before and is refused now, as RFC 7518 asks.
- An integration run with `--env` is not routed to the build server and runs inside the call.

## Routing and Merge Behavior

- Review: 0 open threads, no finding in a review body (both re-read). CodeRabbit: 7 inline, all fixed. Sourcery refused the size.
  No reviewer saw `b1127fd9` and the merge commit `25c0a743` as a whole.
- CI: Maven Build, Integration Tests, End-to-End Tests and Scorecard are green on `main` at `947c391b`.
- Merge: queue.
- Sonar: none of the 34 open issues on `main` is in `token-sheriff-validation`.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] message archived, plan and row archived
- [x] epic.md, `findings-disposition.md` and `open-decisions.md` reconciled

## Follow-Ups

Profile `default`: nothing is staged without the operator's word. The remedy for the dead host ports is a note of PLAN-03. Minors: kept
in this record.
