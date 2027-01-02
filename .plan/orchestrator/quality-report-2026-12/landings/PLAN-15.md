# Landing Analysis: PLAN-15 — The open Dependabot pull requests

epic: quality-report-2026-12
workstream: WS-05
pr: #1120 (merged 2027-01-02T19:26:08Z as `16778015`, 8 files)

> Written by the `analyze` pass of 2027-01-02 from the landing message `rb-15-dependabot-pull-requests-001.md`, the provider's
> state of the pull request and of `main`, and a three-layer read of `16778015`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 (`dsl-json` 2.2.0) | shipped-as-specified | 2.2.0 in all three places (`token-sheriff-client/pom.xml:23`, `token-sheriff-validation/pom.xml:101, 231`); one reader and one hash in `ProviderAnswerLimits.duplicateTopLevelMember`; repeats by name, by escaped name and by hash refused at the token, error and userinfo answer; rows and behaviour changes listed in the pull request |
| 2 (other Dependabot pull requests) | shipped-as-specified | #1118 was the only one and is closed; none is open (read again) |

No finding of the quality report belonged to this plan.

## Three-Layer Analysis

- **Dispatch:** none. The change has 8 files, so the orchestrator read all of it.
- **Layer 1 — Specified:** clean. Every changed file belongs to deliverable 1. The sentence and the test on an escaped `alg` in the JWT
  header go slightly past the spec and pin what the new version does.
- **Layer 2 — Implemented:** clean, one thing not shown by reading: that the converters 2.2.0 generates call `fillName()` only. The run
  reports it from the generated code; the tests with a colliding name would fail otherwise.
- **Layer 3 — Correct:** no defect in the change. Five places it left as they were, all older than this plan:

| Id | File:line | What | Severity |
|----|-----------|------|----------|
| L3-1 | `NonValidatingJwtParser.java:591`, `JwksParser.java:92, 110` | A JWT header whose JSON is broken inside a member nobody reads is accepted; the run measured it (702 of its broken headers). It reports the same of the key set, which was not checked here. RFC 7515 section 5.2 and RFC 7519 section 7.2 ask for completely valid JSON. No forged token gets through: the signature covers the bytes. The client has such a check (`JsonShapeScan`), the validation module has none | minor |
| L3-2 | `WellKnownConfigurationConverter.java:195-204` | Looks for "Digits buffer limit exceeded", which the library never writes. A discovery document with an over-long number is refused either way, but logged as a plain parse failure and not counted as a security event | minor |
| L3-3 | `ParClient.java:185-215` | The pushed authorization answer is the only one of the four the client reads as an OAuth answer without the check for repeated members | minor |
| L3-4 | `ProviderAnswerLimits.java:186-200`, `token-handling.adoc:67-70` | True today, but wrong once PLAN-13 binds by name | note for PLAN-13 |
| L3-5 | thread of #1120 | Sourcery marks its comment as addressed by a check that does not exist. The reply in the thread says so correctly | info |

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| a red test is named before it is changed | conforms | table in the pull request |
| what the new version accepts goes to the operator | conforms | asked before the merge, accepted |
| test class of at most 500 lines, or the body says why | conforms | the body names `NonValidatingJwtParserTest` |
| no new dependency | conforms | one version raised |
| integration tests green | conforms | locally and in CI at `9566c15e`, as the landing reports |

## What a Consumer Can Notice

For the hand-off to API Sheriff, Audit Notary and the NiFi extensions; the full list is in the archived message.

- A member name written with an escape is read as its plain form, everywhere. Where repeats are not checked, the last one wins.
- Refused now: an `expires_in` above 64 bits, an exponent above the `int` range, an illegal escape in a member name of a JWT header
  or a key set.

## Metrics and Anomalies

- Tokens: unknown, the lane does not observe them.
- The queue dropped #1120 three times because of `BffLoginSpecIT`; #1121 repaired it. It merged at the fourth try.
- `BackChannelHostnameVerificationTest.shouldRefuseSanMismatchByDefault` failed once in CI. #1127 (open) repairs it, outside this epic.

## Routing and Merge Behavior

- Review: one thread, resolved (re-read). No reviewer saw the last two commits; both only merge `main`.
- CI: Maven Build, Integration Tests, End-to-End Tests and Scorecard are green on `main` at `16778015` and at `accc1c96` (#1125).
- Sonar: 34 open issues on `main`, as before. Alert 151 (`glob`) is fixed by #1125; alert 146 (`jjwt`) is the only open one.

## Reconciliation Actions

- [x] row `status` → `shipped`, `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] message archived, plan and row archived
- [x] epic.md and the notes of PLAN-03, 08, 10 and 13 reconciled; `findings-disposition.md` needs no change

## Follow-Ups

Profile `default`: nothing is staged without the operator's word.

- L3-1: put to the operator with `handle-open` (epic.md, Open Defects).
- L3-2: note of PLAN-08. L3-3 and L3-4: notes of PLAN-13.
