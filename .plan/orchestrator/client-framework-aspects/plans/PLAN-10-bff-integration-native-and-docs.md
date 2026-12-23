# PLAN-10: `token-sheriff-bff-quarkus` — Keycloak integration tests, native image, integrator's guide

epic: client-framework-aspects
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). ADR-0033 Q1 accepted the extension.
>
> ⛔ **Open before this plan is emitted (operator decision).** ADR-0033's binding CI mitigation says only
> the BFF login integration test joins the integration-test module. The suite below also covers logout,
> back-channel logout, CSRF, `503`, session-info and step-up. Either the suite is narrowed or the
> mitigation is amended.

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

On the operator's word (2026-12-22) the plan also closes the session module's missing module
documentation and three defects in the integration-container start script.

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
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-documents:ref-svg-diagrams
   - Persona: documenter
5. **Module documentation** (operator, 2026-12-22).
   - `token-sheriff-session/README.adoc`: feature summary by package and a quick start.
   - `token-sheriff-session/doc/README.adoc`: a hub linking to `doc/session/` and to the integrator's
     guide, in the shape of `token-sheriff-client/doc/README.adoc`.
   - The missing entries: the module table in `README.md` (session module and BFF extension), the
     project structure in `AGENTS.md`, and the module list in `doc/README.adoc`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. **Integration-container start script** (operator, 2026-12-22), in
   `token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh`.
   - The application containers run as a non-root user. Before they start, give that user write access to
     the log directory and to `target/jfr-output`, as the script already does for the retry probe.
   - Start the `jfr` image only when the caller asks for it (an explicit `DOCKER_IMAGE_TAG` or the JFR
     compose overlay). A leftover `:jfr` image must not win over `distroless`, and the script must not
     overwrite a tag the caller passed. The JFR profile's start execution in the module's `pom.xml`
     passes the tag it needs.
   - Keep a `LOG_TARGET_DIR` the caller passes. The script exports `${PROJECT_DIR}/target`
     unconditionally, so the `${wrk.results.dir}` of `benchmarking/benchmark-integration-wrk/pom.xml`
     has no effect; `target/` stays the default when none is passed.
   - Skills: pm-dev-oci:oci-standards, pm-dev-java:junit-integration
   - Persona: implementer

**Done when:**

- The new ITs pass in CI against the native container: they are new and fail at the PLAN-09 merge commit.
- The existing integration tests hold at `9c242518` and after.
- The integrator's guide embeds the diagrams named in deliverable 4; every `image::` and `xref:` in it
  resolves; every `sheriff.bff.*` key it names is in the configuration reference; its snippets match the
  integration-test application.
- The integrator's guide is linked from `doc/README.adoc` and from the session module's README.
- `token-sheriff-session` has its README and documentation hub, and `README.md`, `AGENTS.md` and
  `doc/README.adoc` name the module.
- After a start on a fresh `target/`, the application under test has written `quarkus.log`; a JFR run
  starts without a restart loop and leaves a recording; with a `:jfr` image present, the default
  integration-test start runs `distroless`; a `LOG_TARGET_DIR` passed by the caller is where
  `quarkus.log` appears.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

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
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: quarkus-parent integration-tests and e-2-e-playwright modules
- OBSERVED: Audit Notary's ITs against Keycloak cover cookie flags, logout, CSRF and the return address — read at `Audit-Notary/integration-tests/src/test/java/` § `WebLoginIT`, `LogoutIT`, `CsrfIT`, `ReturnAddressIT` (leaf report). They are the model for the flows, not code to copy.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: Audit-Notary WebLoginIT LogoutIT CsrfIT ReturnAddressIT
- HYPOTHESIS: the integration tests already run a Keycloak realm that can be extended with a back-channel logout client and an `acr` level — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/` § the realm import file (verify-at-outline).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: Keycloak realm files exist without acr map or backchannel url
- HYPOTHESIS: the integration-test application is already built natively in CI — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml` § native profile (verify-at-outline).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: integration-tests workflow builds native
- OBSERVED: `start-integration-container.sh` gives write access only to the retry-probe log directory, and prefers a `token-sheriff-integration-tests:jfr` image over `distroless`, overwriting `DOCKER_IMAGE_TAG`; the application images run as `USER nonroot` and `USER 1001` — script and Dockerfiles read 2026-12-22 at `f6e5b2a7`. The resulting runtime failures were reported by an audit session and not re-run.
- OBSERVED: `token-sheriff-session` has no `README.adoc` and no `doc/` folder; the other three modules have both — directory listing 2026-12-22 at `f6e5b2a7`.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`
- HYPOTHESIS: `doc/bff/` — documentation set (verify-at-outline)
- OBSERVED: `doc/README.adoc`
- OBSERVED: `doc/resources/diagrams/` — where the repository keeps its SVG diagrams
- HYPOTHESIS: `token-sheriff-session/README.adoc` — new file
- HYPOTHESIS: `token-sheriff-session/doc/` — new folder
- OBSERVED: `README.md`
- OBSERVED: `AGENTS.md`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-09, PLAN-07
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
