# Landing Analysis: PLAN-01 — Client login flow: provider binding, refusals, answer limits and step-up

epic: quality-report-2026-12
workstream: WS-02
pr: #1095 (merged 2026-12-29 as `b3afb108`)

> Written by the `analyze` pass of 2026-12-29 from the landing message `rb-01-client-login-flow-001.md`, one read-only
> leaf over the merged code, and the orchestrator's own re-read at `3d3ae043`. By reading: no build, no test run.

## Deliverable Fidelity vs Spec

18 of 22 deliverables landed, in one pull request of 98 files. Part F (deliverables 19 to 22) was left out at the limit of
100 files, as the spec asks, and is now part G of PLAN-05.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 to 4 (part A: issuer of tokens, callback, provider document; the text on mix-up) | shipped-as-specified | `ProviderBinding`, `FlowContext`, `RevocationClient.java:166`; `ProviderBindingTest`; CLIENT-40 |
| 5 to 7 (part B: length of `state`/`nonce`, callback parser tests, fixtures) | shipped-as-specified | test classes of the flow package, `ClientFixtures` |
| 8 to 11 (part C: `openid`, typed missing ID token, `toString`, WARN records) | shipped-as-specified | WARN 121 to 125 in `ClientLogMessages`. SD-7 is logged, not counted |
| 12 to 16 (part D: answer limits, fixed texts, nesting, nonce resend, PAR tests) | shipped-modified | `JsonShapeScan` is a strict RFC 8259 scan instead of a bracket count, which review showed can be passed; CLIENT-41 |
| 17 to 18 (part E: issuer, redirect URI, secret) | shipped-as-specified | `ClientConfiguration`, `ClientConfigurationUrlAndSecretTest` |
| 19 to 22 (part F: step-up and scope challenges; CF-12, SB-8, TF-11, CF-11, CF-26) | dropped, moved | PLAN-05 part G, deliverables 25 to 28 |

## Three-Layer Analysis

- **Dispatch:** one read-only leaf for this landing — reason: 98 files of security code, and one landing's read must not
  share context with another's.
- **Verdict:** layer 1 findings (1 info); layer 2 findings (1 minor, 2 info); layer 3 findings (1 minor, 5 info). No blocker and
  no major.
- **Re-read by the orchestrator:** L1-1, L2-1, L3-1 to L3-6 at their lines. L2-2 was checked with a search for zero and
  negative limits in the tests (none found). L2-3 is an unverified lead: the binding call was read, the absence of a test
  was not checked again.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 (info) | The 32 KiB string limit does not help a plain JWT above 8 KiB: the validator's own limit still refuses it unless it is configured too | checked | confirms | `ParserConfig.java:87` (8 * 1024) |

**Layer 1 verdict:** findings — 1

### Layer 2 — Implemented

Every one of deliverables 1 to 18 traces to code and to a test; no file of the diff is unexplained.

| Finding | Code trace | Unborne claim or missing test | Verdict |
|---------|------------|-------------------------------|---------|
| L2-1 (minor) | `TokenSheriffClientProducer.java:213` | The message says a Quarkus application without a secret "no longer starts". Its start check reads only the discovery cache and the resources, so a plain client application starts and fails at first use. A BFF application is refused at start, and was before | checked |
| L2-2 (info) | `ClientConfiguration.java:524-525` | No test sets a limit of zero or below | checked |
| L2-3 (info) | `AuthorizationCodeFlow.java:348` | No test hands a foreign provider document to the pushed or step-up start | not_shown_by_reading |

**Layer 2 verdict:** findings — 3

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `DiscoveryResolver.java:222-227`; `CachingDiscoveryResolver.java:104`; `retrieval-flow.adoc:645`; `LogMessages.adoc:246` | a discovery document that nests too deep | refused without a log record, and three documents still count thirteen refusals of which eight are silent (now fourteen and nine) | minor |
| L3-2 | `TokenSheriffClientProducer.java:405-412`, `BffConfigMapper.java:333-338` | none | two checks for a missing secret can no longer be reached | info |
| L3-3 | `BackChannelHttp.java:674` | an answer with ill-formed UTF-8 | decoded with replacement characters before the strict scan, so it is accepted although CLIENT-41 says it is refused | info |
| L3-4 | `TokenEndpointClient.java:686, 697` | a duplicate member, an unknown `token_type` | the message still quotes the provider's text, sanitised | info |
| L3-5 | `BackChannelHttp.java:356, 380` | repeated calls to a refused address | WARN 121 and 122 are not rate-limited | info |
| L3-6 | `BackChannelHttp.java:292` | none | the form of `validatedHandler` with two arguments has only test callers | info |

**Layer 3 not shown by reading:** the `verify` build, the tests and the mutation proof.

**Layer 3 verdict:** findings — 6

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| AGENTS.md | a grown test class stays at or under 500 lines | deviates | `AuthorizationCodeFlowTest` has 643 lines; it was above 500 before |
| AGENTS.md | no unused code | deviates | L3-2, L3-6 |
| Spec | at most 100 changed files | conforms | 98 |
| Spec | build, tests and Sonar green | not_shown_by_reading | the lane's claim |

## Minors kept here (no deliverable)

L1-1, L2-1 to L2-3 and L3-1 to L3-6 above, and from the message:

| Finding | Severity | File:line |
|---------|----------|-----------|
| The end-session redirect is not bound to the provider, and a refused binding reads like a failed revocation (SB-2, owned by PLAN-10 #25) | info | `LogoutStep.java:138-170` |
| The overloads that take an endpoint as a string have no provider binding | info | `UserInfoClient`, `ParClient`, `TokenEndpointClient`, `RevocationClient` |
| No test compares WARN 100 to 125 with the catalogue | info | `ClientLogMessagesIdentifierTest` |
| The WARN of a refused `iss` is not rate-limited; the limiter for `state` keeps no count of what it dropped | info | `CallbackHandler`, `AuthorizationCodeFlow` |
| Any 2xx answer with a `request_uri` is accepted; RFC 9126 names 201 | info | `ParClient` |
| With `allowInsecureHttp`, an `http` redirect URI to any host is accepted | info | `ClientConfiguration` |
| `java:S5738` left in a test | info | `TokenSheriffClientProducerTest` |

## Metrics and Anomalies

- Tokens: unknown. The runbook lane does not observe them; `inbox landing-check` therefore reports `complete: false`.
- Duration: not recorded.
- Anomalies: the kernel killed two `verify -Ppre-commit` and three native-image builds for memory; builds waited 15 to 70
  minutes in the queue; one push started no workflow run, and an empty commit started them.

## Routing and Merge Behavior

- Review: re-read on 2026-12-29: 0 unresolved threads and 4 findings in review bodies, as the message says. The handled
  count (4) is **not re-verified**: the dispositions are not kept. The message says no reviewer saw the merge commit `e432b9aa`, and
  the security read did not cover `6f1b672f` (strict UTF-8).
- CI/merge: merged through the merge queue, no conflict.
- Halt-answer provenance: none; the run asked no question.
- Sonar: the message says 0. The re-read is `undecidable` (`head_revision_unavailable`), so the figure is unknown here.

## Reconciliation Actions

- [x] row `status`, `pr`, `landing` and `plan_marshall_plan_id` stamped
- [x] epic.md, `findings-disposition.md` and `open-decisions.md` reconciled
- [x] part F moved to PLAN-05
- [x] resume anchor updated, `queue-view.md` regenerated

## Follow-Ups

Routed under `standards/plan-profiles/default.md`: no new plan without the operator's word; minor and info findings stay
here.

- Part F: folded into PLAN-05 as part G (same component, about 14 more files).
- For the operator: confirm the limits of CLIENT-41 (128 KiB and 32 KiB), and say whether SD-7 should also count in
  `SecurityEventCounter`.
