# PLAN-11: Validation extension for Quarkus: close the gaps of the new start and build checks

epic: quality-report-2026-12
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Five deliverables. They fix defects that PLAN-02 (#1094) brought to `main`; the analysis of its landing found
> them. They have no id in the quality report. This plan names them by the ids of
> `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/landings/PLAN-02.md` (path from the main
> checkout): L3-1, L3-2, L3-3 and four rows of its table of minors.
>
> **Size.** One small pull request, about 15 files.
>
> **Grounding.** Every OBSERVED claim was read at `3d3ae043` (2026-12-29). No defect was reproduced by a run: write the
> failing test first.

## Objective

`@BearerAuth` promises that an annotation either protects a method or fails the build, and the configuration check promises
to refuse only what the extension would misread. Both checks have gaps: one lets a sub-resource answer without a token, the
others refuse valid applications. This plan closes them and keeps every refusal that is right today.

## Deliverables

1. **An inherited locator is read too** (L3-1, major). `refuseInstancesCreatedByBeans` parses the class file of each bean
   class and nothing else. A method that returns `new SubResource()` and is inherited from a superclass, or is the default
   method of an interface, is never read. When `SubResource` is itself a bean with `@BearerAuth`, the build passes and no
   interceptor runs for that instance. Read the methods a bean inherits as well, from every superclass and interface of a
   bean class whose class file can be read. The message names the bean and the class that declares the method. A method the
   bean overrides is not one it runs: do not refuse for it, unless the override calls it. State in the Javadoc and in
   VALIDATION-11.3 what stays unseen.
   Done-when: a boot test with a locator in an abstract superclass and one with a locator in an interface default method
   build at `3d3ae043`; after the change both fail the build with a message that names the locator. An inherited method that
   returns an instance taken from the container still builds (holds at `3d3ae043`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-cdi, pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
2. **Generic supertypes do not break the build** (L3-2, major; and the row on a generic default method). `signature` compares
   erased declared types, and `businessMethods` keeps the generic method beside the override that implements it. A class
   `UserResource extends Crud<User>` with `@BearerAuth` and its own `create(User)` is refused because of `create(Object)`,
   which ArC does not intercept: the bridge method leads to the override. Decide with the type arguments of the bean, or with
   the bridge methods as ArC does, which method runs, and use one rule in `businessMethods`, `runMethod` and `isIntercepted`.
   Cover an abstract and a concrete generic superclass method, a generic default method, and `@BearerAuth` on the generic
   declaration with the override repeating it. An override that asks for fewer scopes, roles or groups than the generic
   method it overrides stays a refusal.
   Done-when: each of the four shapes with a complete annotation fails the build at `3d3ae043`; after the change each builds,
   and a request without a token gets 401 at the override. An override with fewer requirements is refused, with a test. A
   generic method the bean inherits without overriding is still enforced or refused (holds at `3d3ae043`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-cdi, pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
3. **The method that runs is found correctly** (two rows of the table of minors). `runMethod` takes a private method of a
   superclass for the one that runs, although it only hides a secured default method of an interface, and the build is refused
   wrongly. The exemption for the methods of `Object` looks at the annotations of the declared method only: a `toString()` that
   is a resource method through the JAX-RS annotations of an interface is exempt, although a caller reaches it.
   Done-when: a private superclass method beside a secured interface default builds after the change and is refused at
   `3d3ae043`; a `toString()` with `@GET` on the interface is treated as a business method after the change and is skipped
   at `3d3ae043`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-cdi, pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: implementer
4. **Names from a `.env` file are accepted like environment variables** (L3-3, major). SmallRye reads a `.env` file with the
   same source class as the environment and lists each variable under its dotted name as well. `ConfigurationGuard` knows the
   names of `System.getenv()` only, so every key with a dash that is set only in `.env` is refused as unknown and the
   application does not start. Take the names from every configuration source that spells names like the environment, not
   from the process alone. Settle at the start whether a variable of a profile (`_PROD_SHERIFF_TOKEN_...`) is refused as
   well, and whether other sources of that form exist (secrets directories are one candidate). A name in `.env` that names no
   key stays refused. VALIDATION-11.4 and the configuration document say "environment variable": name the `.env` file there.
   Done-when: a start with `SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS` and an issuer identifier only in `.env` fails at `3d3ae043` and
   succeeds after the change; an unknown name in `.env` is refused with a test; the profile case has a test or a sentence that
   says why it cannot occur.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
5. **Port 0 is no public origin** (one row of the table of minors). `isOrigin` accepts every port up to 65535, so
   `https://api.example.com:0` passes the start check and no proof can match it. Accept no port, or 1 to 65535.
   Done-when: port 0 is accepted at `3d3ae043` and refused after the change; port 65535 and no port are accepted (holds at
   `3d3ae043`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: implementer

Done-when for the plan: every deliverable above meets its Done-when or is named as left out; the build of the validation
extension and of the modules that depend on it passes; the integration tests pass; the pull request changes at most 100
files; the Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`); every review
comment is answered and resolved; the pull request names every id.

## Standing Constraints

- A gap in the first deliverable lets a request through without a token. Do not trade it for a build that passes: where a
  case cannot be decided from the class files, refuse with a message or name the limit in VALIDATION-11.3.
- Write the failing test of each deliverable first. A defect that does not reproduce is dropped and named in the inbox
  message.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, so the orchestrator can write the
  hand-off notes for API Sheriff, Audit Notary and the NiFi extensions.
- No new dependency, no new public API and no new setting.
- Pre-1.0: no deprecation; change or remove.
- Leave the BFF and client extensions, `doc/bff/` and `token-sheriff-validation/` alone.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. One integration stack per
  machine. A native build keeps its memory limits: `native-image` capped at 4g and Maven at 1g.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.
- A security-expert review of the changed lines runs before the merge.

## Claim Labels

- OBSERVED: the scan for created instances parses the class file of the bean class only — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthEnforcement.java` § `refuseInstancesCreatedByBeans` (lines 285 to 289)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: BearerAuthEnforcement.java:285-289 parses only the class file of each bean class
- OBSERVED: signatures are compared by erased declared types — read at the same file § `signature` (lines 190 to 193)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: BearerAuthEnforcement.java:190-193
- OBSERVED: the business methods of a bean keep a generic superclass or default method beside its override — read at the same file § `businessMethods` (lines 415 to 433)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: BearerAuthEnforcement.java:415-433
- HYPOTHESIS: ArC does not intercept a method that a bridge method overrides — confirm/refute with the boot test of deliverable 2; `Methods$SubclassSkipPredicate` of `arc-processor` 4.0.2.1 has a method `isOverridenByBridgeMethod` (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: Needs a boot test; the predicate method exists in arc-processor 4.0.2.1
- OBSERVED: the search for the method that runs takes any method a superclass declares, private ones included — read at the same file § `runMethod` (lines 390 to 403)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: BearerAuthEnforcement.java:390-403
- OBSERVED: the exemption of `Object` methods asks for annotations of the declared method only — read at the same file § `isBusinessMethod` (lines 448 to 453)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: BearerAuthEnforcement.java:108-109 and 448-453
- OBSERVED: the guard passes the names of `System.getenv()` only — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/ConfigurationGuard.java` § `check` (line 156)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: ConfigurationGuard.java:156
- OBSERVED: the source for `.env` extends `EnvConfigSource`, which adds the lower-case dotted form of every variable to its names — read in the bytecode of `smallrye-config-core` 4.2.2 (`DotEnvConfigSourceProvider$1`, `EnvConfigSource$EnvVars$1`)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: Read with javap in smallrye-config-core 4.2.2
- HYPOTHESIS: a variable of a profile in `.env` or in the environment is refused in the same way — confirm/refute with a test at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/ConfigurationGuard.java` § `check` (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: Needs a test
- OBSERVED: a port is checked against the upper limit only — read at the same file § `isOrigin` (line 235)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: ConfigurationGuard.java:235
- OBSERVED: no boot test covers an inherited locator or a generic supertype — a search of `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/` for the shapes found only inherited annotated methods
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: A search of the BearerAuth tests found inherited annotated methods only

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthEnforcement.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java` (hands the class files over)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/ConfigurationGuard.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/BearerAuth.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthUnenforcedPlacementRefusalBootTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthEnforcedPlacementBootTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/BearerAuthRequirementMembersTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/UnknownPropertyStartupTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/InvalidPublicOriginStartupTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/config/ConfigurationGuardTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `doc/validation/requirements.adoc`
- HYPOTHESIS: `doc/adr/0024-The_bearer-token_interceptor_reads_its_class-level_binding_from_the_bean_class_not_the_ArC_subclass.adoc` (its amendment names the scan)
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new test classes) [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-07 (tests and documents of the same extension), PLAN-03, PLAN-04 and PLAN-08 (`requirements.adoc`,
  other sections)
- Adjacent to: PLAN-10, which builds a check for unknown `sheriff.client` keys in the form of `ConfigurationGuard` and should
  take over the rule of deliverable 4

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-11-quarkus-check-gaps.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
