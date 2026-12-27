# PLAN-24: The BFF separates login and bearer tokens by default (SA-1, second part, BFF)

epic: client-framework-aspects
workstream: WS-10

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-26 on the operator's word, with PLAN-23. It applies the settings of PLAN-23 in the BFF extension, where the
> gap of SA-1 arises: one issuer entry serves the login and the bearer endpoints.
>
> **Not to be emitted before** PLAN-23 has landed AND the operator has released main code of
> `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` for a plan (a watch of the epic `quality-report-2026-12` asks for
> that question before any plan touches it).
>
> **Grounding.** The OBSERVED claims were read at `8e004760` (2026-12-26). PLAN-23 has landed as #1073 (`dec3cdcd`): the settings
> are `expected-access-token-audience`, `expected-id-token-audience`, `shared-token-audience-allowed` and
> `access-token-required-claims`; `IssuerConfig` refuses a value shared by both kinds at build once a list per kind is set. Read
> `landings/PLAN-23.md` first. The guide lines of the first claim have moved to 158 to 167.

## Objective

An application with the BFF extension that also accepts bearer tokens is told today to list its client id beside the audience
of its API, and that makes the ID token of a login a valid bearer token. With the audience per kind of PLAN-23 the extension can
do the right thing without a setting: the ID token of a login is checked against the client, and the audience the integrator
configures is that of the API alone. This plan makes that the default, refuses the old shape at start unless it is accepted
explicitly, and rewrites the guide.

## Deliverables

1. **The ID-token audience comes from the client.** For the issuer of the login, the extension sets the ID-token audience of
   PLAN-23 to `sheriff.client.client-id` when the integrator has not set one. `expected-audience` (or the access-token audience)
   then names the API alone, and a login no longer needs the client id in it. An explicit ID-token audience of the integrator
   wins.
   Done-when: an application with `expected-audience=https://api` and no client id in any audience list logs a user in, and the
   ID token of that login is refused as a bearer token on an endpoint without a required scope. New behaviour: at `8e004760`
   the login is refused with that configuration.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:java-cdi
   - Persona: implementer
2. **Secure by default: the client id is not an audience of bearer tokens.** When the audience list that applies to access
   tokens of the login's issuer contains the client id, the application refuses to start, with a message that names the
   setting and the two ways out: remove the client id from the list, or accept it with the switch of PLAN-23 (an application
   whose API audience is its client id). An application that only logs users in (`audience-validation-disabled=true`) is not
   affected. The accepted case is logged at WARN at start.
   Done-when: the start fails for `expected-audience=my-client,https://api` with client id `my-client`, and succeeds with the
   switch set; a test for each. New behaviour.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java-cui:cui-logging
   - Persona: implementer
3. **Integration test.** In the integration-test application: a login, then the ID token of that login sent as
   `Authorization: Bearer` to a bearer endpoint without a required scope is answered with 401; an access token for the API is
   accepted. The test application's configuration is changed to the new shape.
   Done-when: the test fails at the base of the plan and passes after the change; the other BFF integration tests stay green.
   - Skills: pm-dev-java:junit-integration, pm-dev-java:junit-core
   - Persona: integration-tester
4. **Documents: brief and precise, with the references.**
   (a) `doc/bff/integrator-guide.adoc`: replace the bullets "Set two audiences when you also accept bearer tokens" and "Require a
   scope on every endpoint that takes a bearer token" by the new rule: one audience, that of the API; what the extension does
   for the ID token; when the start fails and how to accept it; when a required scope or `expected-token-type` is still worth
   setting. Link the section of `security-settings.adoc` that PLAN-23 wrote and the references it names; do not repeat it.
   (b) `doc/bff/requirements.adoc` (next free id) and `doc/bff/threat-model.adoc`: the requirement and the threat it answers.
   (c) The BFF configuration reference and "When the start fails" in the guide: the new refusal with its message.
   (d) ADR-0033 or the ADR of PLAN-23, whichever states the rule: one clause for the BFF default.
   Done-when: the guide no longer tells an integrator to list the client id as an audience; every new refusal is in "When the
   start fails"; every link resolves.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-documents:ref-narrative-styles
   - Persona: documenter

Done-when for the plan: the Maven build with the integration tests passes; the pull request's open new-code Sonar findings are
read at the head (`unknown` for a failed read, never `0`); every review comment is answered and resolved.

## Standing Constraints

- Secure by default: the refusal at start is on; the only relaxation is the explicit switch, logged at start.
- **Hand-over to the consumers.** The pull request and the inbox message carry a section "Configuration surface": per changed
  setting or default the property, its default, what now fails at start and the message. API Sheriff keeps its own BFF and
  maps its configuration to these modules; the orchestrator writes its hand-over from this section.
- Touch main code of the BFF extension only for deliverables 1 and 2. Report anything else found there; do not fix it here.
- A security-expert review of the changed lines runs before the merge.
- The epic `quality-report-2026-12` has staged plans on the BFF extension and `doc/bff/`. Merge `main` before the pull request
  and again before the merge; name every conflict in the inbox message.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. The integration-test stack is one per
  machine. One heavy build at a time; a native build runs with `QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g` and `MAVEN_OPTS=-Xmx1g`.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the guide tells an integrator to list the client id beside the audience of the API, and to require a scope because of it — read at `doc/bff/integrator-guide.adoc` § "Set two audiences when you also accept bearer tokens" (lines 162 to 177)
- OBSERVED: the ID token of a login is also checked against the client by the client module — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java` § class (line 53)
- OBSERVED: the last BFF requirement is `BFF-11` — read at `doc/bff/requirements.adoc` (line 339)
- HYPOTHESIS: PLAN-23 landed an ID-token audience, an access-token audience and a switch for a shared value on `IssuerConfig`, under the names its spec proposes — confirm/refute at the landing record `landings/PLAN-23.md` and `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` (verify-at-outline)
  - verdict: corroborated | checked_at: dec3cdcd88ecf8245737bcce2671e95a9defbd6e | by: client-framework-aspects/analyze | rescoped: n/a | evidence: IssuerConfig.java at dec3cdcd: expectedAccessTokenAudience, expectedIdTokenAudience, sharedTokenAudienceAllowed; landings/PLAN-23.md
- HYPOTHESIS: the BFF extension can set a default on the issuer configuration of the validation extension before the validator is built — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/` § the producer, and `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/IssuerConfigResolver.java` (verify-at-outline)
  - verdict: corroborated | checked_at: cadeaa9f47a9a27535ba1ef933bf72bc1c864df9 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: at configuration level: LoginIssuerAudienceDefault answers the key; the producer has no seam; landings/PLAN-24.md L2-1
- HYPOTHESIS: the extension knows which issuer entry is that of the login — confirm/refute at the same producer § the comparison of the issuer identifier with the client's issuer (verify-at-outline)
  - verdict: contradicted | checked_at: cadeaa9f47a9a27535ba1ef933bf72bc1c864df9 | by: client-framework-aspects/analyze | rescoped: yes | evidence: no such comparison existed; the lane added LoginIssuerAudience, entry whose issuer-identifier equals sheriff.client.issuer
- Verify-first clause: if PLAN-23 landed other names or no switch, use what it landed and say so. If the BFF extension cannot set the default without a change in the validation extension, name that change; it is in the surface below.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`
- OBSERVED: `doc/bff/`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/IssuerConfigResolver.java` (only if the default cannot be set from the BFF extension)
- HYPOTHESIS: `doc/adr/` (one clause, deliverable 4 (d))

## Dependencies and Sequencing

- Depends on: PLAN-23
- Overlaps with: staged plans of the epic `quality-report-2026-12` on the BFF extension and `doc/bff/` (see Standing Constraints).
- Adjacent to: `token-sheriff-validation/`, changed by PLAN-23 and not here.
- Not in this plan: any other finding of the BFF extension.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-24-bff-token-kind-default.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
