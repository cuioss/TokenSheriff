# Token-Sheriff - AI Agent Guidance

Token-Sheriff is an OAuth 2.0 and OpenID Connect library for Java and Quarkus: token validation, a client
engine, a session layer and the Quarkus extensions for them. This file guides coding agents of any vendor.

Modules: `token-sheriff-validation` (core validation), `token-sheriff-client` (framework-agnostic OIDC/OAuth
client engine), `token-sheriff-session` (opt-in, framework-neutral session layer above the client),
`token-sheriff-quarkus-parent` (the validation, client and BFF extensions with their `-deployment` modules,
the native integration tests and the Playwright tests), `benchmarking`, `bom`.

## Essential Build Commands

Use the Maven wrapper `./mvnw`, never a locally installed `mvn`. The `pom.xml` files state few versions:
Java release, Quarkus (`version.quarkus`) and most build configuration come from the `cui-quarkus-parent`
chain. One exception: `token-sheriff-validation` is compiled for Java 21 (`maven.compiler.release` and
`cui.rewrite.java.level` in its `pom.xml`, always the same value), because consumers such as Apache NiFi 2
run on Java 21. Use only Java 21 language and API there (`token-sheriff-validation/README.adoc`, "Java Level").

```bash
./mvnw clean verify                      # development build
./mvnw clean install                     # full build with all tests
./mvnw clean verify -pl <module> -am     # one module with the modules it depends on
./mvnw verify -pl <module> -am -Dtest=ClassName#methodName -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=true -Djacoco.skip=true
./mvnw clean verify -Pintegration-tests -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests -am
./mvnw clean verify -Pbenchmark -pl benchmarking/benchmark-core                # micro-benchmarks
./mvnw clean verify -Pbenchmark -pl benchmarking/benchmark-integration-wrk     # integration benchmarks
```

- Use `verify`, not the `test` goal.
- A single-test run can be green having run nothing, because `failIfNoSpecifiedTests=false` applies to every
  module: confirm in the Surefire summary or `target/surefire-reports` that the test ran. Without
  `-DskipITs=true` the module's Failsafe suites run too, and without `-Djacoco.skip=true` a focused run of
  `token-sheriff-client` fails its refresh-path coverage gate.
- A new consumer of the `generators` test jar declares `<type>test-jar</type>`
  (`token-sheriff-validation/doc/UnitTesting.adoc`, "Consuming the Artifact Inside the Reactor").

### One Integration Stack per Machine

- One integration, JFR or benchmark run per machine at a time: all checkouts share the Compose project name,
  image tags and ports.
- `clean` on a reactor that includes the integration-test module stops the running stack of this checkout and
  removes its images and volumes, and deletes the `target/` the containers log into. To keep a stack running,
  omit `clean`; `-Dexec.skip=true` is not enough.
- On a 16 GB machine, run the integration-test command with `QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g
  MAVEN_OPTS=-Xmx1g` in the environment, and no other Maven build beside it. Through plan-marshall, give them to
  `maven run` with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g"` and `--no-parallel`: a build
  routed to the build server does not take the caller's environment.
- An integration run that fails at the start of the stack writes a log per service to the log directory and
  stops the containers it started. It does not stop one that ran before; the last lines name one the start itself
  replaced. `KEEP_STACK_ON_FAILURE=true` keeps
  them for a look, and they then block the next run of every checkout: stop them with
  `scripts/stop-integration-container.sh` of the integration-test module of that checkout before you go on.
- A start that ends with "host port 1090 did not answer" and "the container of Keycloak is healthy" most likely
  names a fault of the machine's port forwarding, which no further run repairs; the log of Keycloak the lines
  name rules out a Keycloak that takes the connection and does not answer. The same holds for the
  other ports the message can name. Check the port with a container of the stack up
  (`KEEP_STACK_ON_FAILURE=true`): `curl -k -m 6 https://localhost:1090/health/ready`.
- With Rancher Desktop on WSL, such a dead port can come from a forwarding rule that a stopped stack left behind:
  it sends the port to a container that is gone. With no stack running, list the rules (this only reads):
  `wsl.exe -d rancher-desktop -- sh -c 'nsenter -t "$(pidof -s dockerd)" -n iptables -t nat -S DOCKER'`. A rule for
  a port no running container publishes (`docker ps`) is stale. Removing exactly that rule (`-D` in place of `-A`)
  brought the ports back without a restart. Ask the user before you remove one or restart Rancher Desktop: all
  sessions share the Docker VM.

Details, including how the container user writes its logs (test script changes under `umask 077`):
`token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/README.adoc`.

### Verifying Build-Configuration Claims

The effective configuration is inherited, so check it before acting on the local POMs
(`./mvnw help:effective-pom`, add `-Ppre-commit -pl <module>` for the profile and module in question; `-N`
for the root only):

- Do not call a mechanism missing or unconfigured after searching only this repository.
- Before adding `<repositories>`, `<pluginRepositories>` or a plugin `<execution>`, read the parent chain:
  Maven merges these by `id`, so a reused id overrides the inherited entry. Never reuse `central` for an
  additional repository.
- Before trusting a build assertion, check that its phase does not run after a mutation it polices. An
  `<execution>` without `<phase>` takes the goal's default phase (`rewrite:run`: `process-test-classes`).
- Before adopting a snapshot version-property pin, verify the contents of every artifact the property
  governs from the remote repository, not from `~/.m2`.

## Pre-Commit Validation

1. `./mvnw -Ppre-commit clean verify`. Fix all errors and warnings. The profile rewrites files (license
   headers, OpenRewrite), so check `git status` afterwards and commit what it changed.
2. `./mvnw clean install`, without errors or warnings, all tests passing.
3. The integration-test command above.

A task is complete only after all three succeed.

### OpenRewrite Markers

A marker (`/*~~(TODO: ...)~~>*/`) is a request to act:

- Never commit code with markers present.
- Fix the flagged defect. Narrow a caught exception to what the callee declares; do not suppress
  `InvalidExceptionUsageRecipe` except in the sanctioned forms.
- Suppress `CuiLogRecordPatternRecipe` only for a demonstrated false positive, with a comment naming it.
- Never accept `CuiLoggerStandardsRecipe` rewriting `%n` to `%s`; suppress it at the site.
- Do not override the parent's `license:format` or `rewrite:run` executions, never redeclare
  `activeRecipes`, and keep the parent-drift guard in the local `pre-commit` profile.

The sanctioned forms and their sites: `doc/developer/openrewrite-markers.adoc`.

## Code Standards

- Pre-1.0: remove unused code instead of deprecating it; no `@Deprecated`, no backward compatibility, no
  "remove in vX" comments. Design the APIs for how they should be after 1.0.
- In `token-sheriff-validation`, write three or more static imports from one type as a star import; the
  `pre-commit` profile rewrites them.
- Before adding an overload that production code will prefer over a public or protected method of a
  non-final class, check whether anything overrides that method, test doubles included. If so, the new
  overload silently stops the override from being called (ADR-0006). A test double that starts timing out
  points to this, not to flakiness.
- CDI: constructor injection with `final` fields (no `@Inject` for a single constructor),
  `@ApplicationScoped` for stateless services. A bean an application may replace is `@Reserve` with
  `@Priority(0)`, as `TokenSheriffBffProducer.pendingAuthorizationStore` is. `io.quarkus.arc.DefaultBean` is
  deprecated for removal; `TokenSheriffClientProducer` still uses it and is moved when next changed.
- Logging: `de.cuioss.tools.logging.CuiLogger` (`private static final LOGGER`), `%s` for every parameter,
  `LogRecord` constants for INFO (1-99), WARN (100-199) and ERROR (200-299), documented in
  `doc/LogMessages.adoc`. The exception argument comes first.
- Javadoc on every public and protected type and method (parameters, returns, exceptions), with `@since`,
  thread-safety notes, examples for complex types, and a `package-info.java` per package.

## Tests

- JUnit 5, Arrange-Act-Assert; `@QuarkusTest` for CDI context tests, `@QuarkusIntegrationTest` for the
  packaged application, HTTPS for every integration test.
- Test data comes from `cui-test-generator` (`Generators`, `@EnableGeneratorController`). Three or more
  similar variants are a `@ParameterizedTest` (`@CsvSource`, `@ValueSource`, `@MethodSource`).
- A test that reads `TestLoggerFactory.getTestHandler().getRecords()` while another thread may still log
  reads a `List.copyOf` of it: the synchronized list guards a copy, not an iteration.
- A test class that a pull request creates or grows should stay at or under 500 lines, or the pull request
  body says why. No check enforces this, and existing larger classes need no split. A split is a pure move by
  topic into `{Original}{Topic}Test` siblings (at most one package-private `{Original}Support` fixture), with
  no assertion changed and the same test count before and after.
- Coverage: the SonarCloud new-code quality gate in CI is the authority. The module-wide rule (instruction
  and branch at 0.80) runs only with `-Pcoverage`, a local diagnostic. The refresh-path classes of
  `token-sheriff-client`, listed in the `refresh-path-coverage-check` execution of its `pom.xml`, have a stricter
  per-class gate that fails a plain `./mvnw clean verify`.
- Before trusting a coverage gate or another check, prove that it can fail
  (`doc/client/specification/test-strategy.adoc`, "Coverage gates" and "Signal integrity"; they apply to
  every module).

## Documentation

AsciiDoc (`.adoc`) with TOC, numbered sections, `:source-highlighter: highlight.js`, `xref:` rather than
`<<>>`, and a blank line before every list. The hub is `doc/README.adoc`. Write package and ArchUnit patterns
with literal periods, never with the ellipsis character: `DocumentedPackagePatternTest` fails the build.

## Git Workflow

All changes reach `main` through a pull request; `main` is protected.

1. Create a feature branch (`git checkout -b <branch-name>`), commit, push (`git push -u origin <branch-name>`).
2. `gh pr create --repo cuioss/TokenSheriff --head <branch-name> --base main --title "<title>" --body "<body>"`
3. `gh pr checks --watch` until CI is green.
4. Answer every comment of the AI reviewers: fix it, or reply why it needs no change, then resolve it. Ask
   the user when uncertain. After the first comment on the wording of a document, have the whole changed
   document read against the code it describes and correct every such place in one push: a reviewer that
   reviews every push names one sentence per round, and each round costs a full build.
5. Merging goes through the merge queue. Never bypass branch protection or a required check, and never merge
   with a failing check or an unresolved reviewer comment. If a merge is blocked, report why instead of
   working around it.
6. Return to `main`: `git checkout main && git pull`.

## Working Rules

- Ask when a requirement is ambiguous or the decision is the user's; make routine choices yourself and say
  which you made. Do not invent a practice for a choice that matters: research it, and ask if none is
  established.
- Always ask before adding a dependency.
- Do not create new documents without the user's approval; extend the relevant one.
- Temporary files go to `.plan/temp/`.
