envelope_version=1
sender_type=plan
sender_id=rb-23-token-kind-audience
epic=client-framework-aspects
kind=landing
created=2026-12-26T15:21:50Z

```landing-facts
schema=landing-facts/1
plan_id=rb-23-token-kind-audience
epic=client-framework-aspects
pr=#1073
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2319
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=3
review_body_findings_handled=3
sonar_open_new_issues=0
```

# Landing: PLAN-23 token-kind-audience (SA-1, second part)

Pull request #1073, merged through the merge queue as `dec3cdcd88ecf8245737bcce2671e95a9defbd6e`; head `191524c8`.
The four workflow runs of the merge commit on `main` are green (Maven Build with the snapshot deploy, Integration
Tests, End-to-End Tests, Scorecard). The worktree and the branch are removed; the main checkout is on `main` at the
merge commit. The pull request does not touch `.github/project.yml`, so no Release run started.
Executor version 0.1.2319, lane version 0.1.2329 at the start and 0.1.2339 at the end (a distance of 20 in the last
number, above the 10 the runbook names; the run was under way when the lane moved).

## Deliverables

1. **Audience per kind — met.** `IssuerConfig` has `expectedAccessTokenAudience` and `expectedIdTokenAudience`; a kind
   with a list of its own is checked against that only, else against `expectedAudience`
   (`getEffectiveAudience(TokenType)`). Quarkus reads both per issuer; the Dev UI shows the list each kind is checked
   against, the resolver logs the lists at DEBUG. Evidence: `TokenKindAudienceMatrixTest` (24 cells),
   `TokenKindAudienceRulesTest`, `IssuerConfigResolverTokenKindTest`, `TokenKindAudienceSpecIT` against Keycloak 26.8.
2. **Secure by default — met.** A value expected of both kinds is refused at `build()` with a message naming the value
   and both settings; `sharedTokenAudienceAllowed(true)` accepts it and is logged at WARN (`TokenSheriff-174`); a
   Quarkus application fails at start with the same message (`SharedTokenAudienceStartupTest`).
3. **Claims required of an access token — met.** `accessTokenRequiredClaims`, empty by default, access tokens only;
   own event `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING` and WARN `TokenSheriff-175`. Keycloak 26.8 was read from tokens: both
   kinds typed `JWT`, the access token carries `scope` and no `client_id`, the ID token no `scope`. `nonce`, `at_hash`,
   `c_hash` and Keycloak's payload `typ` are not judged.
4. **Tests — met.** The new tests were run with the behaviour switched off (27 assertion failures, 0 errors) and are
   green with it; the tests for the review fixes were seen to fail without the fixes (5 failures). Sonar: 98.4 % coverage
   of new code, quality gate passed. Integration tests: 218 green at the head, the new class 6 of 6.
5. **Documents — met but for one sentence the spec keeps out of reach.** (a) to (f) are written: VALIDATION-8.8 and
   8.9, 8.4 and 8.6 adjusted, threat model S5, the section "Telling the Kinds of Tokens Apart", security reference,
   architecture, `quarkus-config-doc.adoc`, `JwtPropertyKeys`, Javadoc, `LogMessages.adoc` (174, 175, 176),
   `test-impl-mapping.adoc`, ADR-0035. Links: 0 broken; 13 external URLs answered 200 with their anchors.
   **Not met as written:** "no document states that one audience list applies to every token without naming the lists
   per kind". `doc/bff/integrator-guide.adoc:165` still says "`expected-audience` applies to every token of the issuer",
   and the spec forbids touching `doc/bff/` (PLAN-24). Counted as not done in the block above for that reason.

## Configuration surface

For the hand-over to API Sheriff, Audit Notary and NiFi. Properties are per issuer, `sheriff.token.issuers.<name>.*`.

| Property | `IssuerConfig` builder method | Type | Default | What is refused | Log record |
|---|---|---|---|---|---|
| `expected-access-token-audience` | `expectedAccessTokenAudience(String)` / `(Set<String>)` | list (csv) | empty: access tokens are checked against `expected-audience` | An access token whose `aud` holds none of the values (`AUDIENCE_MISMATCH`), or that has no `aud` (`ACCESS_TOKEN_AUDIENCE_MISSING`, unless `access-token-audience-optional` or the `azp` fallback). At build: a blank value; a configuration that leaves ID tokens without any expected audience (with `audience-validation-disabled=true` it builds and ID tokens are not checked, WARN `TokenSheriff-176`) | existing audience records; `TokenSheriff-176` (WARN) at build |
| `expected-id-token-audience` | `expectedIdTokenAudience(String)` / `(Set<String>)` | list (csv) | empty: ID tokens are checked against `expected-audience` | An ID token whose `aud` holds none of the values (`AUDIENCE_MISMATCH`) or that has no `aud` (`MISSING_CLAIM`). At build: a blank value; a configuration that leaves access tokens without any expected audience (with `audience-validation-disabled=true` it builds and access tokens are not checked, WARN `TokenSheriff-176`) | existing audience records; `TokenSheriff-176` (WARN) at build |
| `shared-token-audience-allowed` | `sharedTokenAudienceAllowed(boolean)` | boolean | `false` | With `false`: at build (in Quarkus: at start) a configuration in which one value is expected of access tokens and of ID tokens, once a list per kind is set. `IllegalArgumentException`: `The audience [v] of issuer '...' is expected of access tokens (<setting>) and of ID tokens (<setting>) alike, ...` | `TokenSheriff-174` (WARN) at each build with `true` |
| `access-token-required-claims` | `accessTokenRequiredClaim(String)` / `accessTokenRequiredClaims(Set<String>)` | list (csv) | empty | An access token that lacks one of the claims (`ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`). At build: a blank name | `TokenSheriff-175` (WARN) |

Read access: `IssuerConfig.getExpectedAccessTokenAudience()`, `getExpectedIdTokenAudience()`,
`isSharedTokenAudienceAllowed()`, `getAccessTokenRequiredClaims()`, `getEffectiveAudience(TokenType)`.

What an integrator has to know beyond the table:

- A token passes when **one** of its `aud` values is in the list of its kind. The lists tell the kinds apart only as
  long as no token carries an audience of the other kind: keep the API audience out of ID tokens and the id of a
  client that receives ID tokens out of `expected-access-token-audience`. The build compares the lists, not the tokens.
- A resource server that validates access tokens only needs no list per kind: `expected-audience` with the identifier
  of the API alone already refuses an ID token whose `aud` is the client id.
- `access-token-required-claims` judges presence, not value (an empty string or array is present, JSON `null` is
  absent), and applies to `createAccessToken` only: it refuses an ID token as an access token and does not keep an
  access token from passing as an ID token. A claim is present when the validated token carries it, so a payload member
  its claim mapper yields no value for is absent. The check is the first one of the claim validator: a missing `sub`
  that the list names is reported as `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`, not as `MISSING_CLAIM`.
- In Quarkus, `expected-access-token-audience`, `expected-id-token-audience` and `access-token-required-claims` fail
  the start when they are set and name no value, such as `, ,`
  (`IllegalStateException`: `Property '<key>' is set and names no value. Name at least one value, or remove the property.`).
  An empty value counts as not set, as for every property of MicroProfile Config.
- The `Set` methods of the builder copy the set they are given.
- Keycloak 26.8 (integration-test realms, user login): both kinds typed `JWT`; the access token carries `scope` and no
  `client_id`; the ID token carries no `scope`. So `access-token-required-claims=scope` fits Keycloak, and an audience
  per kind fits where a mapper puts the API audience into the access token only.

## Hypotheses

- **The claim validator can tell the kind without a new public parameter — confirmed.**
  `TokenClaimValidator.validate(TokenContent, …)` receives the token; `AudienceValidator.java:108` read
  `token.getTokenType()` already; one `TokenClaimValidator` per issuer serves `AccessTokenValidationPipeline.java:277`
  and `IdTokenValidationPipeline.java:151`.
- **Keycloak 26 puts `scope` into every access token and into no ID token, and no `client_id` into a user's access
  token — confirmed** on Keycloak 26.8.1 (the compose image), with tokens of the realms `integration`, `benchmark` and
  the new `token-kinds`, for a user login and a service account. Both kinds carry the header `typ: JWT`.
  `TokenKindAudienceSpecIT.shouldReceiveTokensAsTheDocumentsStateThem` asserts it in every integration run.
- **The six references say what the spec takes from them — confirmed, with one correction.** `scope` is RFC 9068
  Section 2.2.3, not 2.2; the documents cite 2.2 for `client_id` only. A Javadoc citation older than this plan named
  RFC 9068 Section 4 with the title of another section and is corrected.

## Findings

- `DocumentedPackagePatternTest` was red on `main` since #1070: an ellipsis in a static import example of
  `.claude/skills/land-spec/SKILL.md`. The Maven jobs of #1070 were skipped as a change of documents only. Fixed on the
  branch; the same fix landed as #1072 meanwhile.
- The integration realm issues access tokens and ID tokens with the same `aud`, the client id. An audience per kind
  cannot separate them there, so the plan added the realm `token-kinds` with an audience mapper for the API.
- `audienceValidationDisabled(true)` with a list that is set still validates against the list; the Javadoc said the
  check was skipped regardless and is corrected.
- MicroProfile Config reads an empty property value as not set, so `access-token-required-claims=` leaves the check
  off; only a value of separators or blanks can be refused at start.
- The claim validator is not the first place a claim is judged: the presence of `iss` and the JSON type of a claim are
  judged earlier and reported as `MISSING_CLAIM`.
- `expected-client-id` with a value of separators only leaves the `azp` check off without a message (older than this
  plan).

## Decisions taken without asking

- The effective audience per kind: own list, else `expectedAudience`. The build refuses a kind without any expected
  audience unless `audienceValidationDisabled` is set; with that switch and the list of one kind alone it logs WARN
  `TokenSheriff-176` instead of refusing.
- The shared-value rule compares the effective lists once a list per kind is set; `expectedAudience` alone is never
  refused. WARN 174 is logged whenever the switch is set, also when nothing is shared.
- Blank values are refused in the lists per kind, and in `expectedAudience` beside a list per kind.
- Required claims: judged by presence among the claims of the validated token (a member its claim mapper yields no
  value for is absent), as the first check of the claim validator, so a missing `sub` that the list names is reported as
  the required claim. CodeRabbit asked for the raw payload instead and withdrew that after the answer.
- The `Set` methods of the builder copy their set, also the two older ones (`expectedAudience`, `expectedClientId`).
  This is the one change that reaches an issuer without a new property: a caller that changed its own set after
  handing it over no longer changes the configuration. No main code of the repository does that.
- Quarkus fails the start for the three new list properties when they are set and name no value.
- "Shows them in the start log" is met by the DEBUG lines of the resolver, as for `expected-audience`.
- `doc/bff/` left as it is although deliverable 5 says "no document"; the Google ID-token samples and the Javadoc of
  `IdTokenValidationBridge` left as they are.
- Commit trailer: the attribution lines of the session only; the trailer `resolve` names was not added.
- The integration-test command and `verify -Ppre-commit` ran in-process, not through the build server: a routed build
  does not receive the memory limits of the call, and the native image was killed once (exit code 137).
- Commits no reviewer bot reviewed as a whole: `bc6eca7f` and `191524c8` (the fixes for the review). CodeRabbit read
  them in its thread answers ("checked the source at `191524c8`") and resolved its threads; a security reviewer agent
  read `bc6eca7f`, found nothing above low, and its points are answered in `191524c8`. `resolve` marks CodeRabbit
  `review_complete_after_handling`.
- Sourcery gave no review: its monthly allowance of lines was used up.
- `main` was merged once before the pull request (#1072). The conflict was in `.claude/skills/land-spec/SKILL.md`
  only, the same line fixed on both sides, resolved to the text of `main`; no conflict with a plan of
  `quality-report-2026-12`. #1071 moved `main` later, in `.github/workflows/` only, and was not merged.

## Questions asked

None.

## Residue

- **For PLAN-24:** `doc/bff/integrator-guide.adoc:158-167` and the configuration reference of the BFF extension still
  advise one `expected-audience` list with the client id beside the API audience, and state that the list applies to
  every token of the issuer.
- `expected-client-id=, ,` leaves the `azp` check off without a message; the same guard as for the three new lists
  would close it.
- A `null` element in an audience list ends in a `NullPointerException` at `build()`, not in a message.
- The Dev UI shows the audience each kind is checked against, not `shared-token-audience-allowed`,
  `access-token-required-claims` and `audience-validation-disabled`; the lists are logged at DEBUG, not at INFO.
- An unused getter `TokenClaimValidator.getExpectedAudience` and a dead `MISSING_RECOMMENDED_ELEMENT` branch, both older
  than this plan.
- No rule refuses an access-path token that carries an audience of the ID-token list beside one of its own (deliberate:
  the specifications give no such rule).
- A logout token without a `typ` header is still accepted by `createIdToken` when its other claims pass (threat model S5).
- Runbook: see the lessons told to the user (memory limits and routed builds, the learned timeout under load, the
  lane version that moved during the run, a "Done when" that names all documents beside an excluded folder).
