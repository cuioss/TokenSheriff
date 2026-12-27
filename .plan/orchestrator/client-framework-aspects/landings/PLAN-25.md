# Landing Analysis: PLAN-25 — The rest of SA-1 and the last unowned leftovers

epic: client-framework-aspects
workstream: WS-11
pr: #1078 (`a6d4fa90`)

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-27 from the inbox message
> `rb-25-token-kind-leftovers-001.md` (sender `rb-25-token-kind-leftovers`, runbook lane, `/land-spec`, model
> `claude-fable-5-2`, plan-marshall 0.1.2339). The message is a lead; every point below names what it was checked against.

## Deliverable Fidelity vs Spec

Checked against git (`git show a6d4fa90`, 58 files, 3252 lines added, 102 removed), the CI abstraction (#1078 `merged`, merge
commit on `origin/main`, overall checks `success`) and a read of the whole production change.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 BFF does not start when bearer endpoints cannot tell the kinds apart | shipped, stricter than the spec | `BearerTokenKindSeparation`; the build finds the places (`TokenSheriffProcessor.findBearerEndpointsWithoutScope`) and hands them over as the bean `BearerEndpointsWithoutScope`; with the switch WARN `TokenSheriffBff-113` |
| 2 `IssuerConfig` refuses settings that can never work | shipped-as-specified | `requireNoNullElement`, `validateExpectedTokenType`; both run for an enabled issuer only |
| 3 Logout token without `typ` | shipped-as-specified | `LogoutEventValidator`, called after the signature in both pipelines and not in the signature-only entry; the two new types in `TokenHeaderValidator` |
| 4 Dev UI | shipped-as-specified | three values in `TokenSheriffDevUIRuntimeService` and in `qwc-jwt-status-config.js` |
| 5 EC keys named `ECDSA` | shipped, premise corrected | `requireEcKey` accepts the name; `signingKeyOf` converts the key, because the JDK refuses to sign with one of that name |

**Surface.** 56 of 58 files lie inside the declared surface. Two documents do not: `doc/adr/0035-…` and
`doc/client/requirements.adoc`. No other plan was in flight.

## Three-Layer Analysis

Read inline by the orchestrator, **by reading, no build, no test run, no write**. No leaf was dispatched.

- **Read at `a6d4fa90`:** the whole production diff (validation, client, both extensions with their deployment modules), the diffs of
  `doc/bff/` and of the validation threat model, `BearerTokenProducer`, `MapRepresentation.getMap`, the two review threads.
- **Not read:** the tests, `doc/validation/requirements.adoc`, `security-settings.adoc`, `test-impl-mapping.adoc`.
- **Verdict:** layer 1 no finding; layer 2 one info; layer 3 no blocker, no major, one medium, three minors. One major found beside
  the plan and not caused by it (see "Beside the Plan").

### Layer 1 — Specified

No finding. The spec's premise of deliverable 5 was incomplete; the lane found it, corrected it and says so.

### Layer 2 — Implemented

- **L2-1 (info): "set" is read strictly.** `expected-token-type=JWT` and an `access-token-required-claims` with only `iss`, `sub`, `aud`,
  `exp` and `iat` do not count as separating, because an ID token carries them. In the spirit of the spec.

### Layer 3 — Correct

- **L3-1 (medium, the lane's residue): the start check reads `@BearerAuth` and `@BearerToken` only.** An injected `JsonWebToken` or
  `Principal` takes a bearer token without a scope (`BearerTokenProducer.produceJsonWebToken`), so in an application that disables the
  audience check and names no list the ID token of a login still passes there, without a message. That is the definition the spec gave.
  BFF-12, the integrator guide, the threat model and the configuration reference name the limit.
- **L3-2 (minor): some places are listed that need no scope** (a helper method under a class-level `@BearerAuth`, the default method of
  an interface whose bean class requires a scope). The error is a refusal too many, never one too few; the guide names the interface case.
- **L3-3 (minor): `expected-token-type=application/ at+jwt`** (a blank after the slash) still builds and matches no token.
- **L3-4 (minor): a `null` element in a list of a disabled issuer** still ends in a bare `NullPointerException`. The spec excluded
  disabled issuers.
- **Checked and closed:** an `events` claim that is no JSON object passes the check without an exception (`getMap` answers empty for any
  other type). The bean creator refuses to start without its parameter, so a build fault does not read as "nothing to check".

### Beside the Plan

- **B-1 (major, predates the plan): `main` builds Java 25 bytecode, so NiFi cannot load the next release.** Found while checking an
  unnamed variable in the diff. `maven.compiler.release` is 25 since #1012 (`4175c255`, 2026-12-21), which removed the pin to 21.
  Class-file version of `TokenValidator`: 65 in 0.9.10, 69 in the 0.9.11 snapshots since 2026-12-22. nifi-extensions compiles with
  release 21 against NiFi 2.13.0, and NiFi builds and ships on Java 21 (all read on 2026-12-27). The epic's watch "Java baseline stays
  21" was therefore false since 2026-12-21, and the `handle-open` run of 2026-12-24 confirmed it wrongly: it checked NiFi and not this
  repository. Moved to Open Defects for the operator's decision.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| Secure by default, relaxation explicit and logged | holds, limit in L3-1 | refusal at start, WARN 113 |
| No new property, no new event type | holds | diff |
| `.github/project.yml` untouched | holds | file list |
| Security review before the merge | lane's claim | four readings, the last without a finding |
| Merge through the queue, checks green, comments resolved | holds | see Metrics for the body findings |

## Metrics and Anomalies

- `total_tokens`: unknown (`landing-check` reports the key as missing).
- Review: `review-gate` read after the merge reports 0 unresolved threads and 6 body findings `undisposed`, because the lane's
  dispositions were arguments of its own call. The lane answered all six in one comment; the orchestrator read the two threads and not
  that comment. No reviewer reviewed `e124e920`, the commit with the fixes: CodeRabbit hit its rate limit, Sourcery declined for size.
- Sonar: the lane claims 0 open findings and 95.5 % coverage of new code. Read on 2026-12-27: `undecidable`
  (`head_revision_unavailable`); the analysed revision `e124e920` is the head the lane names.
- The workflow runs of `a6d4fa90` on `main`: reported green by the lane; not read.
- The machine lacks `libatomic.so.1`, which the Node version of `cui-quarkus-parent` 2.2.1 needs: `npm install` of the validation
  deployment module fails without it. The lane worked around it for its own run and installed nothing.

## Routing and Merge Behavior

One pull request, merged through the merge queue. `main` was merged once before (#1077, no conflict) and did not move again.

## Reconciliation Actions

- Row PLAN-25: `shipped`, `pr=1078`, `landing=landings/PLAN-25.md`, `plan_marshall_plan_id=25-token-kind-leftovers`; row, spec and
  charter WS-11 archived.
- Claims of the spec: the three hypotheses `corroborated`; the claim on the EC key check `corroborated` with the corrected premise.
- `epic.md`: the rest of SA-1 retired; L3-1 and B-1 entered in Open Defects; hand-over entry for PLAN-25; Decisions.
- Inbox: `rb-25-token-kind-leftovers-001.md` archived.

## Follow-Ups

- Operator: B-1 before 0.9.11 is cut; L3-1.
- L3-2 to L3-4 stay in this record; nothing is staged for them.
