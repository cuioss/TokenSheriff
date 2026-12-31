# PLAN-12: Test stack that fails cleanly, and the guides left out of PLAN-07

epic: quality-report-2026-12
workstream: WS-05

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Twelve deliverables. 1 to 4 fix defects found at the landing of PLAN-07 (#1106); they have no id in the quality
> report. 5 to 12 are the deliverables 11 and 23 to 29 that PLAN-07 left out at the limit of 100 files, with their finding ids:
> TQ-8, TQ-24, QK-18, DV-2, QK-22, DV-10, QK-26, DV-30, QK-27, DV-25, QK-28, QK-29.
>
> **Abbreviations.** `QP` = `token-sheriff-quarkus-parent`, `IT` = `QP/token-sheriff-quarkus-integration-tests`,
> `RT` = `QP/token-sheriff-validation-quarkus`, `DEP` = `RT` with `-deployment`, `SRC` = the main package of `RT`. The named
> review documents are in `source-report/` of this epic.
>
> **Size.** One pull request, about 40 files. More than six deliverables, unsplit: most are small text corrections of one
> extension and one test stack.
>
> **Grounding.** Every OBSERVED claim was read at `239e656c` (2026-12-30). No defect was reproduced by a run.

## Objective

A failed start of the integration stack names the wrong cause and leaves containers that block every later run; a failed
picture fails a browser test. This plan ends both, makes four checks able to fail, and brings the guides of the validation
extension in line with the code.

## Deliverables

1. **A failed start says what failed** (finding 003 of PLAN-07, high priority). The wait for Keycloak in
   `start-integration-container.sh` polls the host port 1090 and, when the time runs out, always says that Keycloak failed to
   start, also when the container is healthy and only the port forwarding of the machine is dead. Ask Docker for the health of
   the container when the wait ends. When it is healthy, say that the host port does not answer, name the port and the check in
   `AGENTS.md`, and say that another run does not help. Do the same for the waits on Dex, Zitadel and the application, and in
   `start-dev-environment.sh` of the browser tests.
   Done-when: with a healthy container and a host port that is not forwarded, each script names the port and not the provider;
   with a container that is not healthy it names the provider. Both cases are shown by a run and quoted in the pull request.
   - Skills: pm-dev-oci:oci-standards
   - Persona: implementer
2. **A failed start leaves nothing running** (same finding, high priority). After `compose_up`, no failure path of
   `start-integration-container.sh` stops the containers, and the stop execution of the `pom.xml` is bound to
   `post-integration-test`, which a failed start never reaches. The containers then block the next run of every checkout. Stop
   what this run started on every failure after `compose_up`, and keep the logs that explain the failure. A stack that already
   ran before the call is kept. Offer a switch that keeps the containers for a diagnosis. Adapt the README and the paragraph in
   `AGENTS.md` that tells the reader to stop them by hand.
   Done-when: a start that fails after `compose_up` leaves no container of this run and a log file per service; a stack that was
   up before the call still runs; with the switch the containers stay. Each case is shown by a run.
   - Skills: pm-dev-oci:oci-standards, pm-documents:ref-asciidoc
   - Persona: implementer
3. **A failed screenshot fails no test** (`landings/PLAN-07.md` L3-1, major). `takeStartScreenshot` awaits `page.screenshot`
   without a `catch`, before the test body. The picture is only a diagnosis, but its failure fails the test, and in a serial file
   the rest is skipped; it dropped #1107 out of the merge queue. Catch the failure and log it, as the fixtures do for the
   picture after a test. Then look for the cause of the protocol error; #1106 removed `--disable-web-security`, which is a
   candidate and not proven. Do not bring the flag back without the operator's word.
   Done-when: a test whose start screenshot throws passes and its log names the failure; the cause is fixed or the inbox message
   says what was tried.
   - Skills: pm-dev-frontend:javascript
   - Persona: module-tester
4. **Checks that hold what they promise** (`landings/PLAN-07.md` L3-2 to L3-5, L2-1, L2-2). In `build-native-if-needed.sh`
   compare the inputs with a stamp written before the build, not with the time the executable was written at its end. In
   `HealthCheckResponsivenessIT` give the request a timeout. In `TokenSheriffDevUIRuntimeServiceTest.shouldRefuseOversizedToken`
   assert the size as the reason; today the token has no dots and is refused without the limit too. Let the Dev UI not say "no
   usable keys" when stale keys are still used under `max-staleness`. Remove the test helpers without a user in
   `jest.setup-dom.js`, `eslint.config.js` and `devui-implementation.adoc`, and `errorsSince` with one argument.
   Done-when: a source touched during a native build makes the next `--check` report a stale executable; a health endpoint that
   never answers fails the test in bounded time; the size test fails when the limit is removed; the Dev UI message is right for
   stale keys, with a test; a search finds none of the removed helpers.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-quarkus, pm-dev-frontend:jest-testing
   - Persona: module-tester
5. **Dead and weak test code** (§ TQ-8, § TQ-24). Delete `producer/NativeTokenValidatorProducerIT` (never runs) and correct
    `doc/developer/test-impl-mapping.adoc`; delete `MockInjectionPoint` and `conflictingIssuerConfig`; add
    `@EnableGeneratorController` to the JWE size test; remove the helper test and duplicate result cases; assert event type,
    counter values and cause message where only a class is checked. The integration-test README must name Zitadel and drop
    "parameterized" for the one-realm DPoP and JWE specs.
    Done-when: the unused code is gone and both documents match what runs.
    - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: module-tester
6. **Configuration examples that start** (`code-review-quarkus.adoc` § QK-18). Two examples of `RT/README.adoc` set neither
    `expected-audience` nor `audience-validation-disabled`; one points `jwks.file-path` at a PEM key; the example of
    `QP/doc/integration/quarkus-integration.adoc` lacks `enabled=true`; `quarkus-config-doc.adoc` does not say that one of the two
    audience settings is required. Use an audience that names the API, not the client id, and resolve every example in a test.
    Done-when: at `04ecda64` resolving the printed issuers fails; after the change a test resolves every example.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: documenter
7. **Test samples that refuse** (`documentation-review.adoc` § DV-2). In `QP/doc/configuration/testing-configuration.adoc` the
    "invalid signature" sample signs both holders with the same key, and the "unknown issuer" sample takes the `IssuerConfig` after
    changing the claim. Damage or re-sign the signature, take the configuration first, and assert the event type.
    Done-when: a test holding the two printed samples passes; at `04ecda64` the printed samples accept the token.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: documenter
8. **Native image samples** (`code-review-quarkus.adoc` § QK-22, `documentation-review.adoc` § DV-10). The native guide, the
    optimization guide and `IT/src/main/resources/application.properties` build `**/*.key`, `*.p12`, `*.pem` into the executable:
    remove the patterns and say that keys are mounted. The memory sample sets `additional-build-args` twice, and two samples give
    the build container less memory (64 MB, 4 GB) than the build heap (4 GB, 8 GB). Merge the lines and separate build from run.
    Done-when: no example includes a key pattern or repeats a property, each container limit exceeds its build heap, and the native
    integration build passes.
    - Skills: pm-documents:ref-asciidoc, pm-dev-oci:oci-security
    - Persona: documenter
9. **Commands, names and versions** (`code-review-quarkus.adoc` § QK-26, `documentation-review.adoc` § DV-30). `IT/README.adoc`
    calls `/validate/test-token` and `/validate` (real: `POST /jwt/validate`, token from Keycloak);
    `QP/doc/development/quarkus-test-setup.adoc` names `quarkus-junit5-internal` (real: `quarkus-junit-internal`); the
    `RT/README.adoc` says "Requires Quarkus 3.x" (the build uses Quarkus 4) and its log example passes the exception last; the
    reflection list of `DEP/README.adoc` misses `JwtPropertyKeys.ISSUERS` and `BearerTokenResponseFactory.ErrorEntity`.
    Done-when: each command, artifact name, version, list entry and the log call match the tree.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java-cui:cui-logging
    - Persona: documenter
10. **Javadoc** (`code-review-quarkus.adoc` § QK-27, `documentation-review.adoc` § DV-25). Left of QK-27 after #1054, all in SRC:
    `annotation/package-info` calls `BearerToken` a qualifier for `AccessTokenContent`; `BearerTokenStatus` names only the empty
    token for `INVALID_REQUEST`; `JwtPropertyKeys` says RFC 7519 requires `sub`, omits `loadState` and ties the access log filter
    to a DEBUG category; `BearerTokenResponseFactory` says "missing scopes" where all required ones are sent; the root
    `package-info` promises "Quarkus security" integration although only `@BearerAuth` and `BearerTokenResult` protect. In
    `quarkus-integration.adoc` and the optimization guide, replace the reflection passages by a link to the native guide.
    Done-when: each listed sentence states what the code does.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter
11. **The two dependencies** (§ QK-28). The runtime module declares `quarkus-hibernate-validator` (no `jakarta.validation` use
    found) and `quarkus-config-yaml`, and the deployment module the matching artifacts. The README examples are YAML.
    **Ask the operator** before building: remove the validator, the YAML support, both or neither. Without an answer keep both and
    say in `RT/README.adoc` why the YAML support is included. If YAML support is removed, write the examples as properties or say
    that the application must add it.
    Done-when: each of the two is either gone from both POMs or named with its reason in the README, and the build of the dependent
    modules passes.
    - Skills: pm-dev-java:java-quarkus, pm-documents:ref-asciidoc
    - Persona: implementer
12. **One metadata file, one version, one status** (§ QK-29). `quarkus-extension.json` says `stable` and `1.0.0-SNAPSHOT`, the YAML
    file says `preview`, the Maven version is another; `DEP/package.json` says `1.0.0-SNAPSHOT`; the build runs `npm install`,
    which may change the lock file. Keep only the YAML file, let the build fill the version, and use `npm ci`.
    **Ask the operator** before building: status `stable` or `preview`. Without an answer keep `preview`.
    Done-when: the built descriptor shows the project version and the decided status, and the build uses `npm ci` and leaves the
    lock file unchanged.
    - Skills: pm-dev-java:java-quarkus
    - Persona: implementer

Done-when for the plan: every deliverable above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the integration tests pass; the pull request changes at most 100 files; the
Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered
and resolved; the pull request names every id.

## Standing Constraints

- Work in the order of the deliverables: 1 and 2 have high priority on the operator's word (2026-12-30). A build for them may
  land first, as a pull request of its own.
- A patch for deliverable 5 exists and was never run: `.plan/temp/rb-07-quarkus-dev-ui-tests-guides/deliverable-11.patch` in the
  main checkout. Read it before use.
- Deliverables 11 and 12 hold a question to the operator each. Ask both together, early.
- Stop and remove only containers, volumes and processes that the run itself started.
- Write the failing test of a defect first. A defect that does not reproduce is dropped and named in the inbox message.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, so the orchestrator can write the
  hand-off notes for API Sheriff, Audit Notary and the NiFi extensions.
- Pre-1.0: no deprecation; change or remove. No new dependency without the operator's word.
- Size: at most 100 changed files. When the next deliverable would pass the limit, stop at a deliverable boundary and name what
  is left out in the pull request and in the inbox message.
- Start the integration-test command with `maven run --env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel
  --timeout 1800`, as a background command. One integration stack per machine. Before the first run, check that the host port
  answers (`AGENTS.md`, One Integration Stack per Machine).
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Re-Grounding Notes

Read at `239e656c` (2026-12-30). A note here counts before the text of a deliverable.

- Deliverable 6: `quarkus-config-doc.adoc` already says that every kind of token needs an expected audience (#1073), and the PEM
  example of the README is corrected. Left: the README examples from line 125 and 143 without an audience setting, the example of
  `quarkus-integration.adoc`, and the test. The test must pass `ConfigurationGuard`.
- Deliverable 9: `BearerTokenResponseFactory.ErrorEntity` is gone; drop that part. The other texts are unchanged.
- Deliverable 10: `BearerTokenStatus` already names the cookie cases. The other sentences are open.
- Deliverable 12: the built descriptor may already show `preview` and the project version. Left: the tracked JSON file, the version
  in `package.json`, and `install` in the deployment `pom.xml` (line 144).

## Claim Labels

- OBSERVED: the wait on port 1090 blames Keycloak in every case — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh` § the loop on `KEYCLOAK_WAIT_SECONDS`
  - verdict: corroborated | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: curl to localhost:1090, then "Keycloak failed to start" and exit 1; no question to Docker
- OBSERVED: the stop execution is bound to `post-integration-test` — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml` (lines 411 and 594)
  - verdict: corroborated | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: stop-integration-app at pom.xml:411-417 and 594
- OBSERVED: the start screenshot has no `catch` — read at `token-sheriff-quarkus-parent/e-2-e-playwright/utils/test-logger.js` § `takeStartScreenshot` (line 144)
  - verdict: corroborated | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: test-logger.js:142-145; the fixtures catch at test-fixtures.js:50 and 234
- OBSERVED: the staleness check compares with the executable — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/build-native-if-needed.sh` (line 140)
  - verdict: corroborated | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: find_newer_input "$RUNNER_FILE" after the build
- OBSERVED: the deliverables 5 to 12 are open — a search for the names they cite found them in the tree
  - verdict: corroborated | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: MockInjectionPoint, conflictingIssuerConfig, validate/test-token, quarkus-junit5-internal, Requires Quarkus 3.x, **/*.key, quarkus-extension.json and npm install are all present
- HYPOTHESIS: the removed browser flag causes the protocol error of the screenshot — confirm/refute with repeated runs at `token-sheriff-quarkus-parent/e-2-e-playwright/playwright.config.cjs` (verify-at-outline)
  - verdict: unverifiable | checked_at: 239e656c | by: quality-report-2026-12/analyze | rescoped: n/a | evidence: Needs runs; #1106 removed --disable-web-security

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/stop-integration-container.sh`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/build-native-if-needed.sh`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/health/HealthCheckResponsivenessIT.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/token/ValidationMetrics.java`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/utils/test-logger.js`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/scripts/start-dev-environment.sh`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/runtime/TokenSheriffDevUIRuntimeService.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/runtime/TokenSheriffDevUIRuntimeServiceTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/producer/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/test/TestConfigurations.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/js/setup/jest.setup-dom.js`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/eslint.config.js`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/package.json`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/package-lock.json`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-extension.json`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-extension.yaml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/package-info.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/package-info.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/JwtPropertyKeys.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenStatus.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenResponseFactory.java`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/configuration/testing-configuration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/configuration/native-image-configuration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/performance/native-optimization-guide.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/development/quarkus-test-setup.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/development/devui-implementation.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `AGENTS.md`
- HYPOTHESIS: `token-sheriff-quarkus-parent/e-2-e-playwright/playwright.config.cjs` (only if the cause of deliverable 3 is there)

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-04 (`RT/README.adoc`, `quarkus-integration.adoc`, other sections), PLAN-03, PLAN-06, PLAN-08 and PLAN-10
  (single files)
- Adjacent to: PLAN-03, which corrects the Dependabot entry for the base images of the integration tests

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-12-test-stack-and-guides.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
