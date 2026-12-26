# PLAN-23: An audience per kind of token, and a required sign of an access token (SA-1, second part)

epic: client-framework-aspects
workstream: WS-10

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-26 on the operator's word ("stage it accordingly"), with three conditions of the operator: secure by default
> and configurable where sensible; documents adapted thoroughly, brief and precise, with links to the references; the changed
> configuration surface named for the hand-over to API Sheriff.
>
> **Scope.** The second part of SA-1 (first part: PLAN-22, #1069), in the validation module and its Quarkus extension. The BFF
> default follows in PLAN-24. The design follows the references below and NOT the recommendation of the quality report to refuse
> on `nonce`, `at_hash` or `c_hash`: no specification names these as a discriminator.
>
> **References** (cite them in the documents, with these links):
> RFC 8725 section 3.11 and 3.12 (https://datatracker.ietf.org/doc/html/rfc8725#section-3.11,
> https://datatracker.ietf.org/doc/html/rfc8725#section-3.12);
> RFC 9068 sections 2.2, 4 and 5 (https://datatracker.ietf.org/doc/html/rfc9068#section-2.2,
> https://datatracker.ietf.org/doc/html/rfc9068#section-4, https://datatracker.ietf.org/doc/html/rfc9068#section-5);
> OpenID Connect Core sections 2 and 3.1.3.7 (https://openid.net/specs/openid-connect-core-1_0.html#IDToken,
> https://openid.net/specs/openid-connect-core-1_0.html#IDTokenValidation);
> RFC 9700 section 2.3 (https://datatracker.ietf.org/doc/html/rfc9700#section-2.3);
> RFC 8707 (https://datatracker.ietf.org/doc/html/rfc8707);
> OWASP ASVS 5.0, V9.2.2 to V9.2.4 (https://github.com/OWASP/ASVS/blob/v5.0.0/5.0/en/0x18-V9-Self-contained-Tokens.md).
> Open every link once and correct a section number or address that is wrong; the orchestrator took them from memory and from
> secondary sources.
>
> **Grounding.** Every OBSERVED claim below was read at `8e004760` (2026-12-26). Check each at the start.

## Objective

One issuer entry has one audience list today, and it applies to access tokens and ID tokens alike. An application that logs
users in and also accepts bearer tokens must therefore list its client id, and then the ID token of a login passes as an access
token when both are typed `JWT`. This plan gives each kind of token its own audience list, refuses a configuration in which one
value is valid for both kinds, and adds an optional list of claims an access token must carry. It documents the rule with its
references and names every changed setting for the consumers.

## Deliverables

1. **An audience per kind of token.** `IssuerConfig` gets two optional lists beside `expectedAudience`: one for access tokens and
   one for ID tokens (proposed property names `expected-access-token-audience` and `expected-id-token-audience`; keep them unless
   a name already in use forbids it). A kind with a list of its own is checked against that list only; a kind without one is
   checked against `expected-audience` as today. The other audience rules stay per kind as they are (`aud` required in an ID
   token, `access-token-audience-optional`, the `azp` fallback, `audience-validation-disabled`). The Quarkus extension reads the
   two properties per issuer and shows them where it shows the audience today (Dev UI, start log).
   Done-when: with `expected-access-token-audience=https://api` and `expected-id-token-audience=my-client` on one issuer, an ID
   token with `aud` `my-client` validates through `createIdToken` and is refused through `createAccessToken`, and an access token
   with `aud` `https://api` validates through `createAccessToken` and is refused through `createIdToken`; this is new behaviour
   and cannot be configured at `8e004760`. An issuer with `expected-audience` alone behaves as before (holds at `8e004760`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java:java-lombok, pm-dev-java:java-quarkus
   - Persona: implementer
2. **Secure by default: one value is not valid for both kinds.** When both lists of deliverable 1 are set and share a value, the
   configuration is refused when the `IssuerConfig` is built, with a message that names the value and the two settings. An
   explicit switch (proposed `shared-token-audience-allowed`, default `false`) accepts it, for an application whose API audience
   is its client id; the switch is logged at WARN at start. Nothing else relaxes the rule.
   Done-when: building such a configuration fails without the switch and succeeds with it; the Quarkus application fails at start
   with the same message. New behaviour.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:java-quarkus
   - Persona: implementer
3. **A required sign of an access token.** An optional list of claim names an access token must carry (proposed
   `access-token-required-claims`, for example `scope` or `client_id`); an access token that lacks one of them is refused with a
   security event and a log record of its own. The list is empty by default, and the documents say why: no claim is common to
   the access tokens of all providers (RFC 9068 requires `client_id`; check and state what Keycloak 26 issues). The setting
   applies to access tokens only. Do not refuse on `nonce`, `at_hash`, `c_hash` or Keycloak's `typ` claim.
   Done-when: with the list set, an ID token of the same audience is refused as an access token when it lacks the claim, and an
   access token that carries it validates. New behaviour.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:java-quarkus
   - Persona: implementer
4. **Tests.** Extend `TokenKindMatrixTest` or add a class beside it: the cells marked as the known limit of SA-1 are asserted as
   refused under the configuration of deliverable 1 and under that of deliverable 3, and stay asserted as accepted, and marked,
   under `expected-audience` alone. Tests for the refusal at build time and its switch, for every fallback rule per kind, for
   the Quarkus property mapping, and one integration test against Keycloak: an ID token of a login is refused as a bearer token
   when the issuer separates the audiences.
   Done-when: the new tests fail at `8e004760` where they assert new behaviour and pass after the change; the coverage of the
   changed classes does not fall; the integration tests pass.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java:junit-integration
   - Persona: module-tester
5. **Documents: thorough, brief and precise, with the references.** No sentence that restates another; a table where a rule has
   cases; every rule carries the link to the reference it rests on (list in the header of this spec).
   (a) `doc/validation/requirements.adoc`: a requirement for the audience per kind and its default refusal, and one for the
   required claims, with the next free ids; adjust VALIDATION-8.4 and VALIDATION-8.6 where they speak of the audience or of the
   limit of the `typ` header.
   (b) `doc/validation/threat-model.adoc` row S5 and its open recommendation: what now closes the substitution of an ID token
   for an access token, under which configuration, and what stays open under `expected-audience` alone.
   (c) `token-sheriff-validation/doc/configuration/security-settings.adoc`: one section "Telling the kinds of tokens apart" that
   states the three controls (`typ`, audience per kind, required claims), a decision table by what the provider issues, the
   defaults, and the references. `doc/validation/security-reference.adoc` and `architecture.adoc` where they state the old rule.
   (d) The Quarkus configuration reference (`quarkus-config-doc.adoc`) and `JwtPropertyKeys`: the new properties with type,
   default and one line each; replace the sample `expected-audience=your-client-id` by one that does not teach the client id
   as the audience of an API. Javadoc of `IssuerConfig` for every new member.
   (e) `doc/LogMessages.adoc` for every new record; `doc/developer/test-impl-mapping.adoc` for the new requirements.
   (f) An ADR for the decision (audience per kind, refusal of a shared value by default, required claims optional, no refusal on
   ID-token claims), with the references and the alternatives; next free number under `doc/adr/`.
   Done-when: every new setting appears in (c) and (d) with its default; every rule in (a) to (c) links its reference and every
   link resolves; no document states that one audience list applies to every token without naming the lists per kind.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-documents:ref-narrative-styles, pm-dev-java:javadoc, plan-marshall:manage-adr
   - Persona: documenter

Done-when for the plan: the Maven build of the changed modules and of every module that depends on `token-sheriff-validation`
passes, with the integration tests; the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed
read, never `0`); every review comment is answered and resolved.

## Standing Constraints

- Secure by default: a new check that can be on without refusing a token of a correctly configured provider is on; a relaxation
  is an explicit setting, logged at start. Where a default cannot be strict (deliverable 3), the document says why in one line.
- No behaviour change for an issuer that sets none of the new properties. Say so in the pull request, and prove it by the
  unchanged existing tests.
- **Hand-over to the consumers.** The pull request and the inbox message carry a section "Configuration surface" with, per new
  or changed setting: the property name, the `IssuerConfig` builder method, the type, the default, what is refused, and the
  log record. API Sheriff, Audit Notary and the NiFi extensions map their own configuration to `IssuerConfig`; the orchestrator
  writes their hand-over from this section, so it must be complete and exact.
- New public API (builder methods, getters, properties) is expected here; each gets a requirement id.
- A security-expert review of the changed lines runs before the merge; the lane has no audit step of its own.
- Do not touch main code of `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` or its deployment module, and not
  `doc/bff/`; they belong to PLAN-24.
- The epic `quality-report-2026-12` has staged plans on `token-sheriff-validation/` and `doc/validation/`. Merge `main` before the
  pull request and again before the merge; a conflict in a file another plan rewrote is resolved by keeping both changes, and
  named in the inbox message.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. The integration-test stack is one per
  machine. One heavy build at a time; a native build runs with `QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g` and `MAVEN_OPTS=-Xmx1g`.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: an issuer has one audience set, `expectedAudience`, and one switch `audienceValidationDisabled` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` § `expectedAudience` (line 134)
- OBSERVED: the audience check uses that one set for every kind and tells the kinds apart only when the claim is missing — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/AudienceValidator.java` § `validateAudience` (line 87) and `handleMissingAudience`
- OBSERVED: the claim validator takes audience and client id from the issuer configuration once — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenClaimValidator.java` § constructor (lines 87 to 95)
- OBSERVED: the Quarkus property is `sheriff.token.issuers.<name>.expected-audience` — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/JwtPropertyKeys.java` § `EXPECTED_AUDIENCE` (line 247)
- OBSERVED: the sample of the configuration reference sets `expected-audience=your-client-id` — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc` (line 20)
- OBSERVED: the matrix test marks the cells of the limit — read at `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/TokenKindMatrixTest.java` § `ACCEPTED_KNOWN_LIMIT` (line 296)
- OBSERVED: the claim names `scope` and `client_id` are known to the module — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/ClaimName.java` § `SCOPE`, `CLIENT_ID`
- HYPOTHESIS: the claim validator can tell the kind of the token it validates without a new public parameter — confirm/refute at `TokenClaimValidator.java` and `AudienceValidator.java` § `TokenContent.getTokenType` (verify-at-outline)
  - verdict: corroborated | checked_at: dec3cdcd88ecf8245737bcce2671e95a9defbd6e | by: client-framework-aspects/analyze | rescoped: n/a | evidence: landing message of PLAN-23, section Hypotheses; landings/PLAN-23.md
- HYPOTHESIS: Keycloak 26 puts `scope` into every access token and into no ID token, and puts no `client_id` into the access token of a user — confirm/refute with a token of the integration-test realm, `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/` (verify-at-outline)
  - verdict: corroborated | checked_at: dec3cdcd88ecf8245737bcce2671e95a9defbd6e | by: client-framework-aspects/analyze | rescoped: n/a | evidence: landing message of PLAN-23, section Hypotheses; landings/PLAN-23.md
- HYPOTHESIS: the six references in the header say what this spec takes from them, at the sections named — confirm/refute by opening each link (verify-at-outline)
  - verdict: corroborated | checked_at: dec3cdcd88ecf8245737bcce2671e95a9defbd6e | by: client-framework-aspects/analyze | rescoped: n/a | evidence: landing message of PLAN-23, section Hypotheses; landings/PLAN-23.md
- Verify-first clause: settle the three hypotheses before scoping. If the kind is not available to the claim validator without a public change, name the change in the pull request. If a reference does not say what the spec takes from it, drop the citation and report it; do not bend the rule to the citation.

## Expected Surface

- OBSERVED: `token-sheriff-validation/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`
- OBSERVED: `doc/validation/`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `doc/adr/`

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: staged plans of the epic `quality-report-2026-12` on `token-sheriff-validation/` and `doc/validation/` (see Standing Constraints); none of this epic.
- Adjacent to: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` and `doc/bff/`, left to PLAN-24; `token-sheriff-client/` § `IdTokenValidationBridge`, which checks the ID token of a login against the client and stays as it is.
- Not in this plan: the BFF default (PLAN-24); `secevent+jwt` and `token-introspection+jwt` as foreign types, the literal `typ` comparison of `LogoutTokenValidator` and `DpopProofValidator`, and a check of `expected-token-type` at start (`landings/PLAN-22.md` m1, m2, m4), which stay minors.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-23-token-kind-audience.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
