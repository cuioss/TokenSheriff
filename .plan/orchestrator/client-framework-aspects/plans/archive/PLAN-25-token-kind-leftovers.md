# PLAN-25: The rest of SA-1 and the last unowned leftovers

epic: client-framework-aspects
workstream: WS-11

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-26 on the operator's word ("stage a final plan for the leftovers"). It is the last plan of this epic: the epic
> closes and 0.9.11 is cut after it.
>
> **Grounding.** The OBSERVED claims were read at `cadeaa9f` (2026-12-26, `main` after #1074). Landings to read first:
> `landings/PLAN-24.md` (L3-1), `landings/PLAN-23.md` and `landings/PLAN-22.md` (minors), all in the epic directory of this spec.

## Objective

PLAN-22 to PLAN-24 tell the kinds of tokens apart. One configuration of the BFF extension still accepts the ID token of a login as a
bearer token without a message, and a few small gaps have no owner. This plan closes them, secure by default and with the settings that
exist; it adds no new property.

## Deliverables

1. **BFF: bearer endpoints without a check that separates the kinds do not start.** An entry of the login's issuer with
   `audience-validation-disabled=true` and no audience list for access tokens passes the ID token of a login on every bearer endpoint
   that requires no scope. Refuse the start when ALL of this holds:
   - `sheriff.bff.enabled=true`, and the entry is enabled and that of the login (the rule of `LoginIssuerAudience`);
   - the entry names no audience for access tokens (neither `expected-access-token-audience` nor `expected-audience`);
   - neither `access-token-required-claims` nor `expected-token-type` is set on it;
   - the application has a bearer endpoint without a required scope: a `@BearerAuth` method or class whose merged scopes (method plus
     class of the bean, as `BearerTokenInterceptor` merges them) are empty, or a `@BearerToken` injection point without scopes;
   - `shared-token-audience-allowed` is not `true`.
   The message names the entry, one such endpoint, and the ways out: name the audience of the API; require a scope; set one of the two
   settings; or accept it with the switch. With the switch the application starts and logs one WARN per entry at every start (next free
   `TokenSheriffBff` identifier). The endpoints are known at build time and the settings at run time only, so the build hands the fact to
   the start; choose the mechanism and name it. An application that only logs users in starts as before.
   Done-when: a boot test each for refused, accepted with the switch (WARN asserted), started with a required scope on every
   bearer endpoint, started with `access-token-required-claims`, and started without bearer endpoints; the refused case starts at
   `cadeaa9f`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
   - Persona: implementer
2. **`IssuerConfig` refuses two settings that can never work, with a message.**
   (a) `expectedTokenType` naming a type that is refused for access tokens anyway (`logout+jwt`, `dpop+jwt`, and the types of
   deliverable 3), in any case and with or without `application/`, or holding a media type parameter: every access token would be
   refused at run time. (b) A `null` element in one of the lists (`expectedAudience`, the two lists per kind, `expectedClientId`,
   `accessTokenRequiredClaims`): today a bare `NullPointerException`. Both end in an `IllegalArgumentException` that names the issuer and
   the setting. Enabled issuers only, as the checks beside them.
   Done-when: a test per case that fails at `cadeaa9f`; `at+jwt`, `application/at+jwt`, `JWT` and an unset value build as before.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
3. **A logout token without `typ` is no ID token and no access token.** A verified token whose `events` claim holds the member
   `http://schemas.openid.net/event/backchannel-logout` is refused by `createIdToken` and by `createAccessToken`, as
   `TOKEN_TYPE_MISMATCH` with record 143 (extend its description, no new event). The logout path verifies the signature only and does
   not run this check. Add `secevent+jwt` and `token-introspection+jwt` to the types `TokenHeaderValidator` refuses for every kind.
   Leave the comparison of `typ` in `LogoutTokenValidator` and `DpopProofValidator` as it is: both demand one type and fail closed.
   Done-when: an otherwise valid logout token without `typ` is refused at both entry points (accepted by `createIdToken` at
   `cadeaa9f`) and still accepted by `LogoutTokenValidator`; `TokenKindMatrixTest` covers the two new types; a token with an
   `events` claim without that member is judged as before.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
   - Persona: implementer
4. **The Dev UI shows the settings that decide on the kind.** Per issuer also `shared-token-audience-allowed`,
   `access-token-required-claims` and `audience-validation-disabled`, in the runtime service and in
   `qwc-jwt-status-config.js`; a check that is switched off is recognizable as such.
   Done-when: the service test asserts the three values, and a test of the component shows them.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-frontend:javascript, pm-dev-frontend:jest-testing
   - Persona: implementer
5. **`private_key_jwt` accepts an EC key that its provider names `ECDSA`.** `PrivateKeyJwtAuth.requireEcKey` compares the algorithm name
   of the key with `EC` only. Accept both names; the curve check stays.
   Done-when: a key whose `getAlgorithm()` is `ECDSA` on the right curve is accepted (refused at `cadeaa9f`), on another curve
   refused, and an RSA key is refused. If no provider in reach names it so, a test double is enough; say so.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer

Documents belong to the deliverable they describe, brief and precise, with the reference linked where a rule comes from one:
`doc/bff/` (BFF-12, "When the start fails", the bullets on the audience, threat model, configuration reference) for 1;
`doc/validation/requirements.adoc` (VALIDATION-8.6, 8.8), the threat model's row S5 and its open recommendation on logout tokens,
`security-settings.adoc` ("Telling the Kinds of Tokens Apart"), `JwtPropertyKeys` and `quarkus-config-doc.adoc` for 2 and 3;
`doc/LogMessages.adoc` and `doc/developer/test-impl-mapping.adoc` for all.

Done-when for the plan: the Maven build with the integration tests passes; every link in a changed document resolves; the pull
request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is answered
and resolved.

## Standing Constraints

- Secure by default; the only relaxation is the existing switch, logged at start. No new property, no new event type.
- **Hand-over to the consumers.** The pull request and the inbox message carry a section "Configuration surface": what now fails at
  build or at start and with which message, which tokens are newly refused, and the log records. API Sheriff, Audit Notary and the NiFi
  extensions map their configuration to these modules; the orchestrator writes the hand-over from this section.
- Main code of the BFF extension and its deployment module only for deliverable 1. Report anything else found; do not fix it here.
- Do not touch `.github/project.yml`: a merged pull request that changes it starts the Release workflow.
- Left to the epic `quality-report-2026-12`, do not fix here: duplicate issuer identifiers, `expected-client-id` of separators only,
  the dead `MISSING_RECOMMENDED_ELEMENT` branch, dotted anchors, the published integration-test module, `@DefaultBean`, the
  one-argument `IdTokenValidationBridge`.
- A security-expert review of the changed lines runs before the merge.
- Merge `main` before the pull request and again before the merge; name every conflict in the inbox message.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. The integration-test stack is one per
  machine. One heavy build at a time, no other Maven run beside a native build; a native build runs with
  `QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g` and `MAVEN_OPTS=-Xmx1g`.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the check on the client id reads the audience list only and says nothing about an entry without one — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/LoginIssuerAudience.java` § `acceptsClientId`
- OBSERVED: the start is checked in an observer that calls the configuration mapper — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/TokenSheriffBffProducer.java` § `validateConfigurationOnStartup` (line 161)
- OBSERVED: the validation processor already merges the scopes of `@BearerAuth` per bean class — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java` § `checkMethodLevel`, `beanClassesRunning`
- OBSERVED: `expectedTokenType` is taken over without a check, and the lists end in `Set.copyOf` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` § `expectedTokenType` (line 997) and the constructor (lines 1599 to 1605)
- OBSERVED: the refused types are `logout+jwt`, `dpop+jwt` and, but for access tokens, `at+jwt` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenHeaderValidator.java` § `ExpectedKind` (line 348)
- OBSERVED: the threat model names the logout token without `typ` as an open recommendation — read at `doc/validation/threat-model.adoc` (line 72)
- OBSERVED: the Dev UI service sends the three audience lists and none of the three settings — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/runtime/TokenSheriffDevUIRuntimeService.java` (lines 169 to 176)
- OBSERVED: the key check compares with `EC` only — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PrivateKeyJwtAuth.java` § `requireEcKey` (line 243)
  - verdict: corroborated | checked_at: a6d4fa90 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: PrivateKeyJwtAuth.requireEcKey accepts EC and ECDSA at a6d4fa90; accepting the name alone was not enough, signingKeyOf converts the key
- HYPOTHESIS: the BFF deployment module can read the bearer endpoints, over a build item of the validation deployment module it already depends on through the client extension — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/pom.xml` and `TokenSheriffProcessor.java` (verify-at-outline)
  - verdict: corroborated | checked_at: a6d4fa90 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: TokenSheriffBffProcessor consumes BearerEndpointsWithoutScopeBuildItem of the validation deployment module; no pom changed
- HYPOTHESIS: a logout token without `typ` whose other claims pass is accepted by `createIdToken` — confirm/refute with a test at the base (verify-at-outline)
  - verdict: corroborated | checked_at: a6d4fa90 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: lane's run at cadeaa9f: accepted by createIdToken and createAccessToken; the orchestrator ran no test
- HYPOTHESIS: OpenID Connect Back-Channel Logout 1.0 Section 2.4, RFC 8417 and RFC 9701 say what this spec takes from them (the `events` member, `secevent+jwt`, `token-introspection+jwt`) — confirm/refute by opening each (verify-at-outline)
  - verdict: corroborated | checked_at: a6d4fa90 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: lane read Back-Channel Logout 1.0 section 2.4, RFC 8417 sections 2.2 and 2.3, RFC 9701 section 5; not re-opened by the orchestrator
- Verify-first clause: settle the three hypotheses before scoping. If a reference does not carry its rule, drop the citation and report it. If the second is refuted, reduce deliverable 3 to the two types and say so.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/`
- OBSERVED: `token-sheriff-validation/`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PrivateKeyJwtAuth.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/auth/`
- OBSERVED: `doc/bff/`
- OBSERVED: `doc/validation/`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`

## Dependencies and Sequencing

- Depends on: PLAN-24
- Overlaps with: staged plans of the epic `quality-report-2026-12`; none of them starts before this epic is closed (operator, 2026-12-26).
- Not in this plan: every finding named under "Left to the epic" in Standing Constraints.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-25-token-kind-leftovers.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
