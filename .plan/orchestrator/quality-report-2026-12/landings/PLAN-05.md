# Landing Analysis: PLAN-05 — Client: token endpoint, client keys, ID token checks, token store and userinfo

epic: quality-report-2026-12
workstream: WS-02
pr: #1100 (merged 2026-12-29 as `ce47fb3f`), #1107 (merged 2026-12-30 as `3ce1238f`)

> Written by the `analyze` pass of 2026-12-30 from the landing message `rb-05-client-token-endpoint-and-store-001.md`, two
> read-only reviews and the orchestrator's own re-read. By reading, at `150d7497`: no build, no test run.

## Deliverable Fidelity vs Spec

All 28 deliverables are built, 1 to 20 in #1100 (84 files), 21 to 28 in #1107 (44 files). Every one traces to code and to a
test or document. No file of either diff is unexplained. The defaults of `open-decisions.md` were taken for every open choice.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 to 5 (part A) | shipped-as-specified | `TokenEndpointClient`, `DpopNonceStore`, `RedeemedResponseException`, `BackChannelHttp.sanitised` |
| 6 to 10 (part B) | shipped-as-specified | `DpopProofGenerator`, `PrivateKeyJwtAuth`; key and value tests |
| 11 to 13 (part C) | shipped-as-specified | documents; no promise "at rest" left |
| 14, 15 (part D) | shipped-as-specified | `AccessTokenHash`; `IdTokenContent.getSignatureAlgorithm` (VALIDATION-10.6) |
| 16 to 20 (part E) | shipped-as-specified | `StoredToken`, `TokenLifecycleManager`; the pin of 20 existed before |
| 21 to 24 (part F) | shipped-as-specified | `UserInfoClient`, `UserInfoResponse`, `ProviderAnswerLimits` |
| 25 to 28 (part G) | shipped-as-specified | `StepUpResultVerifier`, `ChallengeLexer`, `StepUpChallengeParser` |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf per pull request; each is a landing of its own size. The orchestrator re-read the points
  below at their lines.
- **Layer 1 (specified):** finding — 1. The Done-when of deliverable 20 asked for a sentence that is wrong (L3-1).
- **Layer 2 (implemented):** finding — 1. Two Javadoc sentences did not follow deliverable 4 (L2-1).
- **Layer 3 (correct):** no defect in the new code. One older gap found beside it (L3-2).

| Id | File:line | What | Severity |
|----|-----------|------|----------|
| L3-1 | `TokenLifecycleManager.java:478` | The Javadoc of `needsRefresh` says `false` only when no token is held. A held token far from its expiry gives `false` too | minor |
| L2-1 | `TokenLifecycleManager.java:106`, `RefreshRedemption.java:124` | "Unparseable" is named as the only case with unknown rotation; a parsed and refused answer without a refresh token is one too | minor |
| L3-2 | `BackChannelHttp.java:348` | Older than this plan. The exception for a malformed endpoint URL chains the JDK's own, whose message quotes the raw URL. A discovery document could put control characters into a log that prints the cause | minor |

**Layer 3 not shown by reading:** that Keycloak takes the issuer as audience of the assertion, that each new test fails at the
old commit, the deadline half of deliverable 18. The message reports runs for the first two.

## Minors kept here (no deliverable)

| Finding | Severity |
|---------|----------|
| CLIENT-12 says a leading minus sign is refused; `max_age=-0` reads as 0, the strictest value | info |
| An `at_hash` that cannot be checked logs WARN 126 only, not 125 as the note asked; documented | info |
| `TokenBuilder.createIdToken(DecodedJwt)` has test callers only | info |
| A repeated `DPoP-Nonce` header is read from its first line, at both endpoints | info |
| `UserInfoClient.parse` catches the exceptions DSL-JSON declares, not every unchecked one | info |

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- Host port 1090 of the build machine has been dead since its restart on 2026-12-30, so the integration-test command could not run at
  the head of #1107. The operator decided to merge on the green run in CI (as the message reports).
- The browser suite is unstable: one drop out of the merge queue and one failed run, both on a screenshot; green on the rerun.

## Routing and Merge Behavior

- Review: 0 open threads at both. Two findings in review bodies of #1100, handled as the message says; not re-verified, because
  the gate keeps no dispositions.
- CI: both merged through the queue. Sonar: the message says 0 open new findings; not re-read.

## Reconciliation Actions

- [x] row `status`, `pr`, `landing` and `plan_marshall_plan_id` stamped; message and plan archived
- [x] `findings-disposition.md`: 36 findings fixed; `epic.md` reconciled
- [x] staged specs re-read where they cite a changed file

## Follow-Ups

- PLAN-09 (note): L3-1, L2-1 and the sentence of CLIENT-12.
- For a client follow-up plan, on the operator's word: reading members by name instead of by hash (`hashMatch = false`) in the
  PAR answer, the provider document, `cnf` and the answers where a single foreign name is still bound; revoking the refresh
  token of a refused code exchange; the `at_hash` check in `SessionRefreshCoordinator.java:336`; L3-2; and SD-7.
- Open choices, documented as limits: the export of a started login (SB-5), `dpop_jkt` (SB-6), the name `ParsedBearerChallenge`.
- Hand-off to API Sheriff, Audit Notary and the NiFi extensions: section "What a consumer can notice" of the archived message.
