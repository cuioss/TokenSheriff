# PLAN-22: Refuse a token whose `typ` names another kind (SA-1, first part)

epic: client-framework-aspects
workstream: WS-09

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-25 on the operator's word ("stage it as proposed"), before the release 0.9.11.
>
> **Scope.** This is the first part of SA-1 of the quality report (`doc/quality-report/security-review.adoc` § SA-1), with VC-17
> (`doc/quality-report/code-review-validation.adoc` § VC-17) because it is the same method. It covers what needs no survey of
> identity providers: the `typ` header. It does NOT make an ID token with a plain `typ` of `JWT` distinguishable from an access
> token; that part is named under Dependencies and Sequencing and stays open.
>
> **Grounding.** Every OBSERVED claim below was read at `04ecda64` (2026-12-25). Check each at the start; if one is gone, say so.

## Objective

By default the validation module does not look at the kind of a token, so a logout token, a DPoP proof or a token typed `at+jwt`
passes where another kind is expected. This plan refuses a `typ` header that names another kind, always and without a setting, and
limits `expected-token-type` to access tokens so that an application with a login can use it. It adds tests for every pair of
kinds and makes the requirement, the threat model and the configuration documents say what the code then does.

## Deliverables

1. **Refuse a foreign `typ`, without a setting.** In the header check of `token-sheriff-validation`, refuse a token whose `typ`
   names another kind, whether or not `expected-token-type` is set:
   (a) as an access token: `logout+jwt` and `dpop+jwt`;
   (b) as an ID token: `logout+jwt`, `dpop+jwt` and `at+jwt`.
   Compare without regard to case and treat the long form (`application/logout+jwt` and so on) as the short one. An absent `typ`
   and any other value (`JWT`, a provider's own value) are accepted as today. The refusal uses the existing event
   `TOKEN_TYPE_MISMATCH` and its log record, with the `typ` sanitized as today; add a new event or record only if the existing
   message cannot say what happened. The signature-only entry (`validateWithoutTokenType`) stays as it is: the logout-token
   validator and other callers judge the `typ` themselves.
   Done-when: at `04ecda64` `createAccessToken` accepts a signed token typed `logout+jwt` or `dpop+jwt` and `createIdToken` accepts
   one typed `logout+jwt`, `dpop+jwt` or `at+jwt`, with only an issuer and an audience configured; after the change each of the
   five is refused with `TOKEN_TYPE_MISMATCH`, in the short and the long form and in mixed case.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **`expected-token-type` applies to access tokens only, and accepts the long form.** With `expected-token-type=at+jwt` set, an
   ID token of the same issuer with `typ` `JWT` or without a `typ` validates through `createIdToken`. An access token typed
   `application/at+jwt` is accepted where `at+jwt` is expected (RFC 9068 section 4), and the configured value may be given in
   either form. A missing or different `typ` on an access token is refused as today.
   Done-when: at `04ecda64` `createIdToken` refuses a normal ID token (`typ` `JWT`) when the issuer sets
   `expected-token-type=at+jwt`, and `createAccessToken` refuses `application/at+jwt`; after the change both are accepted, and an
   access token typed `JWT` is still refused under that setting (holds at `04ecda64`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: implementer
3. **Tests for every pair of kinds.** One test class in `token-sheriff-validation` that hands each kind of token (access token
   typed `at+jwt`, access token typed `JWT`, ID token typed `JWT`, token without `typ`, logout token typed `logout+jwt`, DPoP
   proof type `dpop+jwt`) to `createAccessToken` and to `createIdToken`, without and with `expected-token-type=at+jwt`, and states
   the expected verdict for each cell. The cells this plan does not close (an ID token typed `JWT` or without `typ` accepted as
   an access token, and the reverse) are asserted as accepted and marked in the test as the known limit of SA-1, so a later plan
   that closes them has to change the test. The logout-token validator keeps accepting `logout+jwt` and `application/logout+jwt`
   as it does today; keep or add a test that shows it. Existing tests that pass a neutral token to both methods stay green.
   Done-when: the matrix test fails at `04ecda64` in exactly the cells of deliverables 1 and 2 and passes after the change; the
   coverage of the changed classes does not fall.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
4. **Documents say what the code does.**
   (a) `doc/validation/requirements.adoc` § VALIDATION-8.6: the second bullet ("When not configured (default), no token type
   validation is performed") becomes false; state the always-on refusal, the scope of the setting (access tokens) and the long
   form. Keep the id; add a new id only for behaviour that does not fit under it, taking the next free one from the document.
   (b) `doc/validation/threat-model.adoc`: the row S5 names audience and client only; add the substitution of one kind of token
   for another, with the control of this plan, its test, and the limit that stays.
   (c) `token-sheriff-validation/doc/configuration/security-settings.adoc` and the Javadoc of `IssuerConfig` § `expectedTokenType`
   (field, builder and the design comment): the recommendation to set `at+jwt` no longer breaks ID tokens; say what is refused by
   default and what is not.
   (d) The description of `expected-token-type` in the Quarkus configuration reference
   (`token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`) and in
   `JwtPropertyKeys`, and the DEBUG line in `TokenClaimValidator` that says the `typ` validation is disabled.
   (e) `doc/LogMessages.adoc` if a record was added or its text changed.
   (f) The quality report: if merged fixes of findings are recorded there (see how #1055 did it for its findings), record SA-1 as
   partly fixed and VC-17 as fixed, with the commit; if they are not recorded there, leave the report alone and say so in the
   inbox message.
   Done-when: no document under `doc/validation/`, `token-sheriff-validation/doc/` or the two Quarkus files states that no token
   type validation is performed by default; the threat model names the limit that stays.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-dev-java:javadoc
   - Persona: documenter

Done-when for the plan: the Maven build of the changed modules and of the modules that depend on `token-sheriff-validation`
passes, including the integration tests (the BFF and the bearer endpoints validate real Keycloak tokens: a refusal of a real token
there is a blocker and is reported, not worked around); the pull request's open new-code Sonar findings are read at the head
(`unknown` for a failed read, never `0`), and every review comment is answered and resolved.

## Standing Constraints

- No new setting and no new public API, unless a deliverable cannot be met without it; then name it in the pull request and give
  it a requirement id.
- Do not refuse on claims (`nonce`, `at_hash`, `c_hash`, the `events` claim, Keycloak's `typ` claim) and do not add an audience
  setting for the bearer path. Both belong to the second part of SA-1 and need a survey of providers first.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, with the exact refusals, so the
  orchestrator can write the hand-off notes for API Sheriff, Audit Notary and the NiFi extensions. State there too whether a token
  of Keycloak 26 as used in the integration tests is affected (expected: no).
- A security-expert review of the changed lines runs before the merge: the plan changes what a validator accepts, and the lane
  has no audit step of its own.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. The integration-test stack is one per
  machine.
- Build and test with Maven through the project's build skill; keep the memory limits of the native build if one is run.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the `typ` check returns at once when no `expected-token-type` is configured — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenHeaderValidator.java` § `validateTokenType` (line 235)
- OBSERVED: the ID-token pipeline runs the same header check as the access-token pipeline, so the setting applies to ID tokens — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/IdTokenValidationPipeline.java` § `validate` (line 129) and `TokenHeaderValidator.java` § `validate` (line 95)
- OBSERVED: the signature-only entry skips the `typ` check and has one caller in production code — read at `IdTokenValidationPipeline.java` § `verifySignature` (line 179) and `TokenHeaderValidator.java` § `validateWithoutTokenType`
- OBSERVED: the logout-token validator judges the `typ` itself and accepts both forms — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/logout/LogoutTokenValidator.java` § `isLogoutType` (line 333)
- OBSERVED: the comparison with the expected type is literal apart from case — read at `TokenHeaderValidator.java` § `validateTokenType` (line 242)
- OBSERVED: VALIDATION-8.6 states that no token type validation is performed by default — read at `doc/validation/requirements.adoc` § `VALIDATION-8.6` (line 434)
- OBSERVED: the threat model row S5 names audience and authorized party only — read at `doc/validation/threat-model.adoc` § row `S5`
- HYPOTHESIS: the five acceptances of deliverable 1 and the two refusals of deliverable 2 occur as the quality report's probe says; the report's probe was not repeated — confirm/refute with the matrix test of deliverable 3 written first, at `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/` (verify-at-outline)
  - verdict: corroborated | checked_at: 8e004760 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: the base code returned from validateTokenType without a check when no type was configured (read at 04ecda64); the lane reports a control run of the matrix against that validator, 19 of 50 invocations failing in the cells of deliverables 1 and 2; the run itself was not repeated
- HYPOTHESIS: no identity provider the project tests against issues an ID token typed `at+jwt` or an access token typed `logout+jwt` or `dpop+jwt`, so the refusal breaks no real token — confirm/refute with the integration tests of `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/` against Keycloak (verify-at-outline)
  - verdict: corroborated | checked_at: 8e004760 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: the lane reports Failsafe green against Keycloak 26.8.1 at 4d772b4e; the checks of #1069 read success on 2026-12-26; Keycloak types access, ID and refresh tokens JWT by the lane's account
- HYPOTHESIS: the header validator can tell which kind it validates without a change of public API — confirm/refute at `TokenHeaderValidator.java` § `validate` and its two callers (verify-at-outline)
  - verdict: corroborated | checked_at: 8e004760 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: TokenHeaderValidator.validateTokenType switches on the sealed TokenValidationRequest; shortForm and mediaType are package-private; read in the diff of 8e004760
- Verify-first clause: write the matrix test first and run it at the base; if a cell of deliverables 1 or 2 already refuses, drop that part and say so. If a real Keycloak token is refused after the change, stop and report.

## Expected Surface

- OBSERVED: `token-sheriff-validation/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`
- OBSERVED: `doc/validation/`
- OBSERVED: `doc/LogMessages.adoc`
- HYPOTHESIS: `doc/quality-report/` (only if deliverable 4 (f) finds that fixes are recorded there)

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: none; no other plan is staged or running.
- Adjacent to: `token-sheriff-client/` and `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`, which validate ID tokens through this module; untouched unless a test of theirs relied on a foreign `typ`.
- Not in this plan (second part of SA-1, open): telling an ID token with `typ` `JWT` from an access token by its claims; refusing an access token that carries the logout `events` member; an audience setting of its own for the bearer path; the sample `expected-audience=your-client-id` in the configuration reference. Also not here: SA-2 and the other findings of the quality report.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-22-token-kind-refusal.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
