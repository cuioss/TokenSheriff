# PLAN-17: JWKS rotation publish rule and readiness state

epic: client-framework-aspects
workstream: WS-06

> Staged plan spec — one shippable unit of work, ready for `/plan-marshall` hand-off.
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no
> brief, so every per-plan carry is authored here and nowhere else.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and
> hand-off contract.

## Objective

Make `HttpJwksLoader`'s opt-in unknown-kid refresh install a fetched key set when it adds at least one key
id to the key ids captured when the window was claimed, instead of only when it holds the kid that
triggered the refresh. Today a caller presenting an invented kid claims the window and makes the loader
discard a genuine rotation, delaying pickup by up to a window or a refresh interval. Also expose, through
`IssuerStatusView`, whether an issuer's key set was ever loaded and when it last loaded successfully, so a
readiness probe can tell "still loading" from "loaded but now stale". Together these let API Sheriff delete
its ~1,040-line `RetryingJwksLoader` wrapper.

## Deliverables

1. **Comparison-basis install rule for the unknown-kid fetch.** When the window is claimed, capture the
   basis: the key ids of the installed key set plus those of any retired key set still inside its grace
   period. Install the fetched set exactly when it loaded, its key ids include at least one id the basis
   lacks, and the installed set has not changed since the claim. Discard a set that only repeats or drops
   basis ids, a set holding no key id, and a set fetched after the installed set moved. The kid that
   triggered the fetch plays no part in the decision. Keep the existing window claim, in-flight guard,
   commit step, retired-key-set grace handling, discard logging and non-counting of discarded fetches
   unchanged. Replace the `DISCARD_KID_ABSENT` reason with reasons naming the new discard cases.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **Non-fetching load-state view on `IssuerStatusView`.** Add accessors answering, without any I/O:
   whether a key set has ever been installed for the issuer, and the instant of the last successful load
   (empty when never loaded). Source them from the loader state that already exists
   (`HttpJwksLoader.lastSuccessfulLoad`) through a narrow interface the view reads; a file or in-memory
   loader answers with its own load outcome. `loaderStatus()` keeps its exact meaning. Expose no URL, host,
   key id or key material through the new accessors.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
3. **Quarkus JWKS health check reads the split.** `JwksEndpointHealthCheck` reports a never-loaded issuer
   and a loaded-but-degraded issuer as two distinct data values, without changing its UP/DOWN verdict rule.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-core
   - Persona: implementer
4. **Tests.** Port the adversarial legs of API Sheriff's
   `api-sheriff/src/test/java/de/cuioss/sheriff/gateway/auth/RetryingJwksLoaderTest.java` (read it in the
   API-Sheriff repository at `4c7507cb`): a flood of unknown kids inside one window; a spray of invented
   kids followed by a genuine rotation, which must be installed; concurrent triggers; a fetched set that
   drops ids; a set that only brings back retired ids; the installed set moving between claim and
   install. Add tests for the never-loaded / loaded / degraded readings of the new view and the health
   check data.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Decision record and documentation.** A new ADR that supersedes ADR-0030's install rule (allocate the
   next free number at write time; amend ADR-0030's status to name its successor). Update the validation
   requirements and specification passages describing the unknown-kid refresh and issuer status, the
   `HttpJwksLoader` class Javadoc, the changed discard reasons in `doc/LogMessages.adoc`, and the
   test-mapping rows.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, plan-marshall:manage-adr
   - Persona: documenter

**Done when:**

- A test where invented kids claim the window and the next fetch returns a genuine rotation fails at
  `6faf79a5` and passes after: the rotation's key set is installed.
- The existing unknown-kid, initial-load-retry, re-discovery and staleness tests hold at `6faf79a5` and
  after, unchanged except for the discard-reason name.
- `IssuerStatusView` distinguishes never-loaded from loaded-and-degraded, proven by a test that fails at
  `6faf79a5`.
- `./mvnw -pl token-sheriff-validation,token-sheriff-quarkus-parent/token-sheriff-validation-quarkus -am verify`
  is green.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Security first: no change may let a fetched key set be installed on fewer conditions than today except
  the dropped kid-holding condition, and the rule must stay deterministic under concurrency.
- The unknown-kid refresh stays opt-in; with it off, loader behaviour is byte-for-byte unchanged.
- Additive public API only; `LoaderStatus` keeps its four values and meanings.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: the unknown-kid fetch installs the fetched key set "only when it holds the requested key id", and discards it otherwise with reason `DISCARD_KID_ABSENT` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java` § class Javadoc (lines 92-108) and `fetchForUnknownKid` (line ~992).
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: base 42f5d9ec: kid-holding install rule and DISCARD_KID_ABSENT present; replaced at 0b06d067 (HJL:199-202)
- OBSERVED: ADR-0030 records that install rule — read at `doc/adr/0030-An_opt-in_unknown-kid_refresh_claims_one_window_per_loader_and_installs_only_a_key_set_holding_the_kid.adoc` § title.
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: ADR-0030 title states the kid-holding rule; superseded by ADR-0032 at 0b06d067
- OBSERVED: `getKeyInfo` already consults the installed and the retired key sets — read at `HttpJwksLoader.java` § `getKeyInfo` (lines 829-851).
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: getKeyInfo consulted installed and retired sets at base; shared cutoff helper now HJL:868-878
- OBSERVED: the loader tracks the instant of the last successful load in a private field and does not expose it — read at `HttpJwksLoader.java` § `lastSuccessfulLoad` (line 249).
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: lastSuccessfulLoad was private at base; now exposed HJL:1116,1128
- OBSERVED: `LoaderStatus` has `OK`, `ERROR`, `LOADING`, `UNDEFINED`; a stale-degraded loader reports `UNDEFINED` like a never-loaded one — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/LoaderStatus.java` and `HttpJwksLoader.java` § `degradeIfStale`.
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: LoaderStatus four values unchanged; stale degrade sets UNDEFINED (also counted as loading at JEHC:170)
- OBSERVED: `IssuerStatusView` exposes only `issuerIdentifier()`, `jwksType()` and `loaderStatus()` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerStatusView.java`.
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: IssuerStatusView had three accessors at base; two load-state accessors added (86-98)
- OBSERVED (consumer side): API Sheriff's wrapper publishes when the fetched key ids include one the claim-time basis lacks, and its PLAN-34 dropped the 0.9.10 knob because the kid-holding rule can be abused with invented kids — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/auth/RetryingJwksLoader.java` § `RefreshBasis` (lines 220-262) and API-Sheriff PR #663 body.
  - verdict: corroborated | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: consumer-side API Sheriff RefreshBasis rule; implemented as basis = installed plus retired-in-grace ids
- HYPOTHESIS: the in-flight guard and the generation check already make "installed set unchanged since the claim" decidable without a new lock — confirm/refute at `HttpJwksLoader.java` § `scheduleUnknownKidRefresh` and the commit step (verify-at-outline).
  - verdict: contradicted | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: no | evidence: initial load installs without fetchInFlight (HJL:534), so an identity re-check under lifecycleLock was added (HJL:1198)
- HYPOTHESIS: `JwksEndpointHealthCheck` reads `IssuerStatusView` (not the loader directly) — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/health/JwksEndpointHealthCheck.java` § `call` (verify-at-outline).
  - verdict: contradicted | checked_at: 0b06d067 | by: client-framework-aspects/analyze | rescoped: no | evidence: configured issuers read IssuerConfig.getJwksLoader() (JEHC:255,265); the view only on the external-validator path (288-289)

## Expected Surface

- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerStatusView.java`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/JwksLoader.java` — only if the load-state accessor is added to the loader interface (verify-at-outline)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java` — discard reasons may live here or in the loader (verify-at-outline)
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/http/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/health/JwksEndpointHealthCheck.java`
- OBSERVED: `doc/adr/`
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `doc/LogMessages.adoc` [append]
- OBSERVED: `doc/developer/test-impl-mapping.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Sequencing note: the security item of release 0.9.11; it touches only `token-sheriff-validation` (`jwks/http`, `commons/transport`), so it may run beside PLAN-14 (the two declare 4 shared documentation files; the operator accepted that on 2026-12-07). Transferred 2026-12-07 from `consumer-seams-0-9-11` PLAN-01.
- Overlaps with: PLAN-18 and PLAN-19 only through appends to `doc/developer/test-impl-mapping.adoc`.
- Adjacent to: PLAN-16 deliverable 1 touches `ADR-0017` and the validation
  architecture docs, not `HttpJwksLoader`; no shared file expected.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-17-jwks-rotation-publish-rule-and-readiness.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
