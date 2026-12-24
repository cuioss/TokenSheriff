# PLAN-10: `token-sheriff-bff-quarkus` — Keycloak integration tests, native image, integrator's guide

epic: client-framework-aspects
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). ADR-0033 Q1 accepted the extension.
>
> **Decided by the operator (2026-12-23).** The suite below stays as wide as it is, and this plan amends ADR-0033's
> binding CI mitigation, which allowed only the BFF login integration test (deliverable 5).
> The integration-test stack is one per machine: do not run it beside another plan that starts the stack.
>
> **Re-grounded on the merged PLAN-08 and PLAN-09 (`ea419013`, 2026-12-23).** What the code there means for this plan:
> - `doc/bff/` holds the requirements, architecture and threat model. `doc/README.adoc` says that the integration tests, the
>   native build and the user guide are not written yet: correct that sentence.
> - The configuration reference is a `quarkus-config-doc.adoc` in the extension module, as the client extension has one.
> - `ClientEngine.redeem` with a real token response, and a refresh against a real provider, are proven nowhere before this
>   plan's integration tests.
> - The guide has to say: a permission on `/*` needs a `permit` rule for the extension's paths; behind a proxy
>   `quarkus.http.proxy.*` must be set; one login at a time per browser; with several replicas a back-channel logout reaches
>   one of them only; DPoP-bound sessions are not refreshed; a role-policy `403` counts as access.
> - Known defect, not in scope unless a deliverable below names it: the `401` of a REST endpoint protected by
>   `@Authenticated` or `@RolesAllowed` has no body (`landings/PLAN-09.md` L3-1). Do not assert that as intended behaviour.

## Objective

Prove the extension end to end, against a real identity provider and in native mode, and document it for
the first consumer.

The integration tests run against Keycloak in `token-sheriff-quarkus-integration-tests`. They cover:

- login with a return address, the callback, the session cookie's flags, and the identity reaching a
  protected resource;
- logout ending the session;
- a back-channel logout ending the session;
- the CSRF refusals;
- the full pending-login store answering `503`;
- the session-info sentinel answering `401` before login and the curated view after it, with repeated
  polls leaving the idle deadline unchanged;
- one step-up into the same session.

CI runs the integration tests against the native container only (there is no JVM lane), so these flows
are proven against a native image. The
integrator's guide, written for a consumer like Audit Notary and illustrated with diagrams, shows step by
step how to integrate the layer: the configuration, the hooks, and what the application still owns.

## Deliverables

1. **Integration-test wiring.** The new runtime artifact at compile scope and the deployment artifact at
   test scope in `token-sheriff-quarkus-integration-tests/pom.xml`; a protected test resource; the
   Keycloak realm additions. Reuse `KeycloakAdminSupport.createBackChannelLogoutClient` and the
   runtime-client pattern of `BackChannelLogoutSpecIT` (the new client points at the application, not at
   the capturing sink); add an `acr.loa.map` for step-up.
   - Skills: pm-dev-java:junit-integration, pm-dev-java:java-quarkus
   - Persona: integration-tester
2. **The IT suite** for the flows in the Objective, using the existing integration-test conventions
   (Failsafe, `*IT`).
   - Skills: pm-dev-java:junit-integration, pm-dev-java-cui:cui-http-testing
   - Persona: integration-tester
3. **Native proof.** The same IT suite passes against the native build of the integration-test
   application, so the extension's own native registration (PLAN-08) is proven.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-integration
   - Persona: integration-tester
4. **Integrator's guide and reference documentation** in the `doc/bff/` set.
   - `doc/bff/integrator-guide.adoc` is the entry point, written for a developer who does not know this
     reactor. It goes in the order an integrator works: which layer and artifact to depend on; the
     client registration at the identity provider (redirect URI, back-channel logout URI, client
     authentication); dependencies; a minimal working configuration; protecting a route and reading the
     identity; login with a return address, logout and back-channel logout; CSRF for the application's
     own state-changing requests; step-up; each hook (`ReturnAddressPolicy`, `SessionAugmentor`,
     `StepUpRequirement`, `SessionViewContributor`) with a short example; the session module's SESSION-7
     listener for closing long-lived connections (the extension exposes no CDI event for it unless
     PLAN-09 adds one); "what stays in your application" (addendum §7); the per-process limitation and
     what it means for running more than one instance; boot-validation failures and how to fix them.
   - The guide also has a section for integrating the session module without the Quarkus extension:
     what the host supplies (the binding seam, cookies, HTTP) and what the module does itself.
   - **Diagrams for orientation** (operator requirement), as SVG under `doc/resources/diagrams/`,
     embedded with a descriptive alt text: the components and who talks to whom (browser, application
     with the extension, session module, client engine, identity provider); the login sequence; an
     authenticated request with token refresh; logout and back-channel logout; where each hook and each
     part the application owns plugs in.
   - The guide's Java and configuration snippets are taken from the integration-test application, so the
     ITs prove them.
   - A configuration reference for `sheriff.bff.*`, generated with `quarkus-config-doc` as the client
     and validation extensions do.
   - Link the guide from `doc/README.adoc` and from the session module's README and documentation hub (both
     created by PLAN-20), and add the BFF extension to the module table in `README.md` and to the project
     structure in `AGENTS.md`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-documents:ref-svg-diagrams
   - Persona: documenter
5. Amend ADR-0033's binding CI mitigation by a dated follow-up (operator decision 2026-12-23): the BFF integration suite of this plan joins the integration-test module, not only the login test, because logout, back-channel logout, CSRF, the full pending-login store, session-info and step-up can only be proven against a real identity provider and the native image. The new modules still stay out of the end-to-end module list. State the measured CI time before and after against the Q12 build-cost trigger of about 20 minutes
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. Close the four minor defects of the PLAN-20 landing. (a) The step-up sequence in the session architecture document stores the start instant in the transaction and shows the verify form that takes it. (b) The session threat model says that auth_time is the provider's clock and the start is the application's, and what drift in each direction does to a max_age=0 step-up. (c) The integration-test and multi-IDP start executions pin the distroless image as their build executions do, so an image tag or JFR overlay exported in the shell cannot run the tests against another image. (d) The start script's missing-image message names the profile that builds the image asked for
   - Skills: pm-documents:ref-asciidoc, pm-dev-oci:oci-standards, pm-dev-java:junit-integration
   - Persona: implementer

**Done when:**

- The new ITs pass in CI against the native container: they are new and fail at the PLAN-09 merge commit.
- The existing integration tests hold at `9c242518` and after.
- The integrator's guide embeds the diagrams named in deliverable 4; every `image::` and `xref:` in it
  resolves; every `sheriff.bff.*` key it names is in the configuration reference; its snippets match the
  integration-test application.
- The integrator's guide is linked from `doc/README.adoc`, the session module's README and its documentation hub,
  and `README.md` and `AGENTS.md` name the BFF extension.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.
- ADR-0033 names the wider suite in its CI mitigation or a dated follow-up linked from it, with the measured CI times
- The step-up diagram and the threat model agree with SessionStepUp and StepUpResultVerifier; with DOCKER_IMAGE_TAG=jfr exported and a jfr image present, the integration-test start runs distroless or refuses; asking for a missing jfr image names the jfr profile

## Standing Constraints

- Failsafe 3.6.0 ignores `-DskipTests`, so always pass `-DskipITs` when ITs must be skipped. Never let an
  unintended IT run poison the JaCoCo gates (project memory).
- Do not change existing ITs' expectations. New flows get new IT classes.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: the integration-test module and an e2e Playwright module exist under the quarkus parent — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/` and `token-sheriff-quarkus-parent/e-2-e-playwright/` § directory listing (orchestrator ls 2026-11-23).
  - verdict: corroborated | checked_at: ea419013 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: quarkus-parent holds the integration-tests and e-2-e-playwright modules
- OBSERVED: Audit Notary's ITs against Keycloak cover cookie flags, logout, CSRF and the return address — read at `Audit-Notary/integration-tests/src/test/java/` § `WebLoginIT`, `LogoutIT`, `CsrfIT`, `ReturnAddressIT` (leaf report). They are the model for the flows, not code to copy.
  - verdict: corroborated | checked_at: ea419013 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: Audit-Notary WebLoginIT LogoutIT CsrfIT ReturnAddressIT present in the local checkout
- HYPOTHESIS: the integration tests already run a Keycloak realm that can be extended with a back-channel logout client and an `acr` level — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/` § the realm import file (verify-at-outline).
  - verdict: corroborated | checked_at: ea419013 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: four Keycloak realm files; none has an acr.loa.map; the back-channel client is created by KeycloakAdminSupport
- HYPOTHESIS: the integration-test application is already built natively in CI — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml` § native profile (verify-at-outline).
  - verdict: corroborated | checked_at: ea419013 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: integration-tests pom distroless profile builds native in a container; merge-group integration run passed on PR 1040

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`
- OBSERVED: `doc/bff/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` — the configuration reference (deliverable 4)
- OBSERVED: `doc/README.adoc`
- OBSERVED: `doc/resources/diagrams/` — where the repository keeps its SVG diagrams
- HYPOTHESIS: `token-sheriff-session/README.adoc` — created by PLAN-20
- HYPOTHESIS: `token-sheriff-session/doc/` — created by PLAN-20
- OBSERVED: `README.md`
- OBSERVED: `AGENTS.md`
- OBSERVED: `doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc`
- OBSERVED: `doc/session/architecture.adoc`
- OBSERVED: `doc/session/threat-model.adoc`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-09, PLAN-07, PLAN-20
- Sequencing note: PLAN-14 is the documentation baseline and runs first.
- Overlaps with: PLAN-09 shares `doc/bff/` and `doc/README.adoc`, and is already sequenced.
- Adjacent to: `token-sheriff-quarkus-parent/e-2-e-playwright/` (left untouched unless the outline finds
  that a browser test is the only way to prove the callback page).

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-10-bff-integration-native-and-docs.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
