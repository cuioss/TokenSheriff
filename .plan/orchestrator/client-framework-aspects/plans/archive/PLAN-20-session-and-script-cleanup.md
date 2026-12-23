# PLAN-20: Cleanup — session module documentation, integration-container start script, step-up and refresh defects

epic: client-framework-aspects
workstream: WS-07

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged 2026-12-23 on the operator's word, from PLAN-07's landing and from PLAN-10 (its former deliverables 5 and 6).
> It runs beside PLAN-08 and touches no BFF extension module.

## Objective

Close what is left around the finished session module and the integration-test containers: the module has no README
or documentation hub, the container start script has three defects, and PLAN-07's merged code has two small
behaviour defects and one wrong Javadoc.

## Deliverables

1. **Module documentation** for `token-sheriff-session`.
   - `token-sheriff-session/README.adoc`: feature summary by package and a quick start.
   - `token-sheriff-session/doc/README.adoc`: a hub linking to `doc/session/`, in the shape of
     `token-sheriff-client/doc/README.adoc`.
   - The missing entries for the session module: the module table in `README.md`, the project structure in
     `AGENTS.md`, and the module list in `doc/README.adoc`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
2. **Integration-container start script**, in
   `token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh`.
   - The application containers run as a non-root user. Before they start, give that user write access to the log
     directory and to `target/jfr-output`, as the script already does for the retry probe.
   - Start the `jfr` image only when the caller asks for it (an explicit `DOCKER_IMAGE_TAG` or the JFR compose
     overlay). A leftover `:jfr` image must not win over `distroless`, and the script must not overwrite a tag the
     caller passed. The JFR profile's start execution in the module's `pom.xml` passes the tag it needs.
   - Keep a `LOG_TARGET_DIR` the caller passes. The script exports `${PROJECT_DIR}/target` unconditionally, so the
     `${wrk.results.dir}` of `benchmarking/benchmark-integration-wrk/pom.xml` has no effect; `target/` stays the
     default when none is passed.
   - Skills: pm-dev-oci:oci-standards, pm-dev-java:junit-integration
   - Persona: implementer
3. **A step-up with `max_age=0` can succeed.** Today `SessionStepUp.begin` accepts it, but the default
   `StepUpResultVerifier` has zero clock skew and measures the age at completion, so a fresh re-authentication is
   refused as stale once `auth_time` is a second old, and the transaction is used up. For `max_age=0` the
   authentication counts as fresh when its `auth_time` is not older than the start of the step-up, within the
   verifier's allowed skew. Behaviour for `max_age` above 0 does not change. CLIENT-12 and the SESSION-8 text say
   what is measured.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
4. **A refresh under a handle that a step-up retired does not report the session gone.**
   `SessionRefreshCoordinator` answers `GONE` when the handle stops resolving between the lookup and the token
   read, although the session lives under the new handle; a caller that clears the cookie on `GONE` can drop the new
   one. It answers an outcome whose Javadoc says the cookie is not to be cleared. A logged-out or expired session
   still answers `GONE`. In the same pass, correct the `ServerSessionBinding` class Javadoc that says a new grant is
   written only through `storeTokens`: `reissue` with tokens writes one too.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-java:javadoc
   - Persona: implementer

**Done when:**

- `verify` is green across the reactor, run through the build skill.
- `token-sheriff-session` has its README and documentation hub, every `xref:` in them resolves, and `README.md`,
  `AGENTS.md` and `doc/README.adoc` name the module.
- After a start on a fresh `target/`, the application under test has written `quarkus.log`; a JFR run starts without
  a restart loop and leaves a recording; with a `:jfr` image present, the default integration-test start runs
  `distroless`; a `LOG_TARGET_DIR` passed by the caller is where `quarkus.log` appears. A step that only a run can
  show is run, or reported as not run.
- A test with a controlled clock completes a `max_age=0` step-up some seconds after `auth_time` and fails at
  `e32fb276`; an `auth_time` older than the start of the step-up is refused.
- A test retires the handle between the lookup and the token read, gets an outcome other than `GONE`, and fails at
  `e32fb276`; a logged-out session still gets `GONE`.
- The existing integration tests hold at `e32fb276` and after.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review, with
  the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- `token-sheriff-session` and the engine stay framework-neutral: no Quarkus, Vert.x or CDI.
- Do not touch `token-sheriff-bff-quarkus`, its deployment module, `bom/pom.xml` or
  `token-sheriff-quarkus-parent/pom.xml`: PLAN-08 is changing them.
- Deliverable 3 must not let an older authentication pass than passes today for `max_age` above 0.
- Build and test with Maven through the project's build skill. Failsafe 3.6.0 ignores `-DskipTests`, so always pass
  `-DskipITs` when ITs must be skipped.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: `start-integration-container.sh` gives write access only to the retry-probe log directory, prefers a `token-sheriff-integration-tests:jfr` image over `distroless` overwriting `DOCKER_IMAGE_TAG`, and exports `LOG_TARGET_DIR` unconditionally; the application images run as `USER nonroot` and `USER 1001` — script and Dockerfiles read 2026-12-22. The resulting runtime failures were reported by an audit session and not re-run.
  - verdict: corroborated | checked_at: e32fb276 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: script lines 33-44, 73, 123 and both USER lines
- OBSERVED: `token-sheriff-session` has no `README.adoc` and no `doc/` folder; the other three modules have both — directory listing 2026-12-22.
  - verdict: corroborated | checked_at: e32fb276 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: token-sheriff-session holds only pom.xml and src
- OBSERVED: `SessionStepUp` refuses only a negative `max_age`, and `StepUpResultVerifier`'s default constructor has a zero clock skew and compares the age at completion — `SessionStepUp.java:321`, `StepUpResultVerifier.java:108,257` at `aab711a7`.
  - verdict: corroborated | checked_at: e32fb276 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: SessionStepUp 322 and StepUpResultVerifier 107-109, 256-260
- OBSERVED: `SessionRefreshCoordinator` answers `GONE` when the token read is empty and the handle no longer resolves — `SessionRefreshCoordinator.java:260-263` at `aab711a7`; the class Javadoc of `ServerSessionBinding` (line 65) omits the grant written by `storeOrEnd`.
  - verdict: corroborated | checked_at: e32fb276 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: SessionRefreshCoordinator 260-263 and ServerSessionBinding 65

## Expected Surface

- OBSERVED: `token-sheriff-session/src/`
- HYPOTHESIS: `token-sheriff-session/README.adoc` — new file
- HYPOTHESIS: `token-sheriff-session/doc/` — new folder
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierTest.java`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/session/`
- OBSERVED: `doc/developer/test-impl-mapping.adoc` [append]
- OBSERVED: `doc/README.adoc`
- OBSERVED: `README.md`
- OBSERVED: `AGENTS.md`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml`

## Dependencies and Sequencing

- Depends on: PLAN-07
- Overlaps with: PLAN-08 appends to `doc/developer/test-impl-mapping.adoc` too (one file, not a block). PLAN-10 shares
  `doc/README.adoc`, `README.md`, `AGENTS.md`, the session README and the integration-test module, and runs after
  this plan.
- Adjacent to: PLAN-08's step-up edge. It may refuse `max_age=0` or allow a clock skew as a workaround; this plan
  does not touch it, and the landing says whether that workaround can go.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-20-session-and-script-cleanup.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
