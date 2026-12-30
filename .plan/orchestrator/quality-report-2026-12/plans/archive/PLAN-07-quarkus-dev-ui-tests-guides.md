# PLAN-07: Validation extension for Quarkus: Dev UI, tests, metrics, guides and the test stack

epic: quality-report-2026-12
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 34 deliverables in 9 parts, one part per topic. Each part names the findings of the quality
> report of December 2026 that it closes and those it leaves out.
> The finding texts are in
> `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/source-report/` (path from the main
> checkout; report file and id per deliverable). They describe `ea244474` and their line numbers are stale.
>
> **Size.** One pull request of at most 100 changed files, the review limit of CodeRabbit; see Standing Constraints
> for what to do at the limit.
>
> **Grounding.** Every OBSERVED claim below was read at `04ecda64` (2026-12-25). `main` has moved since. Check each
> claim at the start; if one is gone, say so.

## Objective

The Dev UI status page, the wiring of the extension, health and metrics have tests that cannot fail or do not exist, the
guides and the extension metadata are out of date, and the scripts of the integration-test stack have defects. This plan
closes these findings; it changes little runtime code.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 3: Dev UI status page says what the service sends, tested on the shipped code.** The Dev
  UI status page always reports a problem and shows settings the service never sends, and no test notices. This part
  makes page and JSON-RPC payload agree and makes the unit, Jest and debugger tests check the shipped code. Scope: QK-6,
  QK-17 and TQ-6 of the quality report of December 2026: the status page, its payload, the Jest tests and the debugger
  tests. It leaves the other browser tests, the accessibility scans and the boot tests to another plan.
- **Part B, deliverables 4 to 6: Dev UI browser, accessibility and boot tests that can fail.** The browser tests of the
  status page pass on an error state, the accessibility scans cannot report a violation and the Dev UI boot test never
  builds the Dev UI. This part makes each of them fail for the defect it names. Scope: TQ-5, TQ-21 and TQ-23 of the
  quality report of December 2026. It leaves out the status page payload, the Jest tests and the debugger tests.
- **Part C, deliverables 7 to 11: Tests that fail when the extension drops a rule, mapper or setting (TQ-1, TQ-2).** The
  extension can lose a custom rule, a claim mapper or a security setting between configuration and validator without any
  failing test. This part proves that wiring and repairs the extension tests that assert too little or the wrong thing.
  Scope: TQ-1, TQ-2, TQ-7, TQ-8, TQ-11, TQ-13, TQ-22 and TQ-24 of the quality report of December 2026. Tests, test
  fixtures and documents only; no production class of the extension changes. The access-log tests (TQ-12) are in another
  plan.
- **Part D, deliverables 12 to 14: Health check tests that can fail, and a true health example.** The response-time test
  counts timeouts and errors as fast answers, the cache-expiry test never waits, and the guide shows values the check
  does not send. This part makes both tests able to fail and corrects the example. Scope: TQ-14, TQ-15 and DV-35 of the
  quality report of December 2026. It changes no production class and no metric.
- **Part E, deliverables 15 to 18: Documented metrics exist and are tested (DV-6).** The metrics guide queries a success
  counter that does not exist, so its error-rate alert never fires, and dashboard and jar document describe metrics that
  are not exported. This part makes them name what is exported and makes the tests able to fail. Scope: DV-6, DV-18,
  DV-19, DV-20, QK-21 and TQ-16 of the quality report of December 2026. It adds no metric, changes no production class
  and leaves the health checks to another plan.
- **Part F, deliverables 19 to 22: The bearer endpoints are seen refusing, and provider coverage is true.** One
  refresh-token test never runs, the native application is never seen refusing a well-formed token or a missing right,
  and the provider document claims more coverage than the tests give. This part adds the refusals and makes the
  documents say what runs. Scope: TQ-3, TQ-9, TQ-10, TQ-20 and DV-26 of the quality report of December 2026. Tests, test
  configuration and test documents only; no production class changes. The DPoP and client-engine specs are in another
  plan.
- **Part G, deliverables 23 to 27: Quarkus guides and Javadoc that are true.** Guides of the extension show
  configurations that stop the application, samples that accept what they should refuse, private keys built into the
  executable and commands that do not exist. This part corrects them and the Javadoc. Scope: QK-18, QK-22, QK-26, QK-27,
  DV-2, DV-10, DV-25 and DV-30 of the quality report of December 2026, and the stated Quarkus version of the runtime
  README. Documents and Javadoc only; dependencies and metadata are in another plan.
- **Part H, deliverables 28 to 29: The extension declares what it needs and what it is.** Every consumer of the
  extension receives two extensions it may not need, and its metadata files disagree about status and version. This part
  applies the operator's decisions and keeps one description of the extension. Scope: QK-28 and QK-29 of the quality
  report of December 2026: the dependencies and metadata of the validation extension. No runtime behaviour changes;
  other guide corrections are in another plan.
- **Part I, deliverables 30 to 34: Test stack scripts that harm nothing and images that are pinned.** One script removes
  Docker data of other projects, another replaces the checked-in certificate and breaks the stack, the native build
  reuses a stale executable, and the stack is open on every interface with unpinned images. This part removes these
  hazards of the local and CI test stack. Scope: QK-23, QK-24, QK-25, QK-30 and SX-15 of the quality report of December
  2026. Scripts, compose files and the related README passages only. It leaves out CI workflows and benchmarking.

## Deliverables

1. **One payload** (`code-review-quarkus.adoc` § QK-17). The page reads `health.overallStatus` and `health.issues`; the service
   sends `healthStatus` `UP`/`DOWN`, so it always shows "Issues Detected". It shows fields never sent (`cacheTtlSeconds`,
   `cacheSize`, `backgroundRefreshEnabled`, three `require...Time` flags, `algorithmPreference`, `publicKeyLocation`); timeouts
   and log level are constants; health is "healthy" without any loaded key. Show only fields with a source, derive health from the
   loader states, make the health browser test of `01-verify-status-config.spec.js` expect one exact text, and correct the field
   list in `doc/development/devui-implementation.adoc`.
   Done-when: at `04ecda64` a healthy configuration shows "Issues Detected"; after the change unit tests show both health answers,
   every field the page reads is one the service sends, and the health browser test expects one text.
   - Skills: pm-dev-java:java-core, pm-dev-frontend:javascript, pm-documents:ref-asciidoc
   - Persona: implementer
2. **Jest tests import the components** (`code-review-quarkus.adoc` § QK-6). Each file under `DEP/src/test/js/components/` tests
   its own copy class, and coverage is collected from `src/test/js` only. Import the files of `dev-ui`, add the `jsonrpc` mapping
   and mock, collect coverage from the production files, delete `simple-component.test.js`.
   Done-when: at `04ecda64` no Jest test imports a `dev-ui` file; after the change breaking a property read in a component fails a
   test and the coverage report lists the production files.
   - Skills: pm-dev-frontend:jest-testing, pm-dev-frontend:javascript, pm-dev-frontend:lint-config
   - Persona: module-tester
3. **Debugger tests check the verdict** (`test-review-session-quarkus.adoc` § TQ-6). Two tests of
   `TokenSheriffDevUIRuntimeServiceTest` branch on `valid`, so an accepted bad token passes; the class also has an unreachable
   branch, non-null-only tests and tests of its fixture. The browser debugger test skips on any token fetch error and checks only
   that a box shows; the JSON-RPC test accepts an error answer. Assert the verdict and texts and remove the dead tests.
   Done-when: a validator stub that accepts every token fails a unit test; the browser test asserts the valid result and no longer
   skips on a fetch error.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-frontend:javascript
   - Persona: module-tester
4. **Status page browser tests** (§ TQ-5). Eleven of thirteen tests of `01-verify-status-config.spec.js` swallow the wait timeout
   and assert only if the container is visible. Require visibility, remove the conditions, and assert configured values (issuer
   addresses, maximum token size).
   Done-when: at `04ecda64` the file passes when the container never appears; after the change it has no swallowed wait and no
   conditional assertion.
   - Skills: pm-dev-frontend:javascript
   - Persona: integration-tester
5. **Accessibility scans** (§ TQ-23). They keep only `critical` violations, lack the tags `wcag2a` and `wcag21a`, scan the status
   page before it renders, and run with `--disable-web-security`. Add the tags, fail on `serious` for the extension's elements,
   wait for rendering, remove or justify the switch, and fix what is then reported.
   Done-when: at `04ecda64` a `serious` violation passes; after the change an unlabelled control in an extension component fails.
   - Skills: pm-dev-frontend:javascript
   - Persona: integration-tester
6. **Deployment boot tests** (§ TQ-21). `TokenSheriffDevUIIntegrationTest` runs in test mode, so the Dev UI build steps never run;
   it and three sibling classes assert no behaviour. Use `QuarkusDevModeTest` with one JSON-RPC call; elsewhere validate a good
   and a bad token or delete the class. Remove the old-name leftovers (`cui.jwt.*`, the `de.cuioss.jwt` categories in both
   modules, the mappings list) and the unused `test_public_key.pem`.
   Done-when: removing a Dev UI build step fails a test; no test resource names `cui.jwt` or `de.cuioss.jwt`.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: module-tester
7. **A rule and a mapper reach the validator** (§ TQ-1). The producer hands CDI-discovered rules and mappers to the validator;
   its unit test passes `null` registries and no booted or integration test supplies either, so a lost wiring accepts every token
   an own rule should refuse. Add a `QuarkusExtensionTest` with a refusing rule, a mapper and a disabled rule, and send one
   refused token to the native application (the rule must refuse only its mark).
   Done-when: with the rule or mapper wiring removed in a scratch copy the boot test fails; the integration test gets a refusal.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-integration
   - Persona: module-tester
8. **Every issuer setting is forwarded** (§ TQ-2). Forwarding of `expected-token-type`, `access-token-audience-optional`, the HTTP
   timeouts, grace period, retired key count and parser and cache configuration can be removed unnoticed. Write one table-driven
   test over the constants of `JwtPropertyKeys.ISSUERS`, complete against them, and a booted test that refuses an access token
   typed `JWT` when `at+jwt` is expected.
   Done-when: removing one forwarding line, or adding a key without a table row, fails a test; the booted refusal holds at
   `04ecda64`.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java:java-security
   - Persona: module-tester
9. **Test configuration like production** (§ TQ-7). `test/TestConfig.getOptionalValue` swallows conversion errors, SmallRye
   throws; so `ParserConfigResolverTest.shouldHandleInvalidValues` states a fallback that does not exist. Build the test
   configuration with `SmallRyeConfigBuilder` and expect the failure. The case of a mistyped security boolean is QK-3 (the Quarkus runtime work (PLAN-02)),
   which changes what such a value does: add none that asserts a silent `false`.
   Done-when: the invalid-value test, which passes at `04ecda64` by falling back, now expects the failure.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
10. **Cookie, decryption-key and scoping assertions** (§ TQ-11, § TQ-13, § TQ-22). Cookie tests of `BearerTokenProducerTest`
    accept any request: compare the captured token for plain, quoted and custom-name cookies and add a similar-named cookie. The
    key tests check only that a default exists, and it is the first key: default the second, compare the key, and load a PKCS#12
    store with and without a key password. Drop the thread name from the answer `VertxServletObjectsResolverScopingTest` compares.
    Done-when: a foreign cookie value, an ignored `default-key-id` or a lost store-password fallback each fails a test.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java:java-security
    - Persona: module-tester
11. **Dead and weak test code** (§ TQ-8, § TQ-24). Delete `producer/NativeTokenValidatorProducerIT` (never runs) and correct
    `doc/developer/test-impl-mapping.adoc`; delete `MockInjectionPoint` and `conflictingIssuerConfig`; add
    `@EnableGeneratorController` to the JWE size test; remove the helper test and duplicate result cases; assert event type,
    counter values and cause message where only a class is checked. The integration-test README must name Zitadel and drop
    "parameterized" for the one-realm DPoP and JWE specs.
    Done-when: the unused code is gone and both documents match what runs.
    - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: module-tester
12. **Response-time test** (`test-review-session-quarkus.adoc` § TQ-14). `HealthCheckResponsivenessIT` records a timeout as exactly
    5 s (the check looks for more) and an error as zero, and asserts neither success nor status. Fail on a timeout or an error and
    assert `UP` for every result.
    Done-when: at `04ecda64` a `DOWN` answer passes; after the change a `DOWN`, failed or timed-out answer fails the test.
    - Skills: pm-dev-java:junit-integration
    - Persona: integration-tester
13. **Cache expiry** (`test-review-session-quarkus.adoc` § TQ-15). `healthCheckCacheExpiration` calls Awaitility without `until`,
    so nothing waits (the value 1 is one second), and the status never changes. Use a loader whose status changes and assert the
    old status within the cache time and the new one after it. Rename or remove the one-thread "concurrency" test.
    Done-when: a cache that never expires fails the unit test (it passes at `04ecda64`).
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
14. **Health guide example** (`documentation-review.adoc` § DV-35). The first example of
    `token-sheriff-quarkus-parent/doc/integration/health-checks.adoc` shows `"jwksType": "HTTP"` (real: `http`), lacks `loading`,
    and does not say that `url` is the issuer identifier.
    Done-when: the example shows the keys and values `JwksEndpointHealthCheck` writes and says what `url` holds.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
15. **Success counter and alert** (`documentation-review.adoc` § DV-6). `QP/doc/integration/metrics-integration.adoc` queries
    `sheriff_token_validation_success_total`; the exported name is `sheriff_token_validation_success_operations_total`. The alert
    `JwtHighErrorRate` therefore never fires, and it adds differently labelled series without `sum()`. Correct the name and write a
    quotient of `sum(rate(...))`. `TokenValidationSpecIT` looks for the wrong name inside an `if`: assert the metric, drop the
    `if`.
    Done-when: at `04ecda64` the success branch never runs; after the change the spec fails without the success counter and no
    document queries the old name.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-integration
    - Persona: integration-tester
16. **Dashboard, jar document, architecture** (`documentation-review.adoc` § DV-18, § DV-19).
    `QP/doc/jwt-metrics-grafana-dashboard.json` queries `sheriff_token_validation_duration_seconds` with `step` labels, which no
    code registers; the only timer is `sheriff.token.bearer.token.validation`. Use it or remove the panels. Delete
    `META-INF/jwt-validation-metrics.md` from the runtime jar (invalid query, wrong paths, missing metric, old dashboard).
    `doc/validation/architecture.adoc` wrongly says `TokenValidatorMonitor` feeds the two counters.
    Done-when: every series the dashboard queries is exported, the Markdown file is gone and unreferenced, and the architecture
    sentence names `SecurityEventCounter`.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
17. **Complete event list, kept complete** (`code-review-quarkus.adoc` § QK-21, `documentation-review.adoc` § DV-20). The guide
    misses `JSON_STRUCTURE_BOUNDS_EXCEEDED`, `DUPLICATE_JWKS_KID`, `TOKEN_AGE_EXCEEDED`, `ACCESS_TOKEN_AUDIENCE_MISSING`,
    `DPOP_HTU_MISMATCH`, `DPOP_HTM_MISMATCH`, `CUSTOM_RULE_REJECTED` and the timer; `QP/README.adoc` lists one counter and wrong
    category names (`INVALID_STRUCTURE`, `INVALID_SIGNATURE`, `SEMANTIC_ISSUES` are right). Add a test comparing list and enum.
    The dashboard and Markdown parts of QK-21 are deliverable 16.
    Done-when: the new test fails at `04ecda64` and passes after the change; an undocumented new event fails it.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: module-tester
18. **Burst and metrics tests** (`test-review-session-quarkus.adoc` § TQ-16). `UnknownKidRefreshSpecIT` expects 401 for 50 forged
    tokens, which happens with or without the refresh feature; the metrics test accepts a cache-hit count of zero. Compare counter
    differences over a known number of requests. For the burst assert a time limit and count key fetches if the stack shows them;
    otherwise the class text stops claiming to test the setting.
    Done-when: non-zero differences for created tokens, cache hits and errors are asserted; the burst spec claims only what it
    asserts.
    - Skills: pm-dev-java:junit-integration
    - Persona: integration-tester
19. **Offline-access test and provider matrix** (`test-review-session-quarkus.adoc` § TQ-3, `documentation-review.adoc` § DV-26).
    `validateRefreshTokenWithOfflineAccess` of `token/TokenValidationSpecIT` is a `@TestFactory` returning `void`, so it never
    runs: make it `@ParameterizedTest(allowZeroInvocations = true)` over `TestProviders#offlineAccessProviders` and set
    `junit.platform.discovery.issue.severity.critical=WARNING` in the module. `multi-idp-testing.adoc` and Javadoc of
    `TestProviders` and `BearerAuthSpecIT` claim Zitadel coverage its capability set (JWT access tokens only) rules out.
    Done-when: the method appears in the report when a provider offers offline access; matrix and Javadoc match `TestRealm`.
    - Skills: pm-dev-java:junit-integration, pm-documents:ref-asciidoc, pm-dev-java:javadoc
    - Persona: integration-tester
20. **A valid token without the right** (`test-review-session-quarkus.adoc` § TQ-20). The `/jwt/bearer-token/*` endpoints see only
    full or unusable tokens. Add a second Keycloak user without roles, groups and custom scope and call each. The two-users part is
    fixed by #1054.
    Done-when: each endpoint answers 401 or 403 to that user; dropping a requirement fails its spec.
    - Skills: pm-dev-java:junit-integration
    - Persona: integration-tester
21. **Well-formed refused tokens** (`test-review-session-quarkus.adoc` § TQ-9). No spec sends a genuine token with a changed
    payload, a foreign issuer, a passed expiry or a wrong audience (all issuers disable the audience check). Send all four, giving
    one issuer an `expected-audience`.
    Done-when: the four refusals are asserted against the running application.
    - Skills: pm-dev-java:junit-integration, pm-dev-java:java-security
    - Persona: integration-tester
22. **The challenge header** (`test-review-session-quarkus.adoc` § TQ-10). No integration test reads `WWW-Authenticate`, and the
    400 answer has no header test. Assert the header on the 401 and 403 cases, feed one real answer into
    `InsufficientScopeChallengeParser` in `client/InsufficientScopeChallengeSpecIT`, and add the `INVALID_REQUEST` case (status,
    `error="invalid_request"`, cache headers, body) to `BearerTokenResponseFactoryTest`.
    Done-when: a changed or missing challenge header fails a test.
    - Skills: pm-dev-java:junit-integration, pm-dev-java:junit-core
    - Persona: integration-tester
23. **Configuration examples that start** (`code-review-quarkus.adoc` § QK-18). Two examples of `RT/README.adoc` set neither
    `expected-audience` nor `audience-validation-disabled`; one points `jwks.file-path` at a PEM key; the example of
    `QP/doc/integration/quarkus-integration.adoc` lacks `enabled=true`; `quarkus-config-doc.adoc` does not say that one of the two
    audience settings is required. Use an audience that names the API, not the client id, and resolve every example in a test.
    Done-when: at `04ecda64` resolving the printed issuers fails; after the change a test resolves every example.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: documenter
24. **Test samples that refuse** (`documentation-review.adoc` § DV-2). In `QP/doc/configuration/testing-configuration.adoc` the
    "invalid signature" sample signs both holders with the same key, and the "unknown issuer" sample takes the `IssuerConfig` after
    changing the claim. Damage or re-sign the signature, take the configuration first, and assert the event type.
    Done-when: a test holding the two printed samples passes; at `04ecda64` the printed samples accept the token.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: documenter
25. **Native image samples** (`code-review-quarkus.adoc` § QK-22, `documentation-review.adoc` § DV-10). The native guide, the
    optimization guide and `IT/src/main/resources/application.properties` build `**/*.key`, `*.p12`, `*.pem` into the executable:
    remove the patterns and say that keys are mounted. The memory sample sets `additional-build-args` twice, and two samples give
    the build container less memory (64 MB, 4 GB) than the build heap (4 GB, 8 GB). Merge the lines and separate build from run.
    Done-when: no example includes a key pattern or repeats a property, each container limit exceeds its build heap, and the native
    integration build passes.
    - Skills: pm-documents:ref-asciidoc, pm-dev-oci:oci-security
    - Persona: documenter
26. **Commands, names and versions** (`code-review-quarkus.adoc` § QK-26, `documentation-review.adoc` § DV-30). `IT/README.adoc`
    calls `/validate/test-token` and `/validate` (real: `POST /jwt/validate`, token from Keycloak);
    `QP/doc/development/quarkus-test-setup.adoc` names `quarkus-junit5-internal` (real: `quarkus-junit-internal`); the
    `RT/README.adoc` says "Requires Quarkus 3.x" (the build uses Quarkus 4) and its log example passes the exception last; the
    reflection list of `DEP/README.adoc` misses `JwtPropertyKeys.ISSUERS` and `BearerTokenResponseFactory.ErrorEntity`.
    Done-when: each command, artifact name, version, list entry and the log call match the tree.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java-cui:cui-logging
    - Persona: documenter
27. **Javadoc** (`code-review-quarkus.adoc` § QK-27, `documentation-review.adoc` § DV-25). Left of QK-27 after #1054, all in SRC:
    `annotation/package-info` calls `BearerToken` a qualifier for `AccessTokenContent`; `BearerTokenStatus` names only the empty
    token for `INVALID_REQUEST`; `JwtPropertyKeys` says RFC 7519 requires `sub`, omits `loadState` and ties the access log filter
    to a DEBUG category; `BearerTokenResponseFactory` says "missing scopes" where all required ones are sent; the root
    `package-info` promises "Quarkus security" integration although only `@BearerAuth` and `BearerTokenResult` protect. In
    `quarkus-integration.adoc` and the optimization guide, replace the reflection passages by a link to the native guide.
    Done-when: each listed sentence states what the code does.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter
28. **The two dependencies** (§ QK-28). The runtime module declares `quarkus-hibernate-validator` (no `jakarta.validation` use
    found) and `quarkus-config-yaml`, and the deployment module the matching artifacts. The README examples are YAML.
    **Ask the operator** before building: remove the validator, the YAML support, both or neither. Without an answer keep both and
    say in `RT/README.adoc` why the YAML support is included. If YAML support is removed, write the examples as properties or say
    that the application must add it.
    Done-when: each of the two is either gone from both POMs or named with its reason in the README, and the build of the dependent
    modules passes.
    - Skills: pm-dev-java:java-quarkus, pm-documents:ref-asciidoc
    - Persona: implementer
29. **One metadata file, one version, one status** (§ QK-29). `quarkus-extension.json` says `stable` and `1.0.0-SNAPSHOT`, the YAML
    file says `preview`, the Maven version is another; `DEP/package.json` says `1.0.0-SNAPSHOT`; the build runs `npm install`,
    which may change the lock file. Keep only the YAML file, let the build fill the version, and use `npm ci`.
    **Ask the operator** before building: status `stable` or `preview`. Without an answer keep `preview`.
    Done-when: the built descriptor shows the project version and the decided status, and the build uses `npm ci` and leaves the
    lock file unchanged.
    - Skills: pm-dev-java:java-quarkus
    - Persona: implementer
30. **Remove the monitoring benchmark script** (`code-review-quarkus.adoc` § QK-23). `IT/scripts/benchmark-with-monitoring.sh` runs
    `docker system prune -f --volumes` with its output discarded, which removes stopped containers, unused networks and volumes of
    every project on the machine. It also searches containers no compose file defines and calls `jcmd` through a shell a native
    distroless image does not have. No build or document calls it. Delete it and the README words about it; the `jfr` profile and
    `docker-compose.jfr.yml` cover the purpose.
    Done-when: the script is gone and no file of the repository names it or runs `docker system prune`.
    - Skills: pm-dev-oci:oci-standards, pm-documents:ref-asciidoc
    - Persona: implementer
31. **Verification does not rewrite certificates** (§ QK-24). `IT/scripts/verify-environment.sh` calls `generate-certificates.sh`,
    which deletes and recreates the tracked `localhost.crt` and `localhost.key`, does not call `generate-truststore.sh`, and sets
    mode 600 on a key that a container of another user must read. The script lists `zitadel` as an alternative name; the README and
    certificate do not. Make the verify script only check. Let one script create certificate, key and truststore together with
    readable modes and matching names, and correct the README sections that recommend the old step.
    Done-when: running the verify script leaves `git status` clean; running the generation script gives a certificate, a truststore
    that trusts it and a key the container can read, shown by a stack start.
    - Skills: pm-dev-oci:oci-security, pm-documents:ref-asciidoc
    - Persona: implementer
32. **A stale native executable is not tested silently** (§ QK-25). `IT/scripts/build-native-if-needed.sh` builds only when no
    `*-runner` file exists. A run without `clean` tests the old executable. Rebuild when a source, resource or `pom.xml` of the
    upstream modules is newer than the executable, or print a clear warning with its age; rebuilding is preferred. The benchmark
    module calls the same script; keep its use working.
    Done-when: touching a source file of an upstream module and running the script rebuilds (or warns); an unchanged tree reuses
    the executable.
    - Skills: none
    - Persona: implementer
33. **Ports bound to the loopback address** (§ QK-30). `IT/docker-compose.yml` publishes Prometheus, Keycloak with its default
    admin password, Dex, Zitadel and the application on all interfaces;
    `token-sheriff-quarkus-parent/e-2-e-playwright/docker-compose.yml` does the same for Keycloak. Bind every published port to
    `127.0.0.1`, also the retry probe.
    Done-when: every `ports` entry of the compose files starts with `127.0.0.1:`, and integration and browser tests pass.
    - Skills: pm-dev-oci:oci-security
    - Persona: security-expert
34. **Images pinned by digest** (`security-review.adoc` § SX-15). Prometheus, Dex, PostgreSQL (moving tag `17-alpine`) and Zitadel
    are named by tag only, and the compose entry of `.github/dependabot.yml` allows Keycloak alone. Pin the four by digest.
    **Ask the operator** before building: widen the Dependabot allow list, which reverses a written choice ("stay manually
    pinned"), or keep it and say in the comment that the digests are updated by hand (default).
    Done-when: every third-party image of the compose files carries a digest, and the Dependabot comment matches the decision.
    - Skills: pm-dev-oci:oci-security
    - Persona: security-expert

Done-when for part A (deliverables 1 to 3): the build of both extension modules with Jest and the `e2e-tests` profile
pass, the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`),
every review comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part B (deliverables 4 to 6): the build of both extension modules and the `e2e-tests` profile pass, the
pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every review
comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part C (deliverables 7 to 11): the build of runtime and deployment modules and the integration tests pass,
the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every
review comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part D (deliverables 12 to 14): the runtime module build and the integration tests pass, the pull
request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every review
comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part E (deliverables 15 to 18): the runtime module build and the integration tests pass, the pull
request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every review
comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part F (deliverables 19 to 22): the integration tests pass, also with the multi-provider profile, the pull
request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every review
comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part G (deliverables 23 to 27): the build of changed and dependent modules and the integration tests pass,
the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every
review comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part H (deliverables 28 to 29): the build of changed and dependent modules and the integration tests pass,
the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`), every
review comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for part I (deliverables 30 to 34): the integration tests (also with the multi-provider profile) and the
browser tests pass, the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`), every review comment is answered and resolved, and the pull request names the closed finding ids.

Done-when for the plan: every part above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the pull request changes at most 100 files; the Sonar read at the head
shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered and resolved;
the pull request names every finding id.

## Standing Constraints

- Name every finding id this plan closes in the pull request and in the inbox message.
- Behaviour a consumer can notice (a new refusal, a changed default, a changed public signature, a new log record) is
  named in the pull request and in the inbox message, so the orchestrator can write the hand-off notes for API Sheriff,
  Audit Notary and the NiFi extensions.
- No new dependency, no new public API and no new setting unless a deliverable cannot be met without it; then name it in
  the pull request, give it a requirement id, and ask the operator first for a dependency.
- Pre-1.0: no deprecation; change or remove.
- Build and test with Maven through the build skill of the project. A native build, if one is run, keeps its memory
  limits: `native-image` capped at 4g and Maven at 1g.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. One integration stack per
  machine.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.
- A finding of this plan that turns out fixed or wrong at the start is dropped and named in the inbox message.
- Size: the pull request changes at most 100 files, the review limit of CodeRabbit. Count the changed files against
  `main` before each push. When the next deliverable would pass the limit, stop at a deliverable boundary, land what is
  complete, and name every deliverable left out in the pull request and in the inbox message; the orchestrator stages
  them as a follow-up plan. Do not cut a deliverable short to save files.
- Work the parts in the order of the deliverables and commit per part, so that a part left out for the size limit takes
  no other part with it.
- Part C: A new test that shows a production defect is reported in the inbox message; this part does not fix runtime
  code.
- Part F: A spec showing that the application accepts what it should refuse is a blocker: report it, do not work around
  it.
- Part I: Stop and remove only containers, volumes and processes that the run itself started.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main` as a whole; three are partly done.
- Deliverable 2 is partly done by #1078 (`a6d4fa90`): the `jsonrpc` mapping and `src/test/js/mocks/jsonrpc.js` exist,
  and `qwc-jwt-status-config-issuers.test.js` imports the real status component. Left: the two tests of copies,
  `simple-component.test.js`, and coverage from the production files. Its Done-when sentence "no Jest test imports a
  `dev-ui` file" held at `04ecda64` only.
- Deliverable 1: #1078 added `accessTokenAudience`, `idTokenAudience`, `sharedTokenAudienceAllowed`,
  `accessTokenRequiredClaims` and `audienceValidationDisabled` to payload and page; they have a source and stay. The
  page also reads `status.securityEvents`, which `getValidationStatus` never sends; add it to the fields that are not
  sent.
- Deliverable 8: #1073 added four issuer keys (`expected-access-token-audience`, `expected-id-token-audience`,
  `shared-token-audience-allowed`, `access-token-required-claims`), with tests in `IssuerConfigResolverTokenKindTest`.
  The table over `JwtPropertyKeys.ISSUERS` needs rows for them.
- Refuted, deliverable 17: `SecurityEventCounter` has 42 values (37 failures, 5 successes), and since #1073 the event
  list of `metrics-integration.adoc` names all of them with the right category. Left: the timer in the guide,
  `QP/README.adoc` (lines 237 to 245: one counter and wrong category names), and the guard test. The guard test passes
  on the guide as it is, so show that it works by removing one event locally; "fails at `04ecda64`" holds for that
  commit only.
- Refuted, deliverable 21 and the objective of part F: not every issuer disables the audience check any more. Only
  `keycloak`, `dex` and `zitadel` do; `integration` requires `https://api.integration.example` (#1074) and
  `token-kinds` an audience per kind (#1073). A wrong audience is already refused with 401 (`TokenKindAudienceSpecIT`,
  `BffTokenKindSpecIT`). Left: a changed payload, a foreign issuer and a passed expiry.
- Deliverable 23 is partly done by #1073: `quarkus-config-doc.adoc` (line 52) now says that every kind of token needs
  an expected audience. The README, PEM and `enabled=true` examples remain.
- Refuted, deliverable 26: the parent is `cui-quarkus-parent` 2.3.1 (after #1077, #1082, #1088). It still sets
  `version.quarkus` 4.0.2.1, so the deliverable is unchanged.
- Deliverable 6: a test in dev mode with a JSON-RPC call may need `quarkus-devui` as a test dependency of the
  deployment module. A new dependency needs the operator's word first.
- Deliverable 29: the descriptor built into the local `target` directory already shows `preview` and the project
  version, so that half of the Done-when may hold already. The tracked JSON, `package.json`, `package-lock.json` and
  `npm install` remain.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done as a whole; 9, 22, 23 and 27 are partly done.
- Deliverable 9: a mistyped boolean is refused since #1094. Left: `test/TestConfig.java` (lines 63 to 72) still swallows errors.
- Refuted, deliverable 17: `SecurityEventCounter` has 43 events, not 42; the documented list already has
  `DPOP_SCHEME_MISMATCH`.
- Refuted (the claim on the audience check of the test issuers): only the issuers `keycloak`, `dex` and `zitadel` have the audience check disabled; `integration`
  (line 76) and the token kinds (lines 91 and 92) require one. Rejections are problem documents now, which changes the
  body assertions of deliverables 20 and 21.
- Deliverable 22: the 401 header is asserted by `ProblemDetailMappingIT` and `DpopSpecIT`, the 400 case by
  `BearerTokenResponseFactoryProblemDocumentTest`. Left: the cache headers on 400, the 403 header in an integration test,
  and reading a real answer with `InsufficientScopeChallengeParser`.
- Refuted, deliverable 23: the PEM example of the README is corrected (line 152). Its sample test must pass
  `ConfigurationGuard`.
- Deliverable 26: `BearerTokenResponseFactory.ErrorEntity` is gone; drop that part. Left: `JwtPropertyKeys.ISSUERS` in the list
  of the deployment README, and the other texts the deliverable names.
- Deliverable 27: `BearerTokenStatus` (lines 92 to 101) already names the cookie cases.
- Deliverable 8: skip `KEY_SOURCES` in `JwtPropertyKeys.ISSUERS`, which is a list and no setting.
- Deliverable 10: the producer takes `BearerTokenProducer.Settings`; the default cookie name is `__Host-Bearer`.
- Deliverable 6: two more copies of `test_public_key.pem` have no reference by name (added to Expected Surface).
- PLAN-02 has landed; the notes about waiting for it are history.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.

- #1098 changed `token-sheriff-quarkus-parent/README.adoc`, `quarkus-config-doc.adoc`, `test-impl-mapping.adoc` and
  VALIDATION-11.3 and 11.4. Keep their statements on inherited locators, generic supertypes and the `.env` file.
- #1099 (`be7395f5`, 2026-12-29) added the details on the integration stack and its memory to the README of the
  integration-test module; keep them. PLAN-05 runs beside this plan and edits `quarkus-integration.adoc`, `doc/validation/architecture.adoc`,
  `test-impl-mapping.adoc` and `ClientEngineNativeEndpoint`: edit other sections, and merge `main` before the first push.
- Memory limits: the build server does not pass the environment of the caller to a build, so the limits of `AGENTS.md`
  do not reach a routed integration-test build; it was killed twice each for PLAN-11 and PLAN-05 (exit 137). Start that
  one command with `--execution-mode in_process --no-parallel --timeout 1800` and the two limits in the environment, as a
  background command. All other builds stay routed.

## Claim Labels

- OBSERVED: the page reads `overallStatus`, `issues` and the listed fields — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/resources/dev-ui/qwc-jwt-status-config.js`
  (lines 439-660)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: qwc-jwt-status-config.js reads overallStatus 720-724, issues 738-743, publicKeyLocation 539, algorithmPreference 548, require*Time 617-630, cacheTtlSeconds, cacheSize, backgroundRefresh 661-670
- OBSERVED: the service sends `healthStatus` and constant timeout and log level texts — read at
  `TokenSheriffDevUIRuntimeService.java` (lines 124-254) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/runtime/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffDevUIRuntimeService.java:267 puts healthStatus UP/DOWN from the resolver outcome; logLevel constant INFO line 129; timeout texts constant lines 156-157
- OBSERVED: coverage is collected from `src/test/js` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/package.json` § `jest` (lines 80-85)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DEP/package.json:84-89 collectCoverageFrom lists src/test/js/**/*.js (without tests, mocks, setup); lines 90-93 also ignore src/test in coverage
- OBSERVED: two tests branch on `valid` — read at `TokenSheriffDevUIRuntimeServiceTest.java` (lines 108-134, 212-245) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/runtime/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffDevUIRuntimeServiceTest.java:122 'if (valid)' and :234 'if (isValid)' branch on the verdict; the file is unchanged, only the UnitTest sibling changed
- HYPOTHESIS: the loader states the health answer needs are reachable from the service without a change outside `runtime/` —
  confirm/refute at `TokenSheriffDevUIRuntimeService` § `getJwksStatus` (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffDevUIRuntimeService.java:96-117 reads getLoaderStatus over observedIssuerConfigs
- Verify-first clause (part A): settle the payload fields against the service before editing the page; a field that has a source stays.
- OBSERVED: the health-indicator browser test is nested in a condition — read at
  `token-sheriff-quarkus-parent/e-2-e-playwright/tests/01-verify-status-config.spec.js` (line 259)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: 01-verify-status-config.spec.js:255 and :259 nest the health assertion in two isVisible conditions; line 261 accepts Healthy or Issues
- OBSERVED: the scans filter on impact `critical` — read at
  `token-sheriff-quarkus-parent/e-2-e-playwright/tests/accessibility-wcag-compliance.spec.js` (lines 41, 54, 73)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: accessibility-wcag-compliance.spec.js:41-44, 54-57, 73-76 filter impact === critical before expecting an empty list
- OBSERVED: both Dev UI build steps run in development mode only — read at `TokenSheriffProcessor.java` (lines 641, 665) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java:1221 and 1245 run only in development
- HYPOTHESIS: `QuarkusDevModeTest` runs in the deployment module without a new dependency — confirm/refute at its `pom.xml`
  § `dependencies` (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DEP/pom.xml:81-85 has quarkus-junit-internal (holds QuarkusDevModeTest) but no quarkus-devui; IT/pom.xml:99-107 had to add it for Dev UI. Needs a test run
- HYPOTHESIS: the stricter scans report violations, how many is unknown — confirm/refute by running the `e2e-tests` profile
  (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: fixtures/test-fixtures.js:71 runs axe with wcag2aa, wcag21aa, best-practice; what a stricter filter reports needs an e2e-tests run
- Verify-first clause (part B): run the browser tests at the base first. Violations in Dev UI elements outside the extension are scoped out
  and named.
- OBSERVED: the producer passes the mapper registry and adds the rules — read at `TokenValidatorProducer.java` (lines 132,
  157-160) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidatorProducer.java:132 passes claimMapperRegistry; 158-159 add the rules
- OBSERVED: the resolver forwards audience-optional, expected type, grace period, retired count — read at
  `IssuerConfigResolver.java` (lines 328, 343, 791, 800) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigResolver.java:408-415, 420-430, 866-873, 875-882
- OBSERVED: the test configuration returns empty on `IllegalArgumentException` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/test/TestConfig.java`
  (lines 62-72)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: test/TestConfig.java:67-71 getOptionalValue catches IllegalArgumentException and returns Optional.empty()
- OBSERVED: Failsafe is only under `pluginManagement` and the runtime module does not declare it — read at
  `token-sheriff-quarkus-parent/pom.xml` (lines 144-238)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-quarkus-parent/pom.xml:206 failsafe sits inside pluginManagement (144-238); the runtime module pom names no failsafe plugin
- HYPOTHESIS: the removals the report made still go unnoticed (mutation runs not repeated) — confirm/refute by removing each line
  in a scratch copy (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Mutation not run; no test asserts that those settings are passed on
- HYPOTHESIS: a real Keycloak token has a claim a test rule can refuse without hitting other specs — confirm/refute at the realm
  files and `TestRealm` (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Realm files give optional scopes phone and address that no spec requests (git-visible IT sources), so a rule refusing that scope value hits only its own token
- Verify-first clause (part C): check that each named test still has the weakness. Without a safe mark, report it instead of adding a rule
  that affects other specs.
- OBSERVED: the responsiveness spec asserts neither success nor status — read at `HealthCheckResponsivenessIT.java` under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/health/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HealthCheckResponsivenessIT.java:125-141 checks only times; :62-72 records timeout as 5 s and error as 0; second test :101 accepts DOWN as well as UP
- OBSERVED: the cache test waits without `until` and configures 1 second — read at `JwksEndpointHealthCheckTest.java` (lines
  286-314) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/health/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwksEndpointHealthCheckTest.java:296 passes cache value 1, :303 await().atLeast(10 ms) has no until, so nothing waits
- OBSERVED: the cache expires by `System.currentTimeMillis()` — read at `JwksEndpointHealthCheck.java` (lines 187-190) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/health/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwksEndpointHealthCheck.java:203-206 and 147 use System.currentTimeMillis
- OBSERVED: the first guide example shows `HTTP` and no `loading` — read at
  `token-sheriff-quarkus-parent/doc/integration/health-checks.adoc` (lines 18-32)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/integration/health-checks.adoc:27 shows jwksType HTTP; the example (lines 18-32) has loadState but no loading key
- Verify-first clause (part D): check that both tests still have the weakness; a test that already fails as described is left alone.
- OBSERVED: queries and alert use the name without `operations` — read at
  `token-sheriff-quarkus-parent/doc/integration/metrics-integration.adoc` (lines 77, 80, 96)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: metrics-integration.adoc:77, 80, 96 use sheriff_token_validation_success_total
- OBSERVED: the success counter has base unit `operations` — read at `JwtMetricsCollector.java` (lines 131-169) under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/metrics/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwtMetricsCollector.java:143-147 builds the success counter with baseUnit operations
- OBSERVED: the event enum has 41 values, 36 failures and 5 successes — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/events/SecurityEventCounter.java` (lines 68-130)
  - verdict: contradicted | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 17). Read: SecurityEventCounter has 43 events, 38 failures and 5 successes
- HYPOTHESIS: the Prometheus names (report probe, not repeated) and that the timer exports no histogram buckets — confirm/refute
  at `/q/metrics` of the integration-test application (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Benchmark sources expect sheriff_token_validation_success_operations_total; timer buckets and the full name list need /q/metrics of a running application
- Verify-first clause (part E): read `/q/metrics` before writing any query; use what is exported and say where this spec differs.
- OBSERVED: the offline-access method is a `void` `@TestFactory` — read at `TokenValidationSpecIT.java` (lines 125-146) under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/token/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidationSpecIT.java:125-146 validateRefreshTokenWithOfflineAccess is a @TestFactory returning void
- OBSERVED: the four issuers disable audience validation — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties` (lines 42, 70,
  86, 101)
  - verdict: contradicted | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (audience of the test issuers). Read: disabled only for keycloak:43, dex:104, zitadel:119 of application.properties
- OBSERVED: the Zitadel capability set holds JWT access tokens only — read at `TestRealm.java` (lines 123-131) under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TestRealm.java:136-137 ZITADEL_CAPABILITIES holds JWT_ACCESS_TOKENS only
- HYPOTHESIS: the refused tokens of the API and bearer specs are all unparsable strings — confirm/refute at
  `api/ApiValidationSpecIT` and `bearer/BearerAuthSpecIT` (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ApiValidationSpecIT.java:303, 318, 383 and BearerAuthSpecIT.java:290, 329 send unparsable strings only
- HYPOTHESIS: a test realm issues an audience one issuer can require without breaking other specs — confirm/refute at the realm
  files under `IT/src/main/docker/keycloak/` (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: application.properties:76, issuer integration requires https://api.integration.example
- Verify-first clause (part F): run the suite at the base first. If the audience or the discovery severity breaks unrelated specs, narrow
  it and say so.
- OBSERVED: two README examples set no audience decision, one names a PEM file, line 276 says Quarkus 3.x — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc` (lines 117-153, 276)
  - verdict: contradicted | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 23). Read: README.adoc:119-153 has no audience decision and 276 says Quarkus 3.x, but the PEM path at 152 is corrected
- OBSERVED: the parent is `cui-quarkus-parent` 2.2.0 — read at `pom.xml` § `parent` (line 7)
  - verdict: contradicted | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 26). Read: pom.xml:7 names cui-quarkus-parent 2.3.1 (7ced572c to 2.2.1, c74355e6 to 2.3.0, 069aa14c to 2.3.1)
- HYPOTHESIS: that parent sets Quarkus 4.0.2.1 (read in the local Maven repository, outside this repository) — confirm/refute with
  the effective POM (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Local Maven repository: cui-quarkus-parent-2.3.1.pom:53 sets version.quarkus 4.0.2.1; no pom of this repository that was searched overrides it
- OBSERVED: key patterns, a repeated property and the heap values above — read at
  `token-sheriff-quarkus-parent/doc/configuration/native-image-configuration.adoc` (lines 21, 56, 95-96, 144-146, 155-158)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: native-image-configuration.adoc:21, 56, 146 include key patterns; :95-96 repeat additional-build-args; :144-145 8g heap in 4g, :156-158 4g in 64m
- Verify-first clause (part G): recheck every listed sentence; #1054 and #1055 already changed some of these files. Drop what is fixed.
- OBSERVED: the two dependencies are declared — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml`
  (lines 67-74)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RT/pom.xml:69 quarkus-config-yaml and :73 quarkus-hibernate-validator; DEP/pom.xml:68 and :72 the deployment artifacts
- OBSERVED: the descriptors say `stable` (line 16) and `preview` (line 12) — read at `quarkus-extension.json` and `.yaml` under
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/`
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: quarkus-extension.json:16 stable, 21 and 26 1.0.0-SNAPSHOT; yaml:12 preview
- HYPOTHESIS: nothing relies on Bean Validation or YAML through the runtime module — confirm/refute by building the dependent
  modules without them (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a build; pom.xml:69, 73 declare both, the only jakarta.validation use is a string at TokenSheriffProcessor.java:195
- HYPOTHESIS: the build generates the JSON descriptor from the YAML file once the tracked JSON is gone — confirm/refute at the
  `extension-descriptor` goal of the runtime POM (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: client-quarkus tracks only the YAML and its built target/classes holds a JSON made from it; RT/pom.xml:134-147 runs the same extension-descriptor goal
- Verify-first clause (part H): check what the dependent modules use before removing anything.
- OBSERVED: the script prunes all Docker data and discards the output — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/benchmark-with-monitoring.sh` (line 369)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: scripts/benchmark-with-monitoring.sh:369 runs docker system prune -f --volumes with output to /dev/null
- OBSERVED: the verify script runs the certificate generation — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/verify-environment.sh` (lines 29-33)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: scripts/verify-environment.sh:29-33 changes to the certificates directory and runs ./generate-certificates.sh
- OBSERVED: the generation deletes certificate and key, lists `zitadel` and sets mode 600 — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/docker/certificates/generate-certificates.sh`
  (lines 18, 28, 55)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: generate-certificates.sh:18 removes crt and key, :28 SAN includes dns:zitadel, :55 chmod 600 on localhost.key
- OBSERVED: the build script skips the build when any `*-runner` exists — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/build-native-if-needed.sh` (lines 9-12)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: scripts/build-native-if-needed.sh:10-12 builds only when find returns no *-runner; else branch at :50-51 reuses it
- OBSERVED: no published port of the two compose files names a host address — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/docker-compose.yml` (lines 9, 33-34, 89, 149, 216, 288)
  and `token-sheriff-quarkus-parent/e-2-e-playwright/docker-compose.yml` (lines 25-26)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IT docker-compose.yml:9, 33-34, 89, 149, 216, 288 and e-2-e-playwright/docker-compose.yml:25-26 publish without a host address
- OBSERVED: the four images carry no digest and Dependabot allows only Keycloak for compose — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/docker-compose.yml` (lines 6, 210, 235, 259) and
  `.github/dependabot.yml` (lines 46-64)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: docker-compose.yml:6, 210, 235, 259 are tag only (Keycloak has a digest); .github/dependabot.yml:56-57 allows only Keycloak
- HYPOTHESIS: no build, workflow or document refers to the monitoring script by name — confirm/refute with a content search over
  the repository (verify-at-outline)
  - verdict: corroborated | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No file names benchmark-with-monitoring; its docker system prune is at line 369
- HYPOTHESIS: no test or benchmark reaches a published port from another host or from a container through the host —
  confirm/refute by running the integration, browser and benchmark set-ups (verify-at-outline)
  - verdict: unverifiable | checked_at: be7395f5 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No extra_hosts, host-gateway or network_mode in the compose files; host.docker.internal serves the reverse direction only. The claim asks for runs of the three set-ups
- Verify-first clause (part I): search every caller of the three scripts before changing their behaviour. If a container needs a port on a
  non-loopback address, keep that one and say why.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/runtime/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/runtime/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/resources/dev-ui/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/js/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/package.json`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/tests/01-verify-status-config.spec.js`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/tests/03-verify-token-debugger.spec.js`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/tests/self-devui-accessible.spec.js`
- OBSERVED: `token-sheriff-quarkus-parent/doc/development/devui-implementation.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/tests/accessibility-wcag-compliance.spec.js`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/fixtures/test-fixtures.js`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/playwright.config.cjs`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/test/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/resources/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/resources/application.properties`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/resources/logging.properties`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/producer/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/test/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/jwe/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/servlet/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/metrics/MetricsIntegrationTest.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/endpoint/` (rule bean)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/` (new rule spec)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/README.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/health-checks.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/health/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/health/`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/metrics-integration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/jwt-metrics-grafana-dashboard.json`
- OBSERVED: `token-sheriff-quarkus-parent/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/jwt-validation-metrics.md`
- OBSERVED: `doc/validation/architecture.adoc`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/observability/` (new guard test)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/token/TokenValidationSpecIT.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/token/UnknownKidRefreshSpecIT.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/bearer/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/api/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/InsufficientScopeChallengeSpecIT.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/TestRealm.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/TestProviders.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/resources/junit-platform.properties`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/docker/keycloak/` (second user)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenResponseFactoryTest.java`
- OBSERVED: `doc/validation/specification/multi-idp-testing.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/package-info.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenStatus.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenResponseFactory.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/JwtPropertyKeys.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/package-info.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/configuration/`
- OBSERVED: `token-sheriff-quarkus-parent/doc/performance/native-optimization-guide.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/development/quarkus-test-setup.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-extension.json`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-extension.yaml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/docker/certificates/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/docker-compose.yml`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/docker-compose.yml`
- HYPOTHESIS: `token-sheriff-quarkus-parent/doc/integration/https-integration-testing.adoc` (names the certificate script)
- OBSERVED: `.github/dependabot.yml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/package-lock.json` (deliverable 29: repeats the version `1.0.0-SNAPSHOT`, lines 3 and 9)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/resources/keys/test_public_key.pem` (deliverable 6: unused copy)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/resources/keys/test_public_key.pem` (deliverable 6: unused copy)

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part B follows part A; part F follows part E; part H follows part G. The order of the
  deliverables keeps this.
- Overlaps with (part A): part H of this plan (`package.json`).
- Adjacent to (part A): the runtime behaviour of the extension (producer, configuration, access log), owned by the
  Quarkus runtime work (PLAN-02); untouched.
- Order (part B): after part A of this plan.
- Sequencing (part B): that plan changes the health test in `01-verify-status-config.spec.js` and the page the scans
  read.
- Overlaps with (part B): part C of this plan (deployment test package).
- Adjacent to (part B): the runtime behaviour of the extension, owned by the Quarkus runtime work (PLAN-02); untouched.
- Overlaps with (part C): part B of this plan, PLAN-02 (part E), part I of this plan, part G of this plan, part E of
  this plan (deployment and `config/` tests, `security/`, `README.adoc`, mapping).
- Adjacent to (part C): SA-1 / PLAN-22 of `client-framework-aspects` (`typ` check, `expected-token-type`): only the
  forwarding is tested, with a case refused before and after it. QK-3 (booleans) and QK-10 (key sources) belong to the
  Quarkus runtime work (PLAN-02).
- Adjacent to (part D): `JwksEndpointHealthCheck`, read and not changed.
- Overlaps with (part E): part C of this plan (`test-impl-mapping.adoc`).
- Adjacent to (part E): `JwtMetricsCollector` and `BearerTokenProducer`, read and not changed (the Quarkus runtime work
  (PLAN-02)).
- Order (part F): after part E of this plan.
- Sequencing (part F): both change `TokenValidationSpecIT`.
- Overlaps with (part F): PLAN-02 (part E) (`client/`), part C of this plan (`producer/` tests), part G of this plan
  (`application.properties`).
- Adjacent to (part F): The Quarkus runtime work (PLAN-02) changes the response format of `BearerTokenResponseFactory`;
  assert what is on `main` at the start. SA-1 / PLAN-22 of `client-framework-aspects`: no case here rests on the `typ`
  check.
- Overlaps with (part G): part F of this plan, PLAN-02 (part E), part C of this plan, part I of this plan
  (`README.adoc`, `application.properties`, `config/` tests).
- Adjacent to (part G): SA-1 / PLAN-22 of `client-framework-aspects` edits the `expected-token-type` text in
  `quarkus-config-doc.adoc` and `JwtPropertyKeys`: start after it has merged. The Quarkus runtime work (PLAN-02) changes
  runtime classes whose Javadoc is listed here, and QK-15.
- Order (part H): after part G of this plan.
- Sequencing (part H): that plan rewrites the YAML examples of `RT/README.adoc` where the sentence or the properties of
  deliverable 28 go.
- Overlaps with (part H): part A of this plan (`package.json`).
- Adjacent to (part H): release and CI settings (the build and benchmark work (PLAN-03)), not edited here.
- Overlaps with (part I): PLAN-02 (part E), part C of this plan, part G of this plan (`README.adoc`).
- Adjacent to (part I): benchmarking and CI workflows (the build and benchmark work (PLAN-03)), which call the build
  script and run the stack; not edited here.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-07-quarkus-dev-ui-tests-guides.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
