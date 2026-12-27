envelope_version=1
sender_type=plan
sender_id=rb-25-token-kind-leftovers
epic=client-framework-aspects
kind=landing
created=2026-12-27T03:20:17Z

```landing-facts
schema=landing-facts/1
plan_id=rb-25-token-kind-leftovers
epic=client-framework-aspects
pr=#1078
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2339
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=6
review_body_findings_handled=6
sonar_open_new_issues=0
```

# Landing: PLAN-25 token-kind-leftovers — the rest of SA-1 and the last unowned leftovers

Pull request #1078, merged through the merge queue as `a6d4fa90`. 58 files, no `pom.xml`, `.github/project.yml` not
touched. Executor 0.1.2339, lane 0.1.2345 at the start and 0.1.2346 at the end (`executor-skew: skew`, within the
distance of 10 the owner accepted on 2026-12-22). The four workflow runs of the merge commit on `main` (Maven Build with the snapshot deploy, Integration Tests, End-to-End Tests, Scorecard) ended green. The worktree is removed, the branch pruned locally and on the remote, the main checkout is on `main` at the merge commit.

## Deliverables

1. **BFF: bearer endpoints without a check that separates the kinds do not start** — met. Mechanism: the validation
   deployment produces `BearerEndpointsWithoutScopeBuildItem` from the Jandex index; the BFF deployment registers it
   as the synthetic `@Singleton` bean `BearerEndpointsWithoutScope` (ArC `BeanCreator` with a parameter); the
   `StartupEvent` observer of `TokenSheriffBffProducer` reads it with the settings (`BearerTokenKindSeparation`). Five
   boot tests (`BffBearerKindSeparation*BootTest`); the refused case started at `cadeaa9f` ("The build was expected
   to fail").
2. **`IssuerConfig` refuses two settings that can never work** — met. `IssuerConfigUnworkableSettingsTest`; with the
   tests of deliverable 3, 77 of 325 cases failed against the main sources of the base.
3. **A logout token without `typ` is no ID token and no access token** — met. `LogoutEventValidator` after the
   signature in both pipelines; `secevent+jwt` and `token-introspection+jwt` refused for every kind.
   `LogoutTokenKindTest`, `TokenKindMatrixTest`.
4. **The Dev UI shows the settings that decide on the kind** — met. Service test and a Jest test that loads the
   served component.
5. **`private_key_jwt` accepts an EC key its provider names `ECDSA`** — met, and it signs with it (see Hypotheses).
   Test double `RenamedEcKey`: no provider on the test class path names an EC key so.

Plan: `verify -Ppre-commit` (8912 tests, 113 Jest tests) and the integration-test command (221 tests) green at the
merged head `e124e920`; 31 links on added document lines resolve; Sonar read at the head: 0 open, quality gate OK,
coverage of new code 95.5 %; every review comment answered and resolved.

## Configuration surface

**Fails when the issuer configuration is built (enabled issuers; in Quarkus at start) — `IllegalArgumentException`**

- `expectedTokenType` / `sheriff.token.issuers.<name>.expected-token-type` naming `logout+jwt`, `dpop+jwt`,
  `secevent+jwt` or `token-introspection+jwt`, in any case, with or without `application/`:
  `expectedTokenType '<value>' of issuer '<issuer>' names the type of another kind of token, which is refused for every access token, so no access token would pass. Name the type of the access tokens of the issuer, such as at+jwt, or leave the setting out.`
- `expectedTokenType` with a media type parameter (a `;`):
  `expectedTokenType '<value>' of issuer '<issuer>' holds a media type parameter. The typ header of an access token is compared with the whole value, so a token typed without that parameter would be refused. Name the type alone, such as at+jwt.`
- a `null` element in `expectedAudience`, `expectedAccessTokenAudience`, `expectedIdTokenAudience`,
  `expectedClientId` or `accessTokenRequiredClaims` (builder only):
  `<setting> of issuer '<issuer>' holds a null element. Leave the element out, or name a value.` Before: a bare
  `NullPointerException`.

`at+jwt`, `application/at+jwt`, `JWT` and an unset value build as before.

**Fails at start with `sheriff.bff.enabled=true` — `IllegalStateException`**

- An enabled issuer entry of the login (`issuer-identifier` equal to `sheriff.client.issuer`) with no audience for
  access tokens (neither `expected-access-token-audience` nor `expected-audience`), no
  `access-token-required-claims` beyond `iss`, `sub`, `aud`, `exp`, `iat`, no `expected-token-type` other than `JWT`
  / `application/jwt`, while a `@BearerAuth` method or class (scopes of method and bean class merged) or a
  `@BearerToken` injection point requires no scope, and `shared-token-audience-allowed` is not `true`:
  `Issuer entry '<name>' of the login cannot tell an access token from the ID token of a login, which the same issuer signs: … <place> takes a bearer token without a required scope …` — it names the entry, one place, how many
  there are, and the ways out.
- An application without such a place starts as before, also with `audience-validation-disabled=true`.

**Tokens newly refused by `createAccessToken` and `createIdToken`** — `TOKEN_TYPE_MISMATCH`, WARN `TokenSheriff-143`

- a token whose `events` claim holds the member `http://schemas.openid.net/event/backchannel-logout`, whatever its
  `typ` (record value `logout token (events claim)`), checked after the signature; `LogoutTokenValidator` still
  accepts it;
- a token typed `secevent+jwt` or `token-introspection+jwt`.

**Log records**

- `TokenSheriff-143` (existing): description extended.
- `TokenSheriffBff-113` (WARN, new record, no new event type): at every start, once per issuer entry of the login
  that separates the kinds by nothing while `shared-token-audience-allowed=true`, when the application has a bearer
  place without a scope: `Issuer entry '%s' separates an access token from the ID token of a login by nothing (…), and accepts that ('%s' is true): the ID token of a login passes as a bearer token at %s place(s) that require no scope, such as %s. …`

**Other**

- Dev UI per issuer: `sharedTokenAudienceAllowed`, `accessTokenRequiredClaims`, `audienceValidationDisabled`; the
  page shows the last as "Expected Audience: required / not required".
- `PrivateKeyJwtAuth`: a key named `ECDSA` is judged by its curve; one with an encoding that gives out its value is
  turned into an EC key of the first provider with an EC key factory (by default the JDK's) and signed with that.

## Hypotheses

- H1 confirmed: the BFF deployment reaches the validation deployment through
  `token-sheriff-client-quarkus-deployment` (`token-sheriff-bff-quarkus-deployment/pom.xml:34`).
- H2 confirmed by a run at the base: a logout token without `typ` passed `createIdToken` and `createAccessToken`.
- H3 confirmed: Back-Channel Logout 1.0 section 2.4, RFC 8417 sections 2.2 and 2.3, RFC 9701 section 5 read.
- **Premise of deliverable 5 false as written**: accepting the name is not enough. With Bouncy Castle 1.72 on
  JDK 25 a key named `ECDSA` fails `SHA256withECDSAinP1363Format` with `InvalidKeyException: Not an EC key: ECDSA`,
  whether or not Bouncy Castle is registered, and Bouncy Castle offers no algorithm of that name. Corrected:
  `signingKeyOf` converts such a key. A run outside the build with real Bouncy Castle keys signed and verified on
  P-256, P-384 and P-521.
- Premise of deliverable 3 inexact: `LogoutTokenValidator` accepts an absent `typ`; left as the spec asks.
- Deliverable 2: a media type parameter does not refuse literally every token; refused with a message that says so.

## Findings

- **Largest gap, not closed** (code review and security review alike): the start check reads `@BearerAuth` and
  `@BearerToken` only, as the spec defines a bearer endpoint. An injected `JsonWebToken` or `Principal`
  (`BearerTokenProducer.produceJsonWebToken`) and a lookup with a `BearerToken` literal take a bearer token without
  a scope and are not seen. Documented as a limit (BFF-12, integrator guide, threat model `T-BFF-ID-TOKEN`).
- Reviews before the pull request (code reviewer, and a security expert who read the changed lines four times) found
  and had fixed: a fail-open fallback of the bean creator, default methods of interfaces under a class-level
  `@BearerAuth` not read, a false refusal for `implements Serializable`, required claims every ID token carries
  counted as separating, the `ECDSA` key that was accepted and could not sign, a key that withholds its value.
- The rewrite of `-Ppre-commit` changed the meaning of a test: `@CsvSource({"false", "FALSE", "''"})` became
  `@ValueSource(strings = {"false", "FALSE", "''"})`, so the empty value became two quote characters. Corrected by
  hand to `""`.
- CodeRabbit, review of `d70d7d6b`: 2 threads and 6 body findings, all followed in `e124e920` (Dev UI called a set
  audience list "disabled"; an over-listed default method documented; type sets and ID-token claims each derived
  from one place; three document corrections; the Jest mock without a method list). The gate counted the 6 body
  findings as I did.
- `cui-quarkus-parent` 2.2.1 (#1077, merged into the branch) brings node v26.15.1, which needs `libatomic.so.1`;
  the machine lacks it, so `npm install` of the validation deployment module failed with exit code 127. A routed
  build does not take `LD_LIBRARY_PATH` from the call.

## Decisions taken without asking

- The mechanism of deliverable 1 (above). Stricter than the spec's "set": `expected-token-type=JWT` and required
  claims limited to `iss`, `sub`, `aud`, `exp`, `iat` do not separate.
- The gap of `JsonWebToken` / `Principal` is documented and not closed: closing it would refuse applications whose
  endpoints all require a scope, and changes the definition the spec gives.
- `signingKeyOf` in `PrivateKeyJwtAuth` (conversion of a key named `ECDSA`), beyond the letter of deliverable 5.
- The over-listed default method of an interface (CodeRabbit) is documented, not changed in code: the change would
  reach `checkMethodLevel`, which is outside this plan.
- Every build that touches the validation deployment module ran in-process with `LD_LIBRARY_PATH` set to a
  `libatomic.so.1` taken from the Ubuntu package (checksum compared with the apt index), in the scratch directory of
  the session. Nothing was installed on the machine.
- Commit trailer: the commits end with the attribution lines of the session; the `plan-marshall` trailer of
  `resolve` is left out.
- **Commit no reviewer reviewed**: `e124e920` (the fixes of the review). CodeRabbit's review of it was refused by its
  rate limit; it read the eight fixes for its answers and confirmed them. Its review of `d70d7d6b` is the one on
  record (`review_complete_after_handling`). Sourcery declined the pull request for its size (3,149 lines).
- Changed existing tests: `TokenKindSpellingTest`, `TokenHeaderValidatorTokenKindTest` (one test replaced, its
  configuration no longer builds), `TokenKindMatrixTest`, `TokenSheriffBffProducerTest`,
  `TokenSheriffBffProducerAudienceTest` (observer signature), `UncheckedThrowBoundaryTest` (two exemptions).
- Merge of `main` before the pull request: `7ced572c` (#1077), no conflict. `main` did not move again.

## Questions asked

None.

## Residue

- For the spec owner: whether an injected `JsonWebToken` / `Principal` and a `BearerToken` literal lookup count as
  bearer endpoints of BFF-12 (see Findings).
- The build step lists too often: a non-private helper method or a `@PostConstruct` method under a class-level
  `@BearerAuth` without scopes, a `@BearerToken` on a parameter that is no injection point, bridge methods, default
  methods of platform interfaces such as `Iterable.forEach`, and a default method of an interface that declares
  `@BearerAuth` without scopes whatever its implementing bean requires.
- `expected-token-type` such as `application/ at+jwt` builds and matches no token. A `null` element in a list of a
  disabled issuer still ends in a `NullPointerException`.
- A key named `ECDSA` that names a format and refuses to give out its value fails the constructor with the
  provider's exception (no such provider known). `LogoutEventValidator.labelOf` has a branch for refresh tokens no
  caller reaches. The logout check has no metrics ticker of its own. `StartupEvent` fires after the HTTP server
  started (as for the checks before this plan).
- `TokenSheriffBffProcessorTest.shouldRegisterBearerEndpointsWithoutScope` asserts the registration, not its
  parameter; the boot tests cover the value.
- Left to `quality-report-2026-12` as the spec says: duplicate issuer identifiers, `expected-client-id` of
  separators only, the dead `MISSING_RECOMMENDED_ELEMENT` branch, dotted anchors, the published integration-test
  module, `@DefaultBean`, the one-argument `IdTokenValidationBridge`.
- Runbook: see the last message of the session to the user (machine without `libatomic1`; a `verify -Ppre-commit`
  killed by the kernel beside the build of another repository; `-Dtest` patterns joined with `+` match nothing; the
  premise of deliverable 5 found only by the second security reading).
