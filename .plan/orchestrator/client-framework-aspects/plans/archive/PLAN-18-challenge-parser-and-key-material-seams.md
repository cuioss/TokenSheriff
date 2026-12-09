# PLAN-18: Challenge parser and key-material seams

epic: client-framework-aspects
workstream: WS-06

> Staged plan spec — one shippable unit of work, ready for `/plan-marshall` hand-off.
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no
> brief, so every per-plan carry is authored here and nowhere else.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and
> hand-off contract.

## Objective

Publish three small library APIs whose absence made API Sheriff keep its own copies: a parser that reads a
whole `WWW-Authenticate` field (several header lines, mixed schemes) and returns every Bearer challenge; a
PEM key-pair loader that takes bytes and refuses with a typed reason; and a builder for a publishable public
JWK. Each must be strict by default and additive, so the existing parsers, loader and DPoP members keep
their exact behaviour.

## Deliverables

1. **Multi-challenge `WWW-Authenticate` parsing.** A public parser taking one or more field values and
   returning the Bearer challenges they contain, each with its parameters, under the RFC 9110 §11.6.1
   challenge-list grammar (other schemes are skipped, not refused). Reuse the lexer of the package-private
   `BearerChallengeParams` rather than writing a second one; decide at outline whether that class becomes
   the public type or is wrapped. Add overloads to `StepUpChallengeParser` and
   `InsufficientScopeChallengeParser` that read a parsed challenge, so a caller never re-renders a header
   to re-parse it. Keep both parsers' single-value `parse(String)` contracts exactly as they are, bounds
   included (8 KiB, 64 scopes). Add a `BearerChallenge` builder for RFC 9470
   `insufficient_user_authentication` (`acr_values`, `max_age`) beside the existing `insufficientScope()`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
2. **`PemKeyPairLoader` content overload and typed refusals.** Add `load(byte[] content, KeyPairPolicy)`
   (the `Path` overloads read the bounded file and delegate to it). Refuse through a typed exception that
   extends `IllegalArgumentException` and carries a reason enum — at least: not a regular file, unreadable,
   too large, not ASCII, a required block missing, a block repeated, a block label refused, key type not
   allowed (naming the type, EdDSA included), halves do not match, EC curve not P-256, RSA modulus too
   short. Existing refusal message texts stay available, so current callers matching on them keep working.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
3. **Publishable public JWK.** A public builder producing the JSON object an RP publishes at its
   `jwks_uri`: `kty`, `use`, `alg`, `kid` (defaulting to the RFC 7638 thumbprint through
   `JwkThumbprintUtil`) and the public members from `JwkPublicMembers`, in a stable member order, with a
   guard that refuses any private member (`d`, `p`, `q`, `dp`, `dq`, `qi`, `oth`, `k`). Make the P-256
   curve check reusable instead of private, so a consumer validating a key pair does not copy it.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests.** Several header lines; a Bearer challenge after and before another scheme; two Bearer
   challenges; quoted-string escapes; the existing single-value parser tests staying green; every PEM
   refusal reason from bytes and from a file; the 16 KiB bound on both paths; JWK member order, thumbprint
   `kid`, and the private-member guard for RSA and EC keys.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
5. **Requirements and documentation.** New requirement ids (take the next free ids at write time, never
   assumed) in `doc/client/requirements.adoc` for the three seams; the step-up section of
   `doc/client/specification/step-up-and-logout.adoc` for the multi-challenge path; test-mapping rows.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- A test parsing two `WWW-Authenticate` lines (`Basic ...`, then `Bearer error="insufficient_user_authentication", acr_values="mfa"`) into one Bearer challenge fails at `6faf79a5` and passes after.
- `PemKeyPairLoader.load(byte[], KeyPairPolicy)` and its typed reasons are covered by tests that fail at
  `6faf79a5`.
- The existing `StepUpChallengeParser`, `InsufficientScopeChallengeParser`, `PemKeyPairLoader` and
  `JwkPublicMembers` tests hold at `6faf79a5` and after, unchanged.
- `./mvnw -pl token-sheriff-client -am verify` is green.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Additive. No published signature changes meaning; every existing bound and fail-closed refusal stays.
- One lexer for the challenge grammar in the library — no second copy.
- `StepUpResultVerifier`, `StepUpHandler`, the `lifecycle` and `logout` packages are out of bounds: PLAN-02,
  PLAN-04 and PLAN-07 of this epic own them.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: `BearerChallengeParams` is a package-private `final class` with an 8 KiB header bound — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java` § line 61.
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: BearerChallengeParams is a package-private final class with an 8192 bound at the baseline (line 61/64) and still at the merge (line 69/72); re-read by the three-layer leaf
- OBSERVED: `StepUpChallengeParser.parse(String)` and `InsufficientScopeChallengeParser.parse(String)` take one header value — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java` § line 67 and `InsufficientScopeChallengeParser.java` § line 102.
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: parse(String) of both parsers takes one header value; signatures unchanged by #980
- OBSERVED (consumer side): API Sheriff carries its own RFC 9110 challenge lexer because the library refuses a Bearer challenge followed by another scheme and takes one value only; it then re-renders the header to call `StepUpChallengeParser` — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/challenge/UpstreamChallenge.java` § `listElements`/`render` (lines ~263-458, analysis 2026-12-06).
  - verdict: unverifiable | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: consumer-side claim about API Sheriff's lexer; that repository is outside the read
- OBSERVED: `BearerChallenge` offers only `insufficientScope()` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/http/BearerChallenge.java` § line 105.
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: BearerChallenge offered only insufficientScope() at the baseline; #980 adds insufficientUserAuthentication()
- OBSERVED: `PemKeyPairLoader` exposes only `load(Path)` and `load(Path, KeyPairPolicy)` and refuses with `IllegalArgumentException` carrying fixed texts — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PemKeyPairLoader.java` § lines 168-280.
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: PemKeyPairLoader exposed load(Path) and load(Path, KeyPairPolicy) only, refusing with fixed IllegalArgumentException texts
- OBSERVED: the P-256 parameter check in `JwkPublicMembers` is private — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/JwkPublicMembers.java` § `resolveP256Params`/`requireP256Curve` (lines 155-184).
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: requireP256Curve was private at the baseline; #980 makes it public (JwkPublicMembers.java:183)
- OBSERVED (consumer side): API Sheriff's `ClientSigningKey` re-implements the PEM parse and copies the P-256 check, citing the fixed refusal texts and the `Path`-only read — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/client/ClientSigningKey.java` § class Javadoc (lines 72-76) and lines 322-483.
  - verdict: unverifiable | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: consumer-side claim about API Sheriff ClientSigningKey; that repository is outside the read
- HYPOTHESIS: no public-JWK builder with a private-member guard exists anywhere in the library — confirm/refute by grep for `"d"`/`"dp"` member handling under `token-sheriff-client/src/main/java/` and `token-sheriff-validation/src/main/java/` (verify-at-outline).
  - verdict: corroborated | checked_at: 24bd26b671a6384ca34ee9d3896f6efc779e7ea7 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: no public-JWK builder with a private-member guard found in the merged tree outside the new PublishableJwk; not re-run at the baseline sha

## Expected Surface

- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java` — the lexer reused or published (verify-at-outline)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeParser.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/http/BearerChallenge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PemKeyPairLoader.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/JwkPublicMembers.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/` — the new publishable-JWK type, if it lands in this package (verify-at-outline)
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/auth/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/dpop/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/http/`
- OBSERVED: `doc/client/requirements.adoc` [append]
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc` [append]
- OBSERVED: `doc/developer/test-impl-mapping.adoc` [append]

## Dependencies and Sequencing

- Depends on: PLAN-14
- Sequencing note: PLAN-14 renumbers CLIENT and edits `flow/StepUpChallengeParser.java`, `flow/InsufficientScopeChallengeParser.java`, `dpop/` and `auth/PemKeyPairLoader.java`, which this plan also edits (`corpus cross-check`, 2026-12-07); any new CLIENT id this plan adds is the next free id after the renumbering. Transferred 2026-12-07 from `consumer-seams-0-9-11` PLAN-02.
- Overlaps with: PLAN-19 through appends to `doc/developer/test-impl-mapping.adoc`. Within this epic,
  PLAN-02 and PLAN-11 append to the same requirement and mapping documents and
  share `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/`; check `corpus
  cross-check` before emitting while either runs.
- Adjacent to: `StepUpResultVerifier` and `StepUpHandler` (same package) — untouched, owned by
  PLAN-02 and PLAN-04 of this epic.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-18-challenge-parser-and-key-material-seams.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
