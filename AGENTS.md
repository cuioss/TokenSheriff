# Token-Sheriff - AI Agent Guidance

Token-Sheriff is a high-performance OAuth 2.0 and OpenID Connect token validation library for Java/Quarkus applications. This document guides AI coding agents when working with the codebase.

## Dev Environment Tips

### Build System
- **Build tool**: Maven, via the wrapper (`./mvnw`) — never a locally installed `mvn`
- **Java version**: as declared by `maven.compiler.release` in the root `pom.xml`. One exception: `token-sheriff-validation` is compiled for Java 21, set by `maven.compiler.release` and `cui.rewrite.java.level` in its own `pom.xml` (always the same value in both), because consumers such as Apache NiFi 2 run on Java 21. Use only the Java 21 language and API there; see "Java Level" in `token-sheriff-validation/README.adoc`
- **Primary framework**: Quarkus, pinned by `version.quarkus` in the root `pom.xml`

Deliberately no version numbers here: this file is not a source of truth for them and
silently goes stale. Read the root `pom.xml` and `.mvn/wrapper/maven-wrapper.properties`
when a concrete version matters.

### Build-Configuration Verification

This project inherits its build configuration from `cui-java-parent`, so the `pom.xml` files in this
repository are not the effective configuration. The authoritative resolution command is:

```bash
./mvnw help:effective-pom
```

That bare form is recursive: it walks the whole reactor and emits one effective POM per module,
wrapped in a single `<projects>` element. `.mvn/maven.config` pins only `-T1C`, which sets build
parallelism and does not change that recursion — pass `-N` to restrict the output to the invoked
(root) project. What the resolution does not show is configuration that lives in a profile which is
currently inactive (for example `pre-commit`): it reflects only the profiles active for that
invocation. Activate the profiles and narrow to the module that the claim is actually about:

```bash
./mvnw -Ppre-commit help:effective-pom -pl <module>
```

- **Before agreeing that a mechanism is missing or unconfigured**, read the parent POM chain and the
  effective POM. A repo-scoped search alone proves nothing about inherited configuration: absence
  from this tree is not absence from the build.
- **Before adding a `<repositories>` or `<pluginRepositories>` declaration** — or any element Maven
  merges by id, such as a plugin `<execution>` — walk the parent chain to its root and read the
  effective POM first. Maven keys these elements by `id`: an entry whose id matches an inherited one
  merges into that entry instead of being appended beside it, with the child's values winning field
  by field while fields the child omits stay inherited from the parent. Reusing an id therefore
  partially overrides the inherited entry rather than adding a second channel. Never reuse a
  super-POM reserved id such as `central` for an additive channel.
- **Before believing a build assertion enforces anything, check its phase against the phase of
  every mutating execution it is meant to police.** An assertion must not run after a mutation it
  polices: the mutation would have already normalised the tree, so the assertion inspects its own
  fixture and cannot fail by construction. A green exit code then proves nothing, and a clean tree
  observed afterwards is evidence that the mutation ran — not that the gate enforces anything.
  Resolving the phase is not optional guesswork: **an `<execution>` with no declared `<phase>`
  takes its goal's default phase from the plugin descriptor**, which no POM in this repository
  shows. Read the descriptor (`./mvnw help:describe -Dplugin=<groupId>:<artifactId> -Ddetail`) or
  the plugin's documentation; never assume "no phase" means "not bound". This is exactly how
  `rewrite:run` (descriptor default `process-test-classes`) silently preceded the `verify`-phase
  `rewrite:dryRun` assertion that was supposed to police it.
- **Before adopting an unreleased snapshot version-property pin**, enumerate every artifact that
  property governs — the main jar and every classifier — and verify each one's actual contents from
  the remote repository rather than a possibly-warm `~/.m2`. Compare class counts against the last
  known-good release.

### Project Structure
Multi-module Maven project:
- `token-sheriff-validation/` - The core Token-Sheriff validation library
- `token-sheriff-client/` - The framework-agnostic OIDC/OAuth client engine
- `token-sheriff-session/` - The opt-in, framework-neutral session layer above the client engine
- `token-sheriff-quarkus-parent/` - Quarkus framework integration: the validation extension, the client
  extension and the opt-in BFF extension `token-sheriff-bff-quarkus` (+ `-deployment`), the browser-facing
  edge over `token-sheriff-session` (`doc/bff/integrator-guide.adoc`); the integration-test module
  `token-sheriff-quarkus-integration-tests` runs all three against Keycloak in a native image
- `benchmarking/` - Performance benchmarking modules
- `bom/` - Bill of Materials for dependency management

### Essential Build Commands

This section and *Test Execution Commands* below collect the everyday build and test commands for
the whole repository. They are not the only place commands appear: *Build-Configuration
Verification* and *Pre-Commit Validation* in this file state the commands for their own tasks, and
module READMEs (for example under `benchmarking/` and `token-sheriff-quarkus-parent/`) state the
commands specific to their module.

```bash
# Development build
./mvnw clean verify

# Full build with all tests
./mvnw clean install

# Build single module (with the modules it depends on)
./mvnw clean verify -pl <module-path> -am

# Run single test
./mvnw verify -pl <module-path> -am -Dtest=ClassName#methodName -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=true -Djacoco.skip=true
```

**`clean` normally stops the integration stack.** In `token-sheriff-quarkus-integration-tests` the
`exec-maven-plugin` execution `stop-docker-containers` is bound to `pre-clean` and runs
`./scripts/stop-integration-container.sh --clean`, which tries to stop the running Docker Compose
stack and remove its images and volumes. A stack another worktree started is left alone (_One
integration stack per machine_ below). The stop is best-effort: the execution accepts exit code 1
beside 0, and the script exits 0 without stopping anything when Docker Compose or the Docker daemon is
unavailable, so a failing compose command or a missing Docker does not fail the build. Every reactor
`clean` that includes that module (the development build above, *Run all tests* below) therefore
normally ends an integration or benchmark session that is running at the time, but the stack can also
survive while `clean` deletes `target/` underneath it. To keep it running, run the command without
`clean` (for example `./mvnw verify`), so that neither the `pre-clean` stop nor the deletion of
`target/` happens. Adding `-Dexec.skip=true` is not
enough: it skips only the stop script, while `clean` still deletes the module's `target/`, which
`docker-compose.yml` bind-mounts into the running containers as their log directories
(`${LOG_TARGET_DIR:-./target}` and `${RETRY_PROBE_LOG_DIR:-./target/retry-probe}`, the log
`WellKnownRetryConfigSpecIT` reads).

**One integration stack per machine.** The Compose project takes its name from the module directory,
`token-sheriff-quarkus-integration-tests`, and that name, the image tags
(`token-sheriff-integration-tests:distroless` and `:jfr`) and the published host ports are the same in
every checkout and git worktree. Two integration, JFR or benchmark runs on one machine therefore cannot
run side by side. The scripts ask Docker which directory the running containers were started from: while
the stack of another worktree runs, `start-integration-container.sh` refuses and names the owner, and
`stop-integration-container.sh`, `clean` included, stops and removes nothing. The refusal comes after the
native build, and the image tag is shared all the time: a build replaces the image another worktree has
built and not started yet. So run one at a time still. Through plan-marshall, start these builds with
`maven run --no-parallel`: the build server then runs no other build beside them, routed or in process,
and `build_server queue` shows who builds and until when. A build started directly (`./mvnw`) takes no
part in that order: before such a start, look for a Maven process of another checkout with
`-Pintegration-tests`, `-Pjfr` or `-Pbenchmark` and for containers of the project (`docker ps`).
The native build of the integration module takes about 12 GB of memory: on a machine with 16 GB, a
second Maven build of any kind at the same time has ended with one of the two killed by the kernel
(`dmesg` names the process). A killed integration build has left its nested native build running as a
container; the session that started it removes it.

**Memory limits for the native build.** On a machine with 16 GB, set two limits in the environment of
the integration-test command:

```bash
QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g \
  ./mvnw clean verify -Pintegration-tests -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests -am
```

`QUARKUS_NATIVE_NATIVE_IMAGE_XMX` bounds the heap of the native-image build, and `MAVEN_OPTS` that of
Maven, which the integration module starts a second time inside the first. Without the limits the kernel
has killed the native-image build (exit code 137) with no other build running; with them the command has
passed. They are environment variables only: no project file holds them, and CI does not need them.

**How the container user writes its log.** The application containers run as a user that is not the
user of the build (`nonroot` in the distroless image, uid 1001 in the JFR image).
`start-integration-container.sh` therefore creates the files they write before it starts them, empty and
writable for every user (`a+rw`): `quarkus.log` in each log directory and, for the `jfr` image,
`target/jfr-output/jwt-profile.jfr`. Their directory gets search permission (`a+x`) and no write access
for others, because the default log directory is the module's `target/`, which holds the native
executable. The search permission is needed: a build under a umask of 077, as the build server runs it,
creates `target/` with mode 700, and the container user then cannot reach a file in it. A start by hand
in a shell with a umask of 022 does not show that. A change to the script is tested under `umask 077`
too.

**What the single-test command skips, and what it cannot check.** `-Dtest` selects Surefire tests
only. Without `-DskipITs=true`, `verify` still runs every Failsafe suite of the selected module (in
`token-sheriff-client`, `WiredFlowNegativePathIT`); without `-Djacoco.skip=true`, a focused run of
`token-sheriff-client` then fails the refresh-path `jacoco:check` described under *Testing Framework*,
because one test class does not cover the refresh path. `-Dsurefire.failIfNoSpecifiedTests=false`
applies to every module `-am` builds, so a misspelled class or method gives a green build that ran
nothing in the selected module: confirm in the Surefire summary
(`Tests run: …` for the selected module) or in its `target/surefire-reports` that the requested test
ran.

**The test fixtures resolve in the reactor before `package`.** `token-sheriff-validation` publishes
its test fixtures through the `maven-jar-plugin` `test-jar` goal with the `generators` classifier.
`token-sheriff-client`, `token-sheriff-validation-quarkus` and
`token-sheriff-quarkus-integration-tests` consume it in `test` scope, and `benchmarking/benchmark-core`
consumes it in `compile` scope; every consumer declares it with `<type>test-jar</type>` and the
`generators` classifier. That type lets a reactor build resolve the fixtures from
`token-sheriff-validation/target/test-classes`, so a reactor `./mvnw clean test-compile`, and
`./mvnw test-compile -pl <module> -am`, compile without the jar having been built. When you add a new
consumer of the fixtures, declare it the same way: declared as a plain `jar`, the dependency resolves
only after `package` and a build stopping before it fails with "package
`de.cuioss.sheriff.token.validation.test…` does not exist". `-DskipTests` does not skip every test:
`benchmarking/benchmark-integration-wrk` sets the Surefire `skipTests` parameter to `false` in its
plugin configuration, which overrides the user property, so a reactor `package -DskipTests` still runs
that module's WRK parser unit tests.

### Code Standards
- **Indentation**: 4 spaces (configured in `.editorconfig`)
- **Line endings**: Unix-style (LF)
- **Encoding**: UTF-8
- **Java features**: Use the modern Java features the configured release level allows (records, sealed classes, pattern matching, text blocks)
- **Lombok**: Use `@Builder`, `@Value`, `@NonNull`, `@ToString`, `@EqualsAndHashCode` appropriately
- **Static imports**: In `token-sheriff-validation`, write three or more static imports of members of
  one type as one star import (`import static org.junit.jupiter.api.Assertions.*;`). The `pre-commit`
  profile rewrote explicit ones to that form there, in test classes, so they cost a commit of the
  rewritten files. `token-sheriff-client` and `token-sheriff-session` hold no file with three explicit
  ones either. The modules below `token-sheriff-quarkus-parent` do, and the profile leaves them as they
  are.
- **Preferred overloads**: Before adding an overload that production code will prefer over an
  existing public method, ask two questions. Is the existing method overridable — is it public or
  protected on a non-final class? And does anything actually override it? Include test doubles in
  that second answer: subclasses of a production class are the population most likely to override a
  method and least likely to be thought of as consumers, so a search that looks only at production
  callers will report "nothing overrides it" and be wrong. If anything does override it, adding the
  preferred overload is a behavioural break for every overrider — their override stops being
  called — regardless of the change being source- and binary-compatible. Compatibility is not the
  test; dispatch is. See ADR-0006 for the decision this check enforces.

  Reviewer corollary: a test that extends a production class and starts timing out is a first-class
  suspect for a dispatch-target change, not a flake. Re-read the dispatch path before re-running it,
  retrying it, or marking it flaky — a timeout is what an override that no longer runs looks like
  when the real implementation blocks on I/O the double was there to avoid.

### Logging Standards
This project uses CUI logging standards with Java Util Logging:
- Logger: `de.cuioss.tools.logging.CuiLogger` (private static final LOGGER)
- **Format specifier**: Always use `%s` for parameter substitution (NEVER `{}`, `%.2f`, `%d`)
- **Structured logging**: Use `de.cuioss.tools.logging.LogRecord` for INFO/WARN/ERROR messages
- **LogRecord ranges**: INFO (1-99), WARN (100-199), ERROR (200-299)
- **Documentation**: All log messages must be documented in `doc/LogMessages.adoc`
- **Exception logging**: Exception parameter always comes first

## Testing Instructions

### Testing Framework
- **Primary**: JUnit 5 (Jupiter)
- **Test patterns**: AAA pattern (Arrange-Act-Assert)
- **Log records under concurrency**: A test that reads the records of the test log handler (`TestLoggerFactory.getTestHandler().getRecords()`) while another thread may still log, such as a thread of a mock server or a scheduler, reads a copy (`List.copyOf`): the list of `cui-test-juli-logger` 2.1.4 is a `Collections.synchronizedList`, which guards a copy and not an iteration.
- **Coverage requirement**: two independent rules apply, at different granularities and on different lanes. The rule inherited from `cui-java-parent` is `element=BUNDLE` and gates **both** counters — `INSTRUCTION COVEREDRATIO >= 0.80` **and** `BRANCH COVEREDRATIO >= 0.80` — so it counts instructions and branches, never *lines*. It is declared inside the opt-in `coverage` profile, so a plain `./mvnw clean verify` never applies it. In `token-sheriff-client` the five refresh-path classes (`flow.RefreshFlow`, `token.RotationResult`, `token.RefreshTokenFamily`, `lifecycle.RefreshScheduler`, `lifecycle.InMemoryTokenStore`) carry a stricter per-class floor — `BRANCH >= 0.80` **and** `INSTRUCTION >= 0.90` — enforced on the **default** lane, so a plain `./mvnw clean verify` fails on a refresh-path coverage regression. See `doc/client/specification/test-strategy.adoc` § Coverage gates.
- **Coverage check**: the SonarCloud new-code quality gate in CI is the coverage authority; `./mvnw clean verify -Pcoverage` is an opt-in local diagnostic for the module-wide bundle rule, not a merge gate; the refresh-path per-class gate needs no profile flag and already runs under `./mvnw clean verify`.
- **Signal integrity**: the rules for proving a check discriminates before trusting its verdict — coverage-gate negative controls, measuring from `clean`, no-verdict versus failing-verdict, and asserting identity rather than a proxy property — are stated once in `doc/client/specification/test-strategy.adoc` § Signal integrity, and that section applies to every module in this repository.

### Test Class Size
- **Guideline**: avoid test classes above 500 lines. This is a guideline, not a gate: no build or review check fails
  on it, and an existing class above 500 lines carries no obligation to be split.
- **New or grown classes**: a test class that a pull request creates or grows should stay at or under 500 lines.
  When it cannot, the pull request body gives the reason.
- **Splitting (advice)**: when a class is split, split it by topic into sibling classes in the same package
  (`{Original}{Topic}Test`, plus at most one package-private `{Original}Support` fixture for shared setup), as a pure
  move: test methods move verbatim, no assertion, input or expected value changes, and no test is added, removed or
  renamed, so the executed test count is identical before and after.

### CUI Test Generator
This project has CUI Test Generator dependencies available for test data generation:
- Provides type-safe, consistent test data generation
- Use `@CsvSource` for simple data
- Use `@ValueSource` for single parameter variations
- Use `@MethodSource` for complex parameterization

### Parameterized Tests
Mandatory for 3+ similar test variants. Common annotations:
1. `@CsvSource`
2. `@ValueSource`
3. `@MethodSource`

### Test Execution Commands
```bash
# Run all tests (verify, not test: see Essential Build Commands).
# clean normally stops a running integration stack (best-effort); omit clean to keep it
# (see Essential Build Commands)
./mvnw clean verify

# Run the tests of one module
./mvnw clean verify -pl <module-path> -am

# Run integration tests (on a machine with 16 GB: with the memory limits of
# "One integration stack per machine" in the environment)
./mvnw clean verify -Pintegration-tests -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests -am

# Run micro-benchmarks
./mvnw clean verify -pl benchmarking/benchmark-core -Pbenchmark

# Run integration benchmarks
./mvnw clean verify -Pbenchmark -pl benchmarking/benchmark-integration-wrk
```

### Pre-Commit Validation

Run this sequence before every commit:

1. **Quality verification**:
   ```bash
   ./mvnw -Ppre-commit clean verify
   ```
   - Fix all errors and warnings
   - Address OpenRewrite markers (see section below)
   - This **auto-fixes**: it rewrites your files in place (`license:format`, `rewrite:run`).
     Review what it changed and commit it. A green run that produced no diff and a green run
     that repaired the tree look identical — always check `git status` afterwards.

2. **Final verification**:
   ```bash
   ./mvnw clean install
   ```
   - Must complete without errors or warnings
   - All tests must pass

3. **Integration tests**:
   ```bash
   ./mvnw clean verify -Pintegration-tests -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests -am
   ```

Tasks are complete ONLY after all three steps succeed.

### OpenRewrite Markers - Critical Understanding

Pre-commit builds run OpenRewrite recipes that add markers to flag violations.

**Marker pattern**: `/*~~(TODO: INFO needs LogRecord)~~>*/` or `/*~~(TODO: [message])~~>*/`

**What markers indicate**:
A marker usually flags a real defect (a few are demonstrated recipe mis-fires, described below):
- Placeholder/parameter count mismatches: `"value: %s"` with 0 parameters
- Wrong format specifiers: Using `%.2f`, `{:.2f}`, `{}`, `%d` instead of `%s`
- Missing LogRecord definitions for production INFO/WARN/ERROR logs
- Generic Exception usage instead of specific types
- RuntimeException catches that should be specific exceptions

#### Rewrite OUTPUT vs rewrite REQUEST-TO-ACT

A rewrite run produces two categorically different things, and conflating them is how markers end
up committed:

- A rewrite **output** is a transformation the recipe already applied — formatted whitespace,
  ordered imports, a removed unused import. It is finished work, and it is committed as-is.
- A rewrite **request-to-act** is an injected `/*~~(TODO: … Suppress: …)~~>*/` marker. The recipe
  could not fix the code itself, so it is asking a human to act. It is an open work item, never a
  result. Committing it verbatim ships the request instead of the response.

Acting on a request-to-act does not always mean changing the flagged code — sometimes the correct
answer is that the recipe is wrong, and the act is to record that fact in the sanctioned
suppression form (see below).

**Never commit code with markers present.**

#### Handling strategy

Production code violations:
- Fix the actual bug (add missing placeholders, change format to %s)
- Create LogRecord constant for INFO/WARN/ERROR messages
- Replace generic Exception with specific types (IOException, IllegalStateException, etc.)
- Never catch or throw RuntimeException - use specific exception types

Test code violations:
- For diagnostic/performance logging: Add suppression comment at class level:
  ```java
  // cui-rewrite:disable CuiLogRecordPatternRecipe
  // This is a test/utility class that outputs diagnostic information for analysis
  ```
- For exception handling: Replace RuntimeException with AssertionError in test failures
- For format bugs: Fix placeholder mismatches even in tests (change to %s)

#### `InvalidExceptionUsageRecipe`: narrow the catch, do not suppress

Suppression is **not** a valid strategy for an unsanctioned `InvalidExceptionUsageRecipe` finding.
The standing remedy is to narrow the caught exception type against the **throwers the callee
actually declares**. A broad catch is sanctioned only where there is no declared thrower that would
make the catch complete, and only in one of the forms below. A site in one of these forms carries the
`// cui-rewrite:disable InvalidExceptionUsageRecipe` directive together with a comment recording why
its broad catch is deliberate, and these are all the forms the tree holds:

- **An open set of SPI implementations that declare no `throws`.** `TokenBuilder`, where custom SPI
  claim mappers are translated into `TokenValidationException`, is the reference example.
  `TokenLifecycleManager` reads the `TokenStore` SPI before a fail-closed clear the same way: an
  unreadable store is treated as no newer grant, so the clear is attempted.
- **A callee whose own declared type is already the broad one**, so there is nothing narrower to
  name: `TokenValidator` closes its JWKS loaders through `AutoCloseable.close()`, which declares
  `Exception`.
- **A library that signals unreadable input with unchecked exceptions outside its contract.**
  `OAuthErrorReader`, which reads the JSON of the token endpoint for `TokenEndpointClient`, catches what
  DSL-JSON throws at its two JSON-reading sites and folds it into the `IOException` its callers already
  handle. Its third JSON read, `errorDescription`, is no such fold: it catches the one
  `ArrayIndexOutOfBoundsException` by name beside `IOException` and drops the optional description. `PemKeyPairLoader` catches what a key factory of a registered
  security provider throws for a block it cannot read, and refuses the block with its own exception.
- **A boundary that must not propagate an exception of an open unchecked set.**
  `TokenValidatorHealthCheck` catches `RuntimeException` and reports a liveness probe whose failure
  sources (CDI resolution, configuration access) are an open set of unchecked exceptions as a fixed
  status; an `Error` still propagates. `HttpJwksLoader` catches `Exception` around a background
  refresh cycle and logs it, because the `ScheduledExecutorService` cancels the refresh task on an
  uncaught exception; an `Error` is not caught there either. `CachingDiscoveryResolver` catches
  `RuntimeException` around its delegate's `DiscoveryResolver.resolve()`, which is public on a
  non-final class, so a subclass can throw any unchecked exception; each one is recorded as a failed
  refresh instead of escaping with no state written, and an `Error` still propagates. A refresh
  aborted by an interrupt is the one exception: it is not recorded as a failed refresh, it writes no
  state and keeps the interrupt flag.
  `CustomAccessLogFilter` catches `RuntimeException` around the writing of an access log entry: the request
  and response objects of the JAX-RS implementation declare no failure, and a log filter must never turn an
  answer into an error. The first failure is logged at WARN, and the response stays as it was.
  `ErrorTextSanitizer.renderCauseChain` catches `RuntimeException` around `getMessage()` and `getCause()`,
  which any `Throwable` may override: a placeholder is rendered, so a failing override does not hide the
  failure being reported.
- **Release steps that must all run.** `TokenValidator` catches `Throwable` around the `Runnable`
  release steps of `close()`, so every step runs after any failure, and rethrows the last failure
  unwrapped once they have run, with each earlier distinct failure attached as suppressed. An earlier
  failure that is the same instance as the propagated one is not attached to itself. One unit-test
  fixture follows the same rule: `RawHttpServer.closeRecordingFailure` catches
  `IOException | RuntimeException` around each `Closeable.close()` release step of the fixture's
  `close()`, so an unchecked failure of one close is recorded instead of skipping the next step.
- **A test that funnels an unanticipated failure into its own report**: the integration tests
  `RefreshProductionPathSpecIT` and `RefreshConcurrentRedemptionSpecIT`, whose engine failure mode is
  not known in advance, and one unit-test fixture, `CachingDiscoveryResolverSupport`, whose caller
  thread hands whatever `CachingDiscoveryResolver.resolve()` throws back to the test as its outcome.

A callee that declares no `throws` but documents the unchecked failure it raises is **not** such a
boundary — narrow to the documented type. `TokenValidatorProducer.destroy()` is the worked instance:
`TokenValidator.close()` declares nothing, its executor shutdowns document a `SecurityException`,
and the producer catches exactly that. Everywhere else, narrow.

Two practical notes from the sites already narrowed:

- Narrow against the **declared** throwers, not against what a test double happens to throw. When a
  test double throws a type the API does not declare, the double is what is wrong.
- Where a `catch` was load-bearing for an invariant — completing a future, releasing a latch —
  make the `finally` block satisfy that invariant unconditionally **before** narrowing the catch.
  Narrowing first opens a window in which an unnamed throwable escapes with the invariant broken.

#### `CuiLogRecordPatternRecipe`: demonstrated false positives are suppressible in production code

The class-level suppression form above is sanctioned in **production** code too, not only in test
and utility classes — but only for a *demonstrated* recipe mis-fire on a call that is already
correct, and only when the suppression is accompanied by a comment recording the specific mis-fire.
The demonstration is required: this sanction is for proven false positives, never for silencing an
inconvenient finding.

**Known mis-fire.** The recipe can flag a correct `warn(Throwable, LogRecord, Object...)` call by
taking the leading `Throwable` for the format argument, although the `LogRecord` template's `%s`
placeholders match the arguments. That is the shape of a demonstrated mis-fire.

**Corollary: never contort a correct logging call to satisfy a buggy recipe.**

#### `CuiLoggerStandardsRecipe` rewriting `%n` to `%s` is semantic damage

`CuiLoggerStandardsRecipe` misreads the argument-less `%n` line-separator conversion as a value
placeholder and rewrites it to `%s`, adding a format placeholder with no matching argument and
corrupting the format string. This is semantic damage, not cosmetic churn.

The sanctioned remedy is a `// cui-rewrite:disable CuiLoggerStandardsRecipe` at the affected site
with a comment citing the upstream defect `cuioss/cui-open-rewrite#135` — the form both live sites
already use (`JfrVarianceAnalyzer.printSummary()` and `TokenValidatorMetricsTest`). A format string
carrying `%n` must **never** be "fixed" by accepting the rewrite.

#### What is known about suppression placement, and what is not

The **catch-position** placement — a `// cui-rewrite:disable InvalidExceptionUsageRecipe` line
comment on the line directly before the `catch` — has been observed to hold: a `-Ppre-commit` run
(`rewrite:run` with `InvalidExceptionUsageRecipe` active) against `TokenLifecycleManager`, after its
committed marker was replaced by that comment, re-injected no marker anywhere in the tree. Use that
adjacent placement for new sites. `TokenLifecycleManager`, `TokenValidatorHealthCheck` and both
`OAuthErrorReader` sites use it; the other catch-position instances (`TokenBuilder`,
`HttpJwksLoader` and both `TokenValidator` sites) place explanatory comment lines between the
directive and the `catch`, and whether the recipe honors that form is not recorded. Class-level and method-level suppression of
`InvalidExceptionUsageRecipe` were never tested, so they are **untested, not refuted**. Treat that
as a known gap for a future investigation, not as a finding. Two live markers already sit in those
untested positions, both in integration-test code: `RefreshProductionPathSpecIT` carries one at
class level (between the class Javadoc and the class declaration, covering the catch in
`drive(...)`), and `RefreshConcurrentRedemptionSpecIT` carries one at method level (before
`attemptRefresh(...)`). Their presence is not evidence that the recipe honours those placements.

Adjacent evidence exists but must not be over-read: this tree relies on **method-level**
suppression of a *different* recipe (`CuiLoggerStandardsRecipe`, at the two `%n` sites), and a
`rewrite:dryRun` against the clean tree confirmed those suppressions do take effect at that
placement. That result speaks to the **placement mechanism** only. It says nothing about whether
`InvalidExceptionUsageRecipe` honours the same placements.

#### `-Ppre-commit` auto-fixes

`-Ppre-commit` rewrites your files. That is intended: the quality gate auto-fixes, in every
language and every cuioss repo. Review what it changed and commit it.

The profile inherited from `cui-java-parent` binds two mutating executions —
`format-license-headers` (`license:format`, phase `process-sources`) and `rewrite` (`rewrite:run`,
no declared phase, so the descriptor default `process-test-classes`). Both run ahead of `verify`.
Strip a license header, run the gate, and it exits **zero** with the header silently restored and
`git status` clean.

Do not override these two executions to make the profile a non-mutating verify gate: the org-wide
decision is that the gate auto-fixes, and an override that matches the parent's execution ids stops
working without any signal when the parent renames one.

The local `pre-commit` profile holds only something unrelated to formatting: a parent-drift guard
(`dump-effective-pom-for-recipe-audit` + `assert-javautilapis-excluded`, both
`<inherited>false</inherited>`) asserting the parent has not silently re-activated
`org.openrewrite.java.migrate.util.JavaUtilAPIs`, whose transitive `UseMapOf` recipe emits
non-compiling output (see PR #577). Keep it.

The gate still fails on things it cannot fix — `check-javadocs-pre-commit` runs with
`failOnError=true`/`doclint=html`. It has no *formatting* assertion. Never
redeclare `activeRecipes` locally: the parent's recipe list is the single source of truth.

## Pre-1.0 Project Rules

This project is PRE-1.0 (see the root `pom.xml` for the current version). Therefore:
- **Never deprecate code** - Remove it directly if not needed
- **Never add transitional comments** like "TODO: Remove in v2.0"
- **Never enforce backward compatibility** - Make breaking changes freely
- **Never add @Deprecated annotations** - Delete unnecessary code immediately
- **Clean APIs aggressively** - Remove unused methods, classes, and patterns
- **Focus on final API design** - Design for post-1.0 stability

## Common Workflows

Multi-step workflows, described here as procedures. They are not slash commands.

### verifyCuiLoggingGuidelines
Comprehensive logging standards audit:
1. Apply the CUI logging standards: *Logging Standards* above, plus the `pm-dev-java-cui:cui-logging` skill where it is installed
2. Scan for logging violations in token-sheriff-validation module
3. Check LogRecord compliance
4. Validate documentation in `doc/LogMessages.adoc`
5. Run logging-related tests
6. Generate compliance report

### fixOpenRewriteMarkers <module-path>
Fix all OpenRewrite TODO markers in a module:
1. Locate all markers with grep
2. Analyze and fix each marker (production vs test code)
3. Remove markers after fixing
4. Verify fixes with pre-commit build
5. Final validation with full test suite

### verifyAndCommit <module-name>
Execute comprehensive quality verification and commit workflow for a specific module:
1. Quality verification build (pre-commit profile)
2. Final verification build (full integration)
3. Error resolution loop
4. Artifact cleanup verification
5. Git commit

## Skills

The project includes custom skills in `.claude/skills/`:

- `land-spec` - Implement one staged orchestrator spec in a single session and carry it to a merged pull request plus landing message; started by the user only (`/land-spec <spec> effort=<level>`)
- `release` - Cut a release: bump the version in `.github/project.yml`, merge the release PR, wait for the Release workflow, then reformat the generated release notes
- `run-benchmark-suite` - Run full benchmark suite with ablation sweep, connection sweep, JFR profiling, and doc updates
- `semantic-code-analysis` - Semantic analysis of production code for security issues, API design problems, dead code, unnecessary complexity, and semantic duplication

## Documentation Standards

- **Format**: AsciiDoc with `.adoc` extension
- **Key documents**:
  - `README.md` - Project overview
  - `doc/README.adoc` - Documentation hub
  - `doc/validation/requirements.adoc` - Functional requirements
  - `doc/validation/architecture.adoc` - Architecture reference
  - `doc/LogMessages.adoc` - Logging reference
- **Cross-references**: Use `xref:` syntax (not `<<>>`)
- **Blank lines**: Required before all lists
- **Header**: Include TOC and section numbering
- **Source highlighting**: Use `:source-highlighter: highlight.js`
- **Package and ArchUnit patterns**: Write them with literal periods, exactly as they appear in the
  test sources — a documented pattern must be copy-pasteable into an ArchUnit rule without editing.
  Never substitute the Unicode ellipsis character (U+2026) for the two-period ArchUnit wildcard, and
  never use it to elide a package prefix: it renders as one glyph where the rule needs two periods,
  so a reader who copies it gets a pattern that silently matches nothing. `DocumentedPackagePatternTest`
  enforces this and fails the build when the glyph reappears in a documented package pattern.

### Javadoc Standards
- Every public and protected class/interface must be documented
- Include clear purpose statement in class documentation
- Document all public methods with parameters, returns, and exceptions
- Include `@since` tag with version information
- Document thread-safety considerations
- Include usage examples for complex classes and methods
- Every package must have package-info.java
- Use `{@link}` for references to classes, methods, and fields

## CDI and Quarkus Standards

- Use constructor injection (mandatory over field injection)
- Single constructor rule: No `@Inject` needed for single constructors
- Use `final` fields for injected dependencies
- Use `@ApplicationScoped` for stateless services
- A bean an application may replace is a `@Reserve` bean with `@Priority(0)`
  (`jakarta.enterprise.inject.Reserve`, CDI 5.0), as `TokenSheriffBffProducer.pendingAuthorizationStore` is.
  `io.quarkus.arc.DefaultBean` is deprecated for removal; `TokenSheriffClientProducer` still uses it and is
  moved when it is next changed
- Use `@QuarkusTest` for CDI context testing
- Use `@QuarkusIntegrationTest` for packaged app testing
- HTTPS required for all integration tests

## General Process Rules

1. **Use `.plan/temp/` for ALL temporary files** - Covered by `Write(.plan/**)` permission (avoids permission prompts)
2. **Ask when the decision is the user's** - Ask when a requirement is ambiguous or the choice is the user's to make; make routine choices yourself and say which you made
3. **Research what you can't confirm** - When a choice depends on a library, standard or practice you can't confirm from this repository, look up current best practices (WebSearch, WebFetch, etc.)
4. **Don't invent practices** - If you cannot find an established best practice for a choice that matters, ask the user
5. **Do not proliferate documents** - Always use context-relevant documents, never create without user approval
6. **Never add dependencies without approval** - Always ask before adding any dependency

## Important Files

Key reference files for development:
- `doc/LogMessages.adoc` - Complete logging reference
- `doc/README.adoc` - Documentation hub
- `doc/validation/requirements.adoc` - Functional requirements
- `doc/validation/architecture.adoc` - Architecture reference
- `.editorconfig` - Code formatting configuration
- `lombok.config` - Lombok configuration
