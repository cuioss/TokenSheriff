# PLAN-14: Validation extension for Quarkus: an application without a REST stack

epic: quality-report-2026-12
workstream: WS-05

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Two deliverables. They settle a defect that PLAN-12 (#1113) may have brought to `main`: L3-1 and L3-7 of
> `landings/PLAN-12.md` in this epic. It has no id in the quality report. The operator decided on 2026-12-31 to stage it.
>
> **Size.** One small pull request, about 8 files.
>
> **Grounding.** Every OBSERVED claim was read at `8696934d` (2026-12-31). The defect was not reproduced: deliverable 1 does that
> first.

## Objective

PLAN-12 removed `quarkus-hibernate-validator` from the validation extension, and `jakarta.ws.rs-api` came with it. The extension
has RESTEasy only as an optional dependency, but always registers beans that need the JAX-RS API. An application that brings no
REST stack of its own may fail to build or to start. This plan shows whether it does, and makes such an application work.

## Deliverables

1. **Prove it with an application that has no REST stack** (L3-1, major). Take an application that depends on the published runtime
   artifact and on nothing that brings JAX-RS, as a consumer would. A `QuarkusUnitTest` of the deployment module does not show it,
   when that module has a REST stack on its own class path: read the resolved class path first, and leave out what a consumer does
   not get. Build and start the application, and validate one token through the injected `TokenValidator`. Keep the proof as a test
   that runs in the normal build, if that is possible without a new module; otherwise say in the pull request why it is not.
   Record as well what happened with the last version before #1113.
   Done-when: the pull request quotes the outcome of the build and of the start at `8696934d`, with the resolved dependency tree;
   when it fails there, a test of the build fails at `8696934d` and passes after deliverable 2.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-core
   - Persona: module-tester
2. **The extension brings what it registers** (L3-1, L3-7). Default: declare `jakarta.ws.rs-api` as a direct dependency of the
   runtime module, in the form the client extension uses. The operator has agreed to this one dependency. When deliverable 1 shows
   that the API alone is not enough, register `CustomAccessLogFilter`, `ProblemDetailExceptionMapper` and
   `BearerTokenInterceptor` only when a REST stack is present; `@BearerAuth` in an application without one must then fail the
   build and never be ignored. When deliverable 1 shows that nothing fails, declare the API anyway, because the main code imports
   it, and say so. Look for other types that came with the removed validator and are still used.
   Done-when: the application of deliverable 1 builds, starts and validates a token; every package the main code of the runtime
   module imports comes from a direct dependency, from the parent or from Quarkus itself, shown by a dependency analysis in the
   pull request; the tests with a REST stack pass unchanged; the README says what an application without REST gets.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security, pm-documents:ref-asciidoc
   - Persona: implementer

Done-when for the plan: every deliverable above meets its Done-when or is named as left out; the build of the validation
extension and of the modules that depend on it passes; the integration tests pass; the Sonar read at the head shows no open
new-code finding (a failed read is `unknown`, never `0`); every review comment is answered and resolved.

## Standing Constraints

- `@BearerAuth` either protects a method or fails the build. No change of this plan may let a request through without a token.
- No other new dependency without the operator's word. Do not bring back `quarkus-hibernate-validator`.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, so the orchestrator can write the
  hand-off notes for API Sheriff, Audit Notary and the NiFi extensions.
- Pre-1.0: no deprecation; change or remove.
- Start the integration-test command with `maven run --env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel
  --timeout 1800`, as a background command. One integration stack per machine. Host port 1090 was dead on the build machine for
  the runs of PLAN-04, PLAN-07 and PLAN-12: check it with the stack up (`AGENTS.md`, One Integration Stack per Machine).
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the runtime module declares RESTEasy as optional and no JAX-RS API — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/handle-open | rescoped: n/a | evidence: quarkus-resteasy is optional; no ws.rs-api entry in the file
- OBSERVED: the filter and the interceptor are registered without a condition — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/handle-open | rescoped: n/a | evidence: addBeanClass for CustomAccessLogFilter and BearerTokenInterceptor; a search finds no capability check in the deployment module
- OBSERVED: the client extension declares the API directly — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/pom.xml`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/handle-open | rescoped: n/a | evidence: jakarta.ws.rs-api at pom.xml:38-41
- HYPOTHESIS: an application without a REST stack fails to build or to start — confirm/refute with deliverable 1 at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml` (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/handle-open | rescoped: n/a | evidence: Needs a build; another Quarkus extension the runtime module depends on may still bring the API

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml` (class path of the test)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java` (only when the API alone is not enough)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthEnforcement.java` (same condition)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/NoRestStackBootTest.java` (new test; the name is a proposal)
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new test class) [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-03 and PLAN-08 (the same extension)
- Adjacent to: PLAN-12, which removed the validator (#1113)

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-14-rest-api-dependency.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
