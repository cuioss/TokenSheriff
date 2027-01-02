# PLAN-03: Benchmarks, coverage guards and the release path

epic: quality-report-2026-12
workstream: WS-05

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 32 deliverables in 8 parts, one part per topic. Each part names the findings of the quality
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

The load test counts failed requests as throughput, the benchmark reports and their history publish values nobody
checked, and the coverage guards, the repository documents and the release workflow have gaps. This plan closes the
findings of the benchmarking modules, the build guards and the release path.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 4: The load test fails on refused requests and publishes the right benchmark (BT-1,
  BT-2).** A WRK run in which requests are refused or time out must not produce a published result. Each benchmark in a
  result file is converted on its own, and the headline is the JWT validation benchmark or nothing. The JFR copy step
  and the helper scripts report their own failures. Scope: Closes BT-1, BT-2, BT-28 and BT-29 of the quality report of
  December 2026. It leaves the server metrics, the score, the trend and the history publication to other plans of this
  epic.
- **Part B, deliverables 5 to 8: The values in the benchmark report are the measured ones (BT-8 to BT-12, BT-18,
  BT-26).** Heap, cache hit rate, status, latency and trend in the published report follow from what was measured. A
  value that was not measured is absent or `null`, not zero, four cores or "healthy". The tests of these paths fail when
  the value is wrong. Scope: Closes BT-8, BT-9, BT-10, BT-11, BT-12, BT-18 and BT-26 of the quality report of December
  2026. It leaves the failed requests and the ablation file (BT-1, BT-2) and the history publication (BT-4, BT-17) to
  other plans of this epic.
- **Part C, deliverables 9 to 11: The benchmark job keeps the published history and holds fewer rights (BT-4, BT-17,
  BT-19).** A failed read of the published history stops the benchmark run instead of replacing the history. The build
  and benchmark steps run without the token of the release App. The trend badge says the same as the trend section of
  the report. Scope: Closes BT-4, BT-17 and BT-19 of the quality report of December 2026. BT-3 is fixed on main
  (`d88081ee`) and is not part of this part; of BT-4 only the rest is open. It does not change what the report measures
  (other plans of this epic).
- **Part D, deliverables 12 to 16: The benchmarks measure what their names say (BT-5 to BT-7, BT-13 to BT-16, BT-33,
  BT-34).** Each error benchmark runs the check it is named after and fails on an unexpected outcome. The JFR run
  reports the benchmarks it configures and keeps its log. The cache hit rate is a named, measured property of a
  benchmark, and the analysis documents do not claim causes their data do not show. Scope: Closes BT-5, BT-6, BT-7,
  BT-13, BT-14, BT-15, BT-16, BT-33 and BT-34 of the quality report of December 2026. It does not measure again on
  reference hardware; the analysis documents say what is not established.
- **Part E, deliverables 17 to 20: Unused parts, wrong Javadoc and broken commands of the benchmarking modules (BT-24,
  BT-27, BT-30, BT-31).** The benchmarking modules carry no dependency or code that nothing uses, their Javadoc names
  what exists, and each printed command runs. The benchmark skill keeps the results it measured. Scope: Closes BT-24,
  BT-27, BT-30 and BT-31 of the quality report of December 2026. It changes no measured value; the correctness findings
  of the benchmarking modules belong to other plans of this epic.
- **Part F, deliverables 21 to 25: Coverage gate guards, project rules, dead links, diagrams and fuzz tests (BT-21,
  DC-7, DV-32, DV-37, SX-8).** A new class cannot stay outside a per-class coverage gate without a decision, the project
  rules describe the tree, and the requirement links and diagrams are right. The input parsers have a test that feeds
  them generated broken input. Scope: Closes BT-21, DC-7 (with DV-17, merged into it), DV-32, DV-37 and SX-8 of the
  quality report of December 2026. Of BT-21 only the rest is open: entries that match no class are guarded since
  `0ce73653`. DC-8, DC-16 and DV-33 are fixed.
- **Part G, deliverables 26 to 29: The release and snapshot builds run less foreign code, test and publish only what is
  meant (SX-2).** The release and snapshot builds run no frontend tooling. Their inputs are pinned, the release tests
  what it publishes, and only the modules meant for users reach Maven Central. Scope: Closes SX-2, SX-9, BT-20, BT-23
  and BT-32 of the quality report of December 2026, as far as this repository can. Who can release, the BOM entry and
  the security policy belong to part H of this plan. What needs the shared workflows of `cuioss-organization` is not
  done here; it is listed in the inbox message.
- **Part H, deliverables 30 to 32: Who can release, what the BOM offers and how to report a vulnerability.** A release
  starts only from `main`, and the workflows hold no more rights and secrets than they use. The BOM and the POM
  descriptions say what the published artifacts are for, and the repository says how to report a vulnerability. Scope:
  Closes SX-7, SX-11, SX-13, SX-14, BT-22 and BT-25 of the quality report of December 2026, as far as this repository
  can. What the release build runs, tests and publishes belongs to part G of this plan; the benchmark job (BT-19) to
  part C of this plan. What needs the shared workflows of `cuioss-organization` or the repository settings is not done
  here; it is listed in the inbox message.

## Deliverables

1. **Count failed requests and fail the run** (BT-1, `code-review-benchmarking-build.adoc` § BT-1). `WrkBenchmarkConverter`
   reads `Requests/sec`, latency and percentiles, but not `Non-2xx or 3xx responses` or `Socket errors`. A run in which every
   request gets `401` is published with a higher throughput. Parse both lines, write the counts into the report, and fail the
   processing when the share of failed requests is above 0.1 % (the limit of the manual checklist). Before the measurement,
   send one real token to `/jwt/validate` and require a success.
   Done-when: tests with a result file that lists non-2xx responses, and one that lists socket errors, fail at `04ecda64` and
   pass after the change; a clean result file converts as before (holds at `04ecda64`); reading `jwt_benchmark.sh` shows the
   check of one token before `wrk` starts.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **One benchmark per metadata block, headline by exact name** (BT-2, `code-review-benchmarking-build.adoc` § BT-2). The
   four ablation runs write into one file. The converter takes the first name and throughput and the last percentiles, and
   the metadata parser keeps the last block only. Split a file at `=== BENCHMARK METADATA ===` in both places. Select the
   headline by the exact name `jwtValidation` and fail when it is missing or has no throughput line.
   Done-when: a test with a JWT file next to a file of four ablation blocks expects five benchmarks, each with its own
   percentiles, and the headline `jwtValidation`; it fails at `04ecda64`. A test without a usable JWT result expects a failure.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
   - Persona: implementer
3. **A JFR run without a recording fails** (BT-28, `code-review-benchmarking-build.adoc` § BT-28). The step `copy-jfr-output`
   in `benchmark-integration-wrk/pom.xml` ends with `2>/dev/null || echo "No JFR files found to copy"`. Let it fail when no
   recording exists and keep the error text of the copy.
   Done-when: the changed command, run against an empty directory, ends with a non-zero code and names the missing recording.
   - Skills: none
   - Persona: implementer
4. **Helper scripts** (BT-29, `code-review-benchmarking-build.adoc` § BT-29). `serve-reports.sh stop` kills every Python HTTP
   server of the user: remember the process id of the started server and stop only that one. `fetch_tokens.sh` skips tokens it
   cannot fetch: fail when the count differs from the requested count. `collect-docker-cpu-metrics.sh` writes invalid JSON and
   nothing calls it: remove it.
   Done-when: a read shows that `stop` acts on the recorded id only and that `fetch_tokens.sh` ends non-zero on a short count;
   the CPU script is gone and a search of the repository finds no reference to it.
   - Skills: none
   - Persona: implementer
5. **Server metrics and status** (BT-10, BT-11, BT-12, `code-review-benchmarking-build.adoc` § BT-10 to § BT-12).
   `BenchmarkMetricsTransformer` reports the first heap pool only; add up all heap series per point in time. It adds all success
   counters, so each cache hit counts twice; use `ACCESS_TOKEN_CREATED` plus errors as the total. It writes 0, or 4 cores, for a
   missing series and the absolute value for a single counter sample; leave the value out or write `null`.
   `GitHubPagesGenerator` always writes `healthy` and `success`; derive both from the data. Correct the example in
   `benchmark-metrics.adoc`.
   Done-when: a test on the stored fixture `jvm_memory_used.json` expects the sum of the three pools, a test with both counters
   rising together expects a hit rate of 100 %, a test without series expects no number, and a test without a data file expects
   a status other than `healthy`; each fails at `04ecda64`.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
6. **Trend from numbers, no points for a missing latency** (BT-8, BT-9, `code-review-benchmarking-build.adoc` § BT-8, § BT-9).
   `TrendDataProcessor` parses the display text and drops the unit: `750μs` is read as 750. Read `throughputOpsPerSec` and
   `latencyMs`, and use the text, with its unit, only when they are missing. Compute the trend from throughput and latency:
   report "down" when either is worse by more than the threshold of today. `resolveLatencyMs` returns 0 for no latency and the
   integration score adds 50 points; treat this as a failed run. Keep both score scales and say in `performance-scoring.adoc`
   that the grade does not show regressions.
   Done-when: tests with `us`, `s` and thousands, and a test with half the throughput and four times the latency that expects
   "down" with the measured change, fail at `04ecda64`; a test of a result without latency expects a failure and fails at
   `04ecda64`.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
7. **Trend page** (BT-18, `code-review-benchmarking-build.adoc` § BT-18). `data-loader.js` computes its own grade with other
   limits and ends the score axis at 100, while micro scores are not limited. Carry the recorded grade into the trend data and
   show it, and let the chart choose the upper end.
   Done-when: a test expects the grade of each history entry in the trend data (fails at `04ecda64`); a read of `data-loader.js`
   shows no grade limits and no fixed maximum for the score axis.
   - Skills: pm-dev-java:java-core, pm-dev-frontend:javascript
   - Persona: implementer
8. **Tests that can fail** (BT-26, `code-review-benchmarking-build.adoc` § BT-26). Give `parseRealWrkFormatVariations` exact
   values for `us`, `ms` and `s`. Test the Prometheus copy step through the public method with a stub, not by copying in the
   test. Remove the property `quarkus.metrics.url` from the test of missing metrics. Use a server that delays its answer for the
   two timeout tests. Add parameterised tests for percentile, median, mean and standard deviation.
   Done-when: a read shows the exact expected values, the delaying server and the direct statistics tests; each new test fails
   when the production value it names is changed, shown once per group in the pull request.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
9. **The deployment cannot delete or overtake the history** (BT-17, `code-review-benchmarking-build.adoc` § BT-17).
   `Fetch Previous History` has `continue-on-error: true`, and the deployment runs `rm -rf` on the target and copies the new
   files. A failed fetch therefore publishes a history of one run. The concurrency group contains the git reference, so a tag
   run and a main run can overlap. Let a failed fetch fail the job, use one fixed concurrency group, and retry the push on a
   refusal after taking the remote changes.
   Done-when: a read of the workflow shows no `continue-on-error` on the history fetch, a group without `github.ref`, and a push
   that is retried; the first run on main after the merge publishes more than one history entry.
   - Skills: none
   - Persona: implementer
10. **Split the job by rights** (BT-19, `code-review-benchmarking-build.adoc` § BT-19). The job has `contents: write` and creates
    the App token in its second step, before a Maven build, `npm install` and a container build. Use `contents: read`. Move the
    deployment into a second job that downloads the uploaded artifact, creates the token there, and limits it to writing contents
    of `cuioss.github.io`. Trigger on a push to `main` instead of a closed pull request (a fork run gets no secrets).
    Done-when: a read shows no App token and no write permission in the benchmark job, a `permission-contents` limit and one
    repository on the token of the deploy job, and the new trigger; the first run after the merge deploys.
    - Skills: none
    - Persona: security-expert
11. **Badge and report show one trend** (BT-4, `code-review-benchmarking-build.adoc` § BT-4). `hasHistoricalData` is fixed. The
    badge trend is still computed after the current run is archived, so it is compared partly with itself. Compute it from the
    same values as the report, before archiving, and remove the paragraph on the two results in `performance-scoring.adoc`.
    Name the changed rule in `workflow.adoc`.
    Done-when: a test with `benchmark.history.dir` set and earlier runs expects the badge and the trend section to report the
    same direction and change; it fails at `04ecda64`.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: implementer
12. **Error load** (BT-5, BT-33, BT-13, `code-review-benchmarking-build.adoc` § BT-5, § BT-33, § BT-13). The invalid signature is
    `invalidSignature123`, refused for its length before any RSA work; flip one bit of a real signature. `not.a.valid.jwt.token`
    has five parts and is refused as a JWE; use three parts whose payload is not JSON. `validateMixed` returns any validation
    failure, also for a valid token; compare with `getErrorType` and throw on a difference. Record the JFR success flag from the
    result. Correct the fast-fail conclusion in `Analysis-03.2026-Micro.adoc` and report the three error types separately.
    Done-when: tests expect, for each of the three tokens, the event type that its name states (signature failure, decoding
    failure), and a refused valid token makes `validateMixed` throw; they fail at `04ecda64`.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: implementer
13. **JFR runner names** (BT-14, `code-review-benchmarking-build.adoc` § BT-14). The runner configures `measureThroughput` and
    `measureAverageTime`; the benchmarks end in `WithJfr`, so the converter falls back to the best values, here an error
    benchmark. Configure the real names, fail when a configured benchmark is not in the results, and remove
    `MetricsComputer.computeMetrics`, which only tests call, with its text in `performance-scoring.adoc`.
    Done-when: a converter test with a configured name that no result has expects a failure (fails at `04ecda64`); a search finds
    no `computeMetrics`.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: implementer
14. **Log output and result files** (BT-15, BT-16, `code-review-benchmarking-build.adoc` § BT-15, § BT-16).
    `java.util.logging.config.file=benchmark-logging.properties` is read as a file path and no such file is there, so no handler
    is installed. Load the resource so that it is found, raise the `OFF` level of the benchmark package, and remove the note on a
    file handler. `LibraryMetricsExporter` writes to a fixed directory and its tests leave made-up timings in the real result
    file; give it an output directory (the `benchmark.results.dir` the runner already passes) and use a temporary one in tests.
    Done-when: a test expects the exporter to write below the given directory, and after the module tests no
    `target/benchmark-results/jwt-validation-metrics.json` exists (both fail at `04ecda64`); a run of the runner prints its INFO
    records.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
    - Persona: implementer
15. **Cache hit rate** (BT-7, `code-review-benchmarking-build.adoc` § BT-7). JMH rotates 600 tokens through a cache of 60; WRK
    rotates 100 through 20, and `thread.id` is not a field of the WRK script interface. Keep the two headline benchmarks, add one
    named hit-only and one miss-only JMH benchmark, write the hit rate into the report where it is known, and give each WRK
    thread its number from a counter in `setup()`. Say in the Javadoc and the WRK README what rate each run has.
    Done-when: the JMH results list the two named benchmarks; a read of the five Lua scripts shows the counter in `setup()`; the
    README names the cache size and the number of tokens.
    - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: implementer
16. **Analysis documents** (BT-6, BT-34, `code-review-benchmarking-build.adoc` § BT-6, § BT-34). Three documents name RSA
    verification as the root cause although they report a 100 % cache hit rate and 0.1 % RSA samples. Mark the cause as not
    established. Remove the section "Memory Leak Risk", which warns of a leak that a probe did not show.
    Done-when: a read of the three documents shows no claimed root cause and no memory leak section, and no dead link to it.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
17. **Unused parts and duplicated helpers** (BT-30, `code-review-benchmarking-build.adoc` § BT-30). Remove, after a search at the
    head: in `benchmark-core` the dependencies `cui-test-keycloak-integration`, `rest-assured`, `cui-test-generator`,
    `HdrHistogram` and `awaitility`; in `benchmarking-common` `commons-io` and `awaitility`; in the WRK module `commons-io`,
    `jmh-core` and `awaitility`; `deleteDirectoryRecursively`, the empty `BenchmarkConstants.Integration.Properties`,
    `renderBenchmarkResultsChart`, `renderTrendsTable`, four log records and `TestDataFactory` with its unused caller. Keep one
    copy of the two file name helpers and make a local run read back with the commit it was stored with.
    Done-when: a search finds none of the names; a test stores a local run and reads the same commit text back (fails at
    `04ecda64`); the three modules build and test.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-frontend:javascript
    - Persona: implementer
18. **Javadoc** (BT-31, `code-review-benchmarking-build.adoc` § BT-31). Remove the call to `toJmhOptions()` and the class
    `JfrSupport`, which do not exist; say where the history lies; give `percentile` one Javadoc block that states its formula and
    move the other to the standard deviation; document the maximum of an empty list as `Double.MIN_VALUE` means it, or return the
    lowest value; document the longest operation the recorder accepts.
    Done-when: a read of the five files shows the corrected text, and the Javadoc build of the module passes.
    - Skills: pm-dev-java:javadoc
    - Persona: documenter
19. **Commands and examples** (BT-27, `code-review-benchmarking-build.adoc` § BT-27). Correct the pattern `*Benchmark`, the
    runner example that lacks two required names, the system properties that nothing reads and the defaults that the code does
    not have, the unit `ms` that `parseTimeValue` cannot read, the "secure" client that does not exist, the dependency without a
    version, and the package of `JfrVarianceAnalyzer` in the log record and in `LogMessages.adoc`.
    Done-when: each corrected command is run once and named with its result in the pull request; a test prints the analyzer
    command with the class that exists (fails at `04ecda64`).
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:java-core
    - Persona: documenter
20. **Benchmark skill** (BT-24, `code-review-benchmarking-build.adoc` § BT-24). Workflow 3 of `run-benchmark-suite` starts with
    `clean`, which deletes the results of workflows 1 and 2 that workflow 4 reads. Copy the results out of `target` after each
    workflow, to a directory under `.plan/temp/`, and read them from there.
    Done-when: a read of the skill shows that no step reads from a directory that a later `clean` has deleted.
    - Skills: none
    - Persona: documenter
21. **Guard for new classes in the session and BFF gates** (BT-21, `code-review-benchmarking-build.adoc` § BT-21). The session,
    BFF and BFF deployment gates list classes by hand; a new class has no floor and the build stays green. Extend
    `CoverageIncludeTest`: every top-level production class with code in these three modules is listed in the gate or in an
    exemption list with a reason. Replace the five client class names in `AGENTS.md` by a pointer to the four lists.
    Done-when: the guard fails when a listed entry is removed from a gate without an exemption (at `04ecda64` the build stays
    green), and `AGENTS.md` names all four gates and no class list.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: module-tester
22. **Package files and the suppression section** (DV-32, `documentation-review.adoc` § DV-32). Thirteen production packages lack
    `package-info.java`: `dpop`, `exception`, `jwe` and `util` in the core, and `health`, `jwe`, `logging`, `metrics`,
    `observability`, `producer`, `runtime`, `servlet` and `validation` in the validation extension. Add the files with a short
    Javadoc and no annotation. In `AGENTS.md`, replace the list of suppression sites by the rule and one example.
    Done-when: a search finds no production package of the two modules without the file; a read of the section finds no list of
    classes of the two catch-position groups.
    - Skills: pm-dev-java:javadoc
    - Persona: documenter
23. **Dead requirement links** (DC-7, `documentation-review.adoc` § DC-7 and § DV-17). `[#VALIDATION-10.4]` renders as the anchor
    `VALIDATION-10` with a role. Declare the 49 dotted ids as `[[VALIDATION-N.M]]`, and let the guard of requirement ids refuse
    the short form for a dotted id. Point the four directory links to a README, and correct the two Javadoc links to `_jwksloader`.
    Done-when: a test that gives the guard a dotted id in the short form expects a refusal and fails at `04ecda64`; a rendered
    page has the anchor `VALIDATION-10.4` and no link to a directory or to `_jwksloader`.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: documenter
24. **Diagrams and image sizes** (DV-37, `documentation-review.adoc` § DV-37). Change `validateAccessToken(token)` to
    `createAccessToken` in the issuer diagram, add the session and BFF modules to the module diagram, and keep the size of the
    profiling image in one document that the others point to.
    Done-when: a read of the two SVG files and the three documents shows the label, the two modules and one size.
    - Skills: pm-documents:ref-documentation
    - Persona: documenter
25. **Fuzz tests** (SX-8, `security-review.adoc` § SX-8). VALIDATION-9.4 asks for fuzz testing and nothing does it. Add tests with
    a fixed seed and a small time budget that feed mutated input to the token parser, the DPoP proof check, the JWKS and
    discovery converters and the challenge parser, using the test libraries already present. Every input ends in a result or the
    documented exception. Name the tests in the test mapping.
    Done-when: the tests exist for the five targets, run in the module build, and print the seed on a failure; a finding they make
    is filed, not hidden.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java:java-security
    - Persona: security-expert
26. **No npm in the release and snapshot builds** (SX-2, `security-review.adoc` § SX-2). The validation deployment module runs
    `npm install` and linters during `compile`, and the end-to-end module runs `npm install` too, while the signing and publishing
    secrets are in the environment. Set `skip.installnodenpm` and `skip.npm` for the profiles `release` and `release-snapshot`;
    the normal build keeps enforcing the linters.
    Ask the operator: whether to set `npm-cache: false` in `.github/project.yml` too (default: leave the file alone).
    Done-when: an effective POM of both frontend modules with `-Prelease` and with `-Prelease-snapshot` shows both properties
    `true`, and without a profile it does not; at `04ecda64` no profile sets them.
    - Skills: none
    - Persona: security-expert
27. **Pinned build inputs** (BT-23, BT-32, `code-review-benchmarking-build.adoc` § BT-23, § BT-32). Use `npm ci` in both frontend
    POMs and add the end-to-end module to the Dependabot npm entry. Add `distributionSha256Sum` to the wrapper, pin the `wrk`
    package version in `Dockerfile.wrk`, and add its directory to the Dependabot docker entry.
    Done-when: a build with a `package-lock.json` that does not fit `package.json` fails (at `04ecda64` it goes on); a read shows
    the checksum, the pinned version and the two Dependabot directories.
    - Skills: pm-dev-oci:oci-standards, pm-dev-frontend:javascript
    - Persona: implementer
28. **The release tests what it publishes** (SX-9, `security-review.adoc` § SX-9). The release job skips the unit tests. Let the
    release build run them, with `-DskipITs`. Attestation and a push without force belong to the shared workflow.
    Ask the operator: whether to stop automatic publishing (`autoPublish` `false`), and whether to add a component list (SBOM)
    plugin, which is a new build dependency (default: neither).
    Done-when: the effective configuration of the release plugin no longer skips unit tests, and the pull request states where
    `-DskipTests` came from, from the log of release 0.9.10; if the shared workflow sets it, this item is reported as not
    fixable here.
    - Skills: none
    - Persona: implementer
29. **Only the user modules are published** (BT-20, `code-review-benchmarking-build.adoc` § BT-20). `maven.deploy.skip` has no
    effect with the Central publishing plugin. List the end-to-end module, the integration-test application, `benchmark-core` and
    `benchmark-integration-wrk` in `excludeArtifacts`, and mind the note on Maven 3.10 in `.github/dependabot.yml`.
    Ask the operator: whether these four are the whole list (default: yes).
    Done-when: a release-profile build of the publishing bundle, without upload, lists none of the four modules (at `04ecda64`
    they are in it).
    - Skills: none
    - Persona: implementer
30. **Who can release, with which rights** (SX-7, SX-13, BT-25, `security-review.adoc` § SX-7, § SX-13,
    `code-review-benchmarking-build.adoc` § BT-25). Add `branches: [main]` to the pull request trigger of `release.yml` and require
    `refs/heads/main` for a start by hand. Pass the publishing and signing secrets of `maven.yml` only for the default branch.
    Lower `contents: write` of the auto-merge only if the pinned shared workflow does not need it. In the release skill, write
    the three version values to a file under `.plan/temp/` and read them in each later step.
    Ask the operator: to put the publishing secrets into a protected environment with approval and to require a review on `main`
    (repository settings); whether to stop handing the App secrets to the integration and end-to-end workflows.
    Done-when: a read shows both branch conditions; the build of the pull request shows the required checks green without the
    publishing secrets, and a Dependabot pull request still merges by itself; the skill uses no variable set in an earlier step.
    - Skills: none
    - Persona: security-expert
31. **What the BOM and the descriptions offer** (SX-11, BT-22, `security-review.adoc` § SX-11,
    `code-review-benchmarking-build.adoc` § BT-22). `benchmarking-common` stands in the BOM and has a public client that trusts
    every certificate; take it out of the BOM. Describe in the two client extension POMs what the modules do instead of
    "empty skeleton (Plan 05)".
    Ask the operator: remove the BOM entry (default), let the client trust a given certificate (a public API change), or stop
    publishing the module; and whether API Sheriff manages the module through the BOM.
    Done-when: `bom/pom.xml` does not manage `benchmarking-common`, the build passes, and a search finds no "empty skeleton"; at
    `04ecda64` both are there.
    - Skills: none
    - Persona: implementer
32. **Security policy** (SX-14, `security-review.adoc` § SX-14). Add `SECURITY.md` with the private way to report, the supported
    versions and links to the threat models, and link it from `README.md`.
    Ask the operator: which versions get security fixes (no default).
    Done-when: the file exists with the three items and `README.md` links it; at `04ecda64` there is no such file.
    - Skills: pm-documents:ref-documentation
    - Persona: documenter

Done-when for part A (deliverables 1 to 4): the Maven build of `benchmarking-common` and `benchmark-integration-wrk`
with their dependencies passes; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved; the finding ids are named in the pull request.

Done-when for part B (deliverables 5 to 8): the Maven build of `benchmarking-common` and `benchmark-integration-wrk`
with their dependencies passes; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved; the finding ids are named in the pull request.

Done-when for part C (deliverables 9 to 11): the Maven build of `benchmarking-common` and its dependents passes; the
open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is
answered and resolved; the finding ids are named in the pull request.

Done-when for part D (deliverables 12 to 16): the Maven build of the three benchmarking modules with their dependencies
passes; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review
comment is answered and resolved; the finding ids are named in the pull request.

Done-when for part E (deliverables 17 to 20): the Maven build of the three benchmarking modules with their dependencies
passes; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review
comment is answered and resolved; the finding ids are named in the pull request.

Done-when for part F (deliverables 21 to 25): the Maven build of `token-sheriff-validation`, `token-sheriff-client`,
`token-sheriff-session`, the BFF and validation extensions passes; the open new-code Sonar findings are read at the head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the pull request.

Done-when for part G (deliverables 26 to 29): the Maven build of the changed modules and their dependents passes, the
integration tests pass in CI; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never
`0`); every review comment is answered and resolved; the finding ids are named in the pull request, with what is left
for the shared workflows.

Done-when for part H (deliverables 30 to 32): the Maven build of the changed modules and their dependents passes, the
integration tests pass in CI; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never
`0`); every review comment is answered and resolved; the finding ids are named in the pull request, with what is left
for the shared workflows and the settings.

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
- A security-expert review of the changed lines runs before the merge.
- A finding of this plan that turns out fixed or wrong at the start is dropped and named in the inbox message.
- Size: the pull request changes at most 100 files, the review limit of CodeRabbit. Count the changed files against
  `main` before each push. When the next deliverable would pass the limit, stop at a deliverable boundary, land what is
  complete, and name every deliverable left out in the pull request and in the inbox message; the orchestrator stages
  them as a follow-up plan. Do not cut a deliverable short to save files.
- Work the parts in the order of the deliverables and commit per part, so that a part left out for the size limit takes
  no other part with it.
- Parts A, B, D and E: The benchmarking modules set `sonar.skip`; their tests and the review are the checks.
- Parts B and E: History files already published must still be read.
- Part C: Never start the benchmark workflow by hand on a branch: it deploys to the public web site.
- Part C: Never change `release.current-version` or `release.next-version` in `.github/project.yml`. The shared
  workflows live in `cuioss-organization` and are not changed from here.
- Part D: The names `measureThroughput` and `measureAverageTime` stay, so the published history stays comparable. Say in
  the pull request which published numbers move because the error tokens changed.
- Part F: Requirement ids do not change; only the way their anchors are declared does.
- Part F: A defect that a fuzz test finds in a validator is not fixed silently here: report it, and if it is fixed in
  this part, a security-expert review of the changed lines runs before the merge.
- Parts G and H: Never change `release.current-version` or `release.next-version` in `.github/project.yml`. Better not
  touch the file at all: a merge that changes it starts the release workflow.
- Part G: The shared workflows live in `cuioss-organization` and are not changed from here.
- Parts G and H: No release, publish or upload is run to prove a deliverable. A security-expert review runs before the
  merge.
- Part H: The shared workflows live in `cuioss-organization` and are not changed from here. Repository settings are the
  operator's.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main`.
- Refuted, deliverable 10, mostly done by #1085 (`d88fdc63`): the benchmark job has `contents: read` and no App token;
  a separate job `deploy` takes the artifact and creates a token that may only write the contents of
  `cuioss.github.io`. Left of deliverable 10: the trigger is still a closed pull request (`benchmark.yml` lines 4 to
  6), not a push to `main`, and its Done-when.
- Deliverable 9 is not done: `continue-on-error` (`benchmark.yml` line 74), `github.ref` in the concurrency group
  (line 17) and the single `git push` (line 201) remain. #1085 added a guard against older results for a re-run only,
  and the push now sits in the job `deploy`.
- Refuted, deliverable 23: `doc/validation/requirements.adoc` has 51 dotted ids in the short form, not 49; #1073 added
  VALIDATION-8.8 and 8.9. Declare all dotted ids that exist when the work starts. The directory links are five, not
  four (client README lines 269 and 270, client doc README line 13, session doc README line 13, README of the Quarkus
  parent line 318).
- Refuted, deliverable 30: `maven.yml` passes five secrets (lines 23 to 28), not six, for every trigger. Six is the
  number `release.yml` passes (lines 21 to 26).
- Deliverable 17: `HistoricalDataManager` (lines 75 to 77) cuts `local-run` to `local-ru`, and the dash then makes the
  commit read back as `ru`.
- Deliverable 6: `ReportDataGenerator` (lines 157 and 158) says that the trend analysis reads the archived numbers;
  `TrendDataProcessor` (lines 265 to 271) does not.
- Deliverables 21, 23 and 25 add or change tests in `token-sheriff-validation`, which is Java 21 again (#1083): no
  unnamed variable `_`, no newer API there.
- Part F: the note about PLAN-22 of `client-framework-aspects` is history; the `typ` check landed with #1069 and its
  follow-ups up to #1087.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.
- Handed over at the same closing, with part H: Dependabot alert 146 (GHSA-j78m-9g88-c867, high): `jjwt-impl` up to
  0.13.0 can be made to exhaust the memory with a compressed JWE. No fixed version existed on 2026-12-27. The library
  is used in tests and in the benchmarks only, on signed tokens they create themselves, but `bom/pom.xml` manages its
  version (`version.jjwt`). If a fixed version exists when this plan starts, raise it. Taking `jjwt` out of the BOM
  changes what a consumer gets: the operator decides (`open-decisions.md`).

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done; `benchmarking/` is unchanged.
- Refuted, deliverable 23: `doc/validation/requirements.adoc` now has 55 dotted ids, not 51 (VALIDATION-11.3 to 11.6 were
  added). Declare every dotted id that exists when the work starts. The directory links moved: client README lines 274
  and 275, README of the Quarkus parent line 396.
- Deliverable 22: the suppression section of `AGENTS.md` grew (the catch of `CustomAccessLogFilter`, line 379); the two
  lists of catch positions are at lines 441 to 444.
- Deliverable 25: `DpopProofValidator` and `JsonShapeScan` are new or changed fuzz targets. `ProviderAnswerNestingTest`
  already compares the scan with the parser over 402 233 enumerated texts; that is not a fuzz test.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.

- #1099 (`be7395f5`, 2026-12-29) rewrote `AGENTS.md`, `CLAUDE.md` and the skills under `.claude/`; every line number cited for
  them has moved. Partly done, deliverables on `AGENTS.md`: it no longer names the five refresh-path classes, only that they
  have a stricter gate, and the suppression sites are in `doc/developer/openrewrite-markers.adoc`. Left: the other gates, and
  the rule with one example in place of the list, now in that document. Read the release and benchmark skills again first.

Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- Deliverables on `AGENTS.md`: read the note on #1099 above; the gates are named at lines 122 to 126, the suppression forms at
  lines 64 to 110 of `doc/developer/openrewrite-markers.adoc`, which grew again with #1107.
- Deliverable 23: 56 anchors of the form `[#VALIDATION-N.M]` now; 10.6 is new.
- The Dependabot `docker` entry (`.github/dependabot.yml` line 36) names a directory without a Dockerfile, so its run is red and
  three base images pinned by digest get no updates. The deliverable that adds the directory of `Dockerfile.wrk` also corrects
  this one: the two others are in `src/main/docker` of the integration-test module. Check in the run that Dependabot reads the
  names `Dockerfile.native.distroless`, `Dockerfile.native.jfr` and `Dockerfile.wrk`; if not, say so and rename or record it.
- #1106 changed `package.json` and the lock file of the deployment module, and the images of the compose files (by digest).
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

Read again at `8696934d` (2026-12-31), after #1113 (PLAN-12) and #1114, #1115 (PLAN-04) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- Deliverables 26 and 27: the deployment module of the validation extension already runs `npm ci`
  (`token-sheriff-validation-quarkus-deployment/pom.xml` line 140, the execution id is still `npm-install`). Only the
  end-to-end module (`e-2-e-playwright/pom.xml` line 74) still runs `npm install`.
- Deliverables on `AGENTS.md`: the file has 168 lines now; the gates are named at lines 130 to 134.
- Deliverable 23: 57 anchors of the form `[#VALIDATION-N.M]` now; VALIDATION-8.10 is new.

Read again at `947c391b` (2027-01-02), after #1121 (PLAN-09) and #1122 (PLAN-06) landed. Only the claims that cite a changed
file were read. Where a note below differs from one above, the note below counts.

- No deliverable is done or made wrong.
- Deliverable 21: the client gate has 19 entries now (`token-sheriff-client/pom.xml` lines 389 to 395), and its guard takes a class
  out only through a map with a reason, and refuses a stale entry (`RefreshPathCoverageGuardTest` lines 89 to 97 and 184 to 198). Use
  that form for the session and BFF gates. `AGENTS.md` (lines 138 to 141) points to that list since
  #1123 (`81c47275`); the other three gates are still not named there.
- Deliverable 22: #1122 added a suppression site (`JwkKeyHandler.generatePublicKey`) to `openrewrite-markers.adoc` (lines 88 and 89).
- Deliverable 25: new readers of untrusted input since #1122 are fuzz targets too: `JsonStructureBounds`, `StrictBase64Url`,
  `JsonValueReader` and the converters for `use`, `key_ops` and private members. `DpopProofValidator` changed.
- Deliverable 15: a cache hit looks up the signing key since #1122. Older numbers of the hit path do not compare.
- `AGENTS.md` names the cause of the dead host ports and the remedy since #1123; nothing is left to do for it here.

Read again at `16778015` (2027-01-02), after #1125, #1126 and #1120 (PLAN-15) landed. Only the claims that cite a changed file
were read; all of them hold.

- #1126 raised the organisation's workflows to 0.54.2: one line in each of seven workflow files, no line number moved.
- #1125 raised the overrides for `glob` and `minimatch` in the deployment module of the validation extension; alert 151 is closed.

## Claim Labels

- OBSERVED: the converter matches `Requests/sec`, latency and percentiles only; no pattern for failure lines — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/converter/WrkBenchmarkConverter.java`
  § `parseWrkFile` (lines 111-158)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WrkBenchmarkConverter.java lines 48-52 hold only Requests/sec, latency and percentile patterns; parseWrkFile (111-158) reads no Non-2xx or Socket errors line
- OBSERVED: one benchmark per file; a file without throughput is logged and skipped — read at the same file
  § `convertDirectory`, `parseWrkFile` (lines 65-89, 116-120)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WrkBenchmarkConverter.java: convertDirectory adds one benchmark per .txt file (74-77); parseWrkFile logs and returns null without Requests/sec (116-120)
- OBSERVED: `parseSingleBenchmarkMetadata` puts one entry per file — read at
  `benchmarking/benchmark-integration-wrk/src/main/java/de/cuioss/sheriff/token/wrk/benchmark/WrkResultPostProcessor.java`
  § `parseSingleBenchmarkMetadata` (lines 282-321)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WrkResultPostProcessor.java 282-321: the loop overwrites name and times, and one put follows it (315-316)
- OBSERVED: the four ablation executions write `wrk-ablation-results.txt` — read at
  `benchmarking/benchmark-integration-wrk/pom.xml` § ablation execution (lines 216-247)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmarking/benchmark-integration-wrk/pom.xml:218-230: one execution runs ablation_benchmark_dispatcher.sh into wrk-ablation-results.txt; the dispatcher loops over four scripts (line 17)
- OBSERVED: the copy step swallows its error — read at `benchmarking/benchmark-integration-wrk/pom.xml`
  § `copy-jfr-output` (lines 607-622)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmarking/benchmark-integration-wrk/pom.xml:619: copy-jfr-output (608-622) ends the cp with 2>/dev/null and an echo fallback
- OBSERVED: `jwt_benchmark.sh` checks only that `TOKEN_DATA` is not empty — read at
  `benchmarking/benchmark-integration-wrk/src/main/resources/wrk-scripts/jwt_benchmark.sh` (lines 55-64)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: jwt_benchmark.sh 55-60 tests only that TOKEN_DATA is non-empty, then starts wrk (71-78)
- OBSERVED: the health check asks liveness, Prometheus and Keycloak, and validates no token — read at
  `benchmarking/benchmark-integration-wrk/src/main/resources/wrk-scripts/pre-benchmark-health-check.sh`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: pre-benchmark-health-check.sh 22-43 curls /q/health/live, Prometheus and Keycloak; no token is sent
- OBSERVED: the stop action kills every `python.*http.server` process — read at `benchmarking/scripts/serve-reports.sh`
  (lines 16-44)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: serve-reports.sh 20 greps every python.*http.server or SimpleHTTPServer process and lines 28-40 kill each
- HYPOTHESIS: the headline depends on the order of `Files.list` and can be `mockJwtValidation` — confirm/refute at
  `WrkBenchmarkConverter.java` § `createOverview` (lines 203-239) (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WrkBenchmarkConverter.java 69 uses unordered Files.list; 205-208 takes the first name with jwt or Validation; the ablation file starts with mockJwtValidation
- HYPOTHESIS: the values of the report probes (48.0K ops/s with all requests refused; headline 20.0K ops/s) — the probes
  were not rerun; confirm by the new tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The 48.0K and 20.0K probe values need a run; reading only shows the paths (WrkBenchmarkConverter.java 116-156 and 203-239)
- Verify-first clause (part A): before the limit of deliverable 1 is fixed, read one real result file of a CI run for the share of
  failed requests of a healthy run.
- OBSERVED: heap takes the first matching series — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/metrics/BenchmarkMetricsTransformer.java`
  § `findHeapMemory` (lines 272-280)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BenchmarkMetricsTransformer.java 272-280: findHeapMemory takes findFirst of the series with area heap; the fixture jvm_memory_used.json has three
- OBSERVED: the total is the sum of all success series plus errors — read at the same file § cache statistics (lines 205-229)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BenchmarkMetricsTransformer.java 209-224: total is the delta sum of all success series plus all error series
- OBSERVED: missing CPU, heap, GC and threads become 0, cores default to 4 — read at the same file (lines 83-108, 147-194)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BenchmarkMetricsTransformer.java 87 defaults cores to 4; 103-106, 148-150, 163 and 184-193 write 0 for missing CPU, heap, GC and threads
- OBSERVED: status is always `success` and `healthy` — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/GitHubPagesGenerator.java`
  § `createLatestEndpoint`, `createStatusEndpoint` (lines 122-210)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: GitHubPagesGenerator.java 128 always puts STATUS_SUCCESS and line 191 always STATUS_HEALTHY
- OBSERVED: trend points are parsed from display strings — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/TrendDataProcessor.java`
  § `extractDataPoint`, `parseMetricValue` (lines 256-317)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TrendDataProcessor.java 265-271 read overview throughput and latency strings through parseMetricValue (289-317), which drops the unit
- OBSERVED: a missing latency is 0 — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/converter/WrkBenchmarkConverter.java`
  § `resolveLatencyMs` (lines 249-258)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WrkBenchmarkConverter.java 249-258: resolveLatencyMs returns 0 without P50 and average
- OBSERVED: integration score is `min(50, throughput/200) + max(0, 50 - latency/2)` — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/MetricsComputer.java` (lines 173-177)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: MetricsComputer.java 173-177: throughput/200 capped at 50 plus max(0, 50 - latency/2), both cut to int
- OBSERVED: the tooltip limits are 95 and 85 downwards and the score axis ends at 100 — read at
  `benchmarking/benchmarking-common/src/main/resources/templates/data-loader.js` (lines 511-533)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: data-loader.js 526-533 grades at 95, 85, 75, 65, 55 (tooltip line 461); y-score axis has max 100 (line 516)
- HYPOTHESIS: the probe values of the report (99 to 96 for a much slower run, 5 MB of 86 MB heap) — not rerun; confirm by the
  new tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The 99 to 96 and 5 MB of 86 MB probes need a run; reading shows only the code paths (MetricsComputer 173-177, Transformer 272-280)
- Verify-first clause (part B): before deliverable 6, list every reader of the score and the trend (badges, pages, API files), so that
  none keeps the old rule.
- OBSERVED: the history fetch has `continue-on-error: true` — read at `.github/workflows/benchmark.yml`
  § `Fetch Previous History` (lines 73-82)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark.yml 64-74: Fetch Previous History still has continue-on-error true (line 74); it now also sets persist-credentials false
- OBSERVED: the deployment removes the target directory, copies, commits and pushes once — read at the same file
  § `Deploy to cuioss.github.io` (lines 138-149)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark.yml 175-201, now in job deploy: rm -rf, cp, one commit, one git push; new skip only when a re-run finds newer results (184-191)
- OBSERVED: the concurrency group is `${{ github.workflow }}-${{ github.ref }}` — read at the same file (lines 16-18)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark.yml 16-18: group is workflow plus github.ref, cancel-in-progress false
- OBSERVED: `contents: write` and the App token in the second step, without `permission-*` inputs — read at the same file
  (lines 28-45)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 10). Read: benchmark.yml 28-30: benchmark job has contents read and no App token; the token is in job deploy (157-165) with permission-contents write, one repository
- OBSERVED: the assemble step passes `--history-dir` (the fix of BT-3) — read at the same file (lines 113-121)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark.yml 105-113: the assemble step passes --history-dir (line 110)
- OBSERVED: the badge trend is computed after `archiveCurrentRun` — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/ReportDataGenerator.java`
  § `generateDataFiles` region (lines 102-122)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ReportDataGenerator.java 107 archives the current run; 115-122 then loads history and computes the badge trend
- OBSERVED: `hasHistoricalData` uses `resolveHistoryDir` — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/HistoricalDataManager.java`
  (lines 122-152)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HistoricalDataManager.java 122-136: hasHistoricalData uses resolveHistoryDir (146-152), which honours benchmark.history.dir
- HYPOTHESIS: an older run can finish last and replace a newer result, or its push is refused — confirm at
  `.github/workflows/benchmark.yml` with the run history (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark.yml: tag and merge runs get different groups (17) and the newer-results guard applies only to attempt > 1 (185); run history not read
- HYPOTHESIS: the sparse checkout of a history path that does not exist yet succeeds, so a failed step means a failed read —
  confirm at `actions/checkout` behaviour before the flag is removed (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Depends on actions/checkout behaviour for a missing sparse path; benchmark.yml 64-74 cannot settle it
- Verify-first clause (part C): before deliverable 10, check which secrets and which token each step of the job needs; the history fetch
  reads a public repository and should need none.
- OBSERVED: malformed text `not.a.valid.jwt.token`, signature suffix `.invalidSignature123`, `validateMixed` returns any
  `TokenValidationException` — read at
  `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/delegates/ErrorLoadDelegate.java`
  (lines 58, 165-178, 268-277)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ErrorLoadDelegate.java 58 not.a.valid.jwt.token, 274 .invalidSignature123, 165-178 returns any TokenValidationException
- OBSERVED: the JFR success flag comes from the expected token type — read at
  `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/jfr/benchmarks/MixedJfrBenchmark.java`
  (lines 64-109)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: MixedJfrBenchmark.java 70 and 95 derive isValid from the selected token; 81 and 106 pass it to withSuccess
- OBSERVED: configured names lack `WithJfr`; logging file given as a relative path — read at
  `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/JfrBenchmarkRunner.java`
  (lines 60-61, 92-93) and `benchmarking/benchmark-core/pom.xml` (line 237)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JfrBenchmarkRunner.java:60-61 names lack WithJfr, the methods carry it (CoreJfrBenchmark.java:62,75); JfrBenchmarkRunner.java:92 and benchmark-core/pom.xml:237 pass a bare logging file name
- OBSERVED: the benchmark package logger is `OFF` — read at
  `benchmarking/benchmarking-common/src/main/resources/benchmark-logging.properties` (line 29)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmark-logging.properties 29: de.cuioss.sheriff.token.validation.benchmark.level=OFF
- OBSERVED: fixed output directory `target/benchmark-results` — read at
  `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/LibraryMetricsExporter.java`
  (lines 45-46)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: LibraryMetricsExporter.java 45 DEFAULT_OUTPUT_DIR target/benchmark-results, used by getInstance (68)
- OBSERVED: cache size 60 in JMH and 20 in the load test — read at
  `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/base/AbstractBenchmark.java`
  (line 62) and
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties` (line 181)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AbstractBenchmark.java:62 sets cacheSize(60); token-sheriff-quarkus-integration-tests application.properties:202 sets access-token max-size=20
- OBSERVED: the RSA root cause is claimed — read at `benchmarking/doc/Analysis-03.2026-Integration.adoc` (lines 335, 355)
  and `benchmarking/doc/Analysis-03.2026-Latency-Decomposition.adoc` (line 139)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Analysis-03.2026-Integration.adoc 333-335 and 355, Latency-Decomposition.adoc 139 name CPU saturation from RSA as the cause
- HYPOTHESIS: `thread.id` is the text "id" in WRK, so all threads start at one token — confirm at a WRK run that prints the
  value (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: jwt_benchmark.lua 53 and 60 set and read thread.id; what wrk returns for it needs a run or the wrk source
- HYPOTHESIS: the probe numbers of the report (8.4 % hit rate, 69 against 237 microseconds, stable heap) — not rerun
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The 8.4 percent, 69 against 237 microseconds and heap probes need a benchmark run
- Verify-first clause (part D): before deliverable 12, run each of the three error tokens through the benchmark validator once and record
  the event type it raises today.
- OBSERVED: `benchmark-core` sources import none of the five libraries of deliverable 17 — searched at
  `benchmarking/benchmark-core/src` (the import lines)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Search of benchmark-core/src finds no restassured, awaitility, HdrHistogram, keycloak or de.cuioss.test reference
- OBSERVED: the WRK module imports no `commons-io`, `jmh` or `awaitility` type — searched at
  `benchmarking/benchmark-integration-wrk/src` (the import lines)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmarking/benchmark-integration-wrk/pom.xml:76-105 declares commons-io, jmh-core and awaitility; a search of the module's src finds no import or reference of any of them
- OBSERVED: `deleteDirectoryRecursively` is private with no caller — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/output/OutputDirectoryStructure.java` (line 139)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: OutputDirectoryStructure.java 139 private deleteDirectoryRecursively; the name occurs nowhere else under benchmarking
- OBSERVED: the four log records are declared and documented but not imported anywhere — searched at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/util/BenchmarkingLogMessages.java`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BenchmarkingLogMessages.java:54,61,429,590 declare the four records; by name they occur only there and in benchmarking-common/doc/LogMessages.adoc
- OBSERVED: two Javadoc blocks in a row and `Double.MIN_VALUE` for an empty list — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/StatisticsCalculator.java`
  (lines 87-101, 172-191)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StatisticsCalculator.java 172-190 has two Javadoc blocks before percentile; findMax returns Double.MIN_VALUE when empty (100)
- OBSERVED: `JfrSupport` is linked and used in the package text — read at
  `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/jfr/package-info.java` (lines 25, 38)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: benchmarking-common/src/main/java/de/cuioss/benchmarking/common/jfr/package-info.java:25,38 still links and calls JfrSupport; no such class is in benchmarking
- OBSERVED: the analyzer command names a package that has no such class — read at `BenchmarkingLogMessages.java` (line 270)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BenchmarkingLogMessages.java 270 names validation.benchmark.jfr.JfrVarianceAnalyzer; the class is in de.cuioss.benchmarking.common.jfr
- OBSERVED: workflow 3 of the skill runs `clean verify -Pbenchmark-jfr` and workflow 4 reads `target/benchmark-results` — read at
  `.claude/skills/run-benchmark-suite/SKILL.md` (lines 27-98)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: run-benchmark-suite SKILL.md 73 runs clean verify -Pbenchmark-jfr; line 98 reads target/benchmark-results
- HYPOTHESIS: each dependency of deliverable 17 is unused at run time too — confirm/refute by the build and one benchmark smoke
  run (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs build and smoke run; by search, benchmark-core uses only InMemoryKeyMaterialHandler of the generators jar, which imports no cui-test-generator
- HYPOTHESIS: no other repository uses a member or a transitive dependency removed here — ask before removing (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: bom/pom.xml:73-77 offers benchmarking-common to consumers; whether another repository uses a removed member cannot be read here, only benchmarking modules and the BOM declare it
- Verify-first clause (part E): run the searches of deliverable 17 again after the earlier plans of this epic have merged.
- OBSERVED: the guard checks that each include matches a class, not that each class is included — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/CoverageIncludeTest.java`
  § `shouldFindAClassForEveryInclude` (lines 56-75)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CoverageIncludeTest.java 56-75 collects only includes that match no class; no check that a class is listed
- OBSERVED: the client has its own guard in both directions — read at
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/RefreshPathCoverageGuardTest.java`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshPathCoverageGuardTest.java:135-163 rejects inert entries, 165-182 missing siblings, 184-198 stale exemptions
- OBSERVED: `AGENTS.md` names five client classes and no other gate — read at `AGENTS.md` (line 200)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: AGENTS.md:133-134 names no client class, only 'the five refresh-path classes' and their stricter gate; lines 130-133 also name the SonarCloud and -Pcoverage gates; no session or BFF gate
- OBSERVED: the thirteen packages of deliverable 22 have no `package-info.java` — searched at the two `src/main/java` trees
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Source trees hold 13 packages without package-info.java: core dpop, exception, jwe, util; extension health, jwe, logging, metrics, observability, producer, runtime, servlet, validation
- OBSERVED: the suppression section lists sites in two groups — read at `AGENTS.md` (lines 409-416)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: The sites are in doc/developer/openrewrite-markers.adoc:64-120, not in AGENTS.md; see the notes
- OBSERVED: 49 anchors of the form `[#VALIDATION-N.M]` — counted at `doc/validation/requirements.adoc`
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: doc/validation/requirements.adoc has 57 anchors of the form VALIDATION-N.M, not 49; see the notes
- OBSERVED: the guard accepts `[#ID` and `[[ID` — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java` § `anchorOf`
  (lines 408-411)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RequirementIdSources.java 408-411: anchorOf accepts [#ID and the double-bracket form
- OBSERVED: the diagram label reads `validateAccessToken(token)` — read at
  `doc/resources/diagrams/multi-issuer-resolution.svg` (line 55)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: multi-issuer-resolution.svg 55 reads validateAccessToken(token)
- OBSERVED: VALIDATION-9.4 asks for fuzz testing — read at `doc/validation/requirements.adoc` (lines 518-525); no fuzz tool is
  named in any POM, source or workflow file
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: VALIDATION-9.4 at doc/validation/requirements.adoc:613-620; no fuzz tool named in any POM, Java or YAML file
- HYPOTHESIS: a link to a double-bracket anchor resolves in the rendered page and on GitHub — confirm by rendering one page
  before the 49 are changed (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs rendering a page and viewing it on GitHub
- Verify-first clause (part F): before deliverable 21, list the classes of the three modules that no gate names, and give the operator the
  list if an exemption is more than a class without logic.
- OBSERVED: `npm install` in both frontend POMs — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml` (lines 123-187) and
  `token-sheriff-quarkus-parent/e-2-e-playwright/pom.xml` (lines 68-86)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: token-sheriff-validation-quarkus-deployment/pom.xml:140 now runs npm ci (execution id still npm-install, changed since 150d7497); only e-2-e-playwright/pom.xml:74 still runs npm install
- OBSERVED: only the integration and end-to-end workflows pass the two skip flags — searched at `.github/workflows/`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Only e2e-tests.yml 27 and integration-tests.yml 40 pass -Dskip.installnodenpm -Dskip.npm
- OBSERVED: the Dependabot docker and npm entries cover one directory each — read at `.github/dependabot.yml` (35-44, 66-74)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: dependabot.yml 35-36 docker and 66-67 npm each name one directory (docker-compose, separate, names two)
- OBSERVED: the wrapper has no `distributionSha256Sum` — read at `.mvn/wrapper/maven-wrapper.properties`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: maven-wrapper.properties has three lines (version, type, URL) and no distributionSha256Sum
- OBSERVED: `Dockerfile.wrk` installs `wrk` without a version — read at `benchmarking/benchmark-integration-wrk/Dockerfile.wrk`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Dockerfile.wrk 12: apk add --no-cache wrk, no version
- OBSERVED: the parent POM sets `-DskipTests=true` for the release plugin and `autoPublish` `true` — read at `cui-parent-pom`
  2.2.0 (lines 434, 444) in the local Maven repository
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Now cui-parent-pom 2.3.1 (via cui-quarkus-parent 2.3.1): line 446 -DskipTests=true, line 456 autoPublish true
- OBSERVED: no POM sets `excludeArtifacts` or `skipPublishing`, only `maven.deploy.skip` — searched at the POM files
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-quarkus-parent/e-2-e-playwright/pom.xml:18 sets maven.deploy.skip; a search of all project POMs finds no excludeArtifacts or skipPublishing
- HYPOTHESIS: a profile with the id `release` in the root POM is activated by the shared release workflow for every Maven call
  — confirm at the log of release 0.9.10 (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the release log; no project POM declares a release profile, it comes from cui-java-parent 2.3.1 line 99, and project.yml 16 names it
- HYPOTHESIS: `-DskipTests` comes from the parent POM and not from the shared workflow — confirm at the same log
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the release log or shared workflow; parent POM 2.3.1 line 446 does set -DskipTests=true for the release plugin
- HYPOTHESIS: the four modules are published with every release — confirm by the bundle build (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a release-profile bundle build; no excludeArtifacts is set in any project POM
- HYPOTHESIS: both `package-lock.json` files fit their `package.json`, so `npm ci` passes — confirm by the build
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: e-2-e-playwright/pom.xml:74 runs npm install and token-sheriff-validation-quarkus-deployment/pom.xml:140 npm ci; whether both lock files fit their package.json needs an npm ci run
- Verify-first clause (part G): before deliverable 28 read the pinned shared release workflow and one release log, and say what is left.
- OBSERVED: the release trigger names no branch and the job has `contents: write` — read at `.github/workflows/release.yml`
  (lines 4-26)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: release.yml 4-9 pull_request closed on project.yml path and workflow_dispatch, no branches; line 17 contents write
- OBSERVED: `maven.yml` passes six secrets for every trigger — read at `.github/workflows/maven.yml` (lines 20-28)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 30). Read: maven.yml 23-28 passes five secrets (SONAR_TOKEN, two OSS_SONATYPE, two GPG), for every trigger; five at 04ecda64 too
- OBSERVED: the auto-merge job grants `contents: write` — read at `.github/workflows/dependabot-auto-merge.yml` (lines 9-14)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: dependabot-auto-merge.yml 12-14: auto-merge job grants contents write and pull-requests write
- OBSERVED: the release skill exports three shell variables that later steps use — read at `.claude/skills/release/SKILL.md`
  (lines 57-79)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: release SKILL.md 61-77 sets PREV_VERSION, RELEASE_VERSION and NEXT_VERSION by eval; later steps (167, 191, 256) use them
- OBSERVED: the BOM manages `benchmarking-common`; its client accepts every certificate — read at `bom/pom.xml` (lines 73-77)
  and `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/http/HttpClientFactory.java` (60-103)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: bom/pom.xml:73-77 manages benchmarking-common; HttpClientFactory.java:64-103 builds a client whose trust manager accepts every certificate
- OBSERVED: both client extension POMs say "Wired, empty skeleton (Plan 05)" — read at
  `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/pom.xml` (lines 14-17) and
  `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/pom.xml` (lines 14-16)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-client-quarkus/pom.xml:16 and token-sheriff-client-quarkus-deployment/pom.xml:15 still say Wired, empty skeleton (Plan 05)
- OBSERVED: no `SECURITY.md` in the root or one level below — searched at the repository root
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git ls-files finds no SECURITY file at any depth
- HYPOTHESIS: the shared auto-merge needs only `contents: read`, and an empty secret does not fail the shared build — confirm
  at the workflows of `cuioss-organization` at the pinned commit (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the cuioss-organization workflows; the pin is now 7a0807a5 (v0.54.1) in dependabot-auto-merge.yml 11 and maven.yml 22
- HYPOTHESIS: a condition in `release.yml` does not stop someone who pushes an own workflow to a branch; only a protected
  environment does — confirm with the repository settings (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the repository settings; release.yml only changed its shared workflow pin since 04ecda64
- HYPOTHESIS: no other repository relies on the BOM entry of `benchmarking-common` — ask the operator (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Concerns other repositories and an operator answer
- Verify-first clause (part H): before deliverable 30 read the pinned shared workflows, and say which part only they can change.

## Expected Surface

- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/converter/WrkBenchmarkConverter.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/util/BenchmarkingLogMessages.java`
- OBSERVED: `benchmarking/benchmarking-common/doc/LogMessages.adoc`
- OBSERVED: `benchmarking/benchmarking-common/src/test/java/de/cuioss/benchmarking/common/converter/WrkBenchmarkConverterTest.java`
- OBSERVED: `benchmarking/benchmarking-common/src/test/resources/`
- OBSERVED: `benchmarking/benchmark-integration-wrk/src/main/java/de/cuioss/sheriff/token/wrk/benchmark/WrkResultPostProcessor.java`
- OBSERVED: `benchmarking/benchmark-integration-wrk/src/test/java/de/cuioss/sheriff/token/wrk/benchmark/`
- OBSERVED: `benchmarking/benchmark-integration-wrk/src/test/resources/`
- OBSERVED: `benchmarking/benchmark-integration-wrk/src/main/resources/wrk-scripts/`
- OBSERVED: `benchmarking/benchmark-integration-wrk/pom.xml`
- OBSERVED: `benchmarking/scripts/serve-reports.sh`
- OBSERVED: `benchmarking/scripts/collect-docker-cpu-metrics.sh`
- HYPOTHESIS: `.claude/skills/run-benchmark-suite/references/log-analysis-checklist.md` (may name the new failure)
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/metrics/BenchmarkMetricsTransformer.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/GitHubPagesGenerator.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/TrendDataProcessor.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/MetricsComputer.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/report/ReportDataGenerator.java`
- OBSERVED: `benchmarking/benchmarking-common/src/main/resources/templates/data-loader.js`
- OBSERVED: `benchmarking/benchmarking-common/src/test/java/de/cuioss/benchmarking/common/`
- OBSERVED: `benchmarking/doc/benchmark-metrics.adoc`
- OBSERVED: `benchmarking/doc/performance-scoring.adoc`
- OBSERVED: `.github/workflows/benchmark.yml`
- OBSERVED: `benchmarking/benchmarking-common/src/test/java/de/cuioss/benchmarking/common/report/`
- OBSERVED: `benchmarking/doc/workflow.adoc`
- HYPOTHESIS: `benchmarking/scripts/benchmark-pages.py` (only if the split job needs another input or output path)
- OBSERVED: `benchmarking/benchmark-core/src/main/java/de/cuioss/sheriff/token/validation/benchmark/`
- OBSERVED: `benchmarking/benchmark-core/src/test/java/de/cuioss/sheriff/token/validation/benchmark/`
- OBSERVED: `benchmarking/benchmark-core/pom.xml`
- OBSERVED: `benchmarking/benchmarking-common/src/main/resources/benchmark-logging.properties`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/converter/JmhBenchmarkConverter.java`
- OBSERVED: `benchmarking/benchmark-integration-wrk/README.adoc`
- OBSERVED: `benchmarking/doc/`
- OBSERVED: `benchmarking/benchmarking-common/pom.xml`
- OBSERVED: `benchmarking/benchmarking-common/src/main/java/de/cuioss/benchmarking/common/`
- OBSERVED: `benchmarking/benchmarking-common/README.adoc`
- OBSERVED: `benchmarking/benchmark-core/README.adoc`
- OBSERVED: `.claude/skills/run-benchmark-suite/SKILL.md`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/`
- OBSERVED: `token-sheriff-session/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/pom.xml`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpJwksLoaderConfig.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/package-info.java`
- OBSERVED: `AGENTS.md`
- OBSERVED: `doc/developer/openrewrite-markers.adoc` (deliverable 22: the suppression sites moved there with #1099)
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc` [append]
- OBSERVED: `doc/resources/diagrams/multi-issuer-resolution.svg`
- OBSERVED: `doc/resources/diagrams/module-architecture.svg`
- OBSERVED: `token-sheriff-client/README.adoc`
- OBSERVED: `token-sheriff-client/doc/README.adoc`
- OBSERVED: `token-sheriff-session/doc/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/performance/native-optimization-guide.adoc`
- OBSERVED: `pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/e-2-e-playwright/pom.xml`
- OBSERVED: `.github/dependabot.yml`
- OBSERVED: `.mvn/wrapper/maven-wrapper.properties`
- OBSERVED: `benchmarking/benchmark-integration-wrk/Dockerfile.wrk`
- OBSERVED: `.github/workflows/release.yml`
- OBSERVED: `.github/workflows/maven.yml`
- OBSERVED: `.github/workflows/dependabot-auto-merge.yml`
- OBSERVED: `.claude/skills/release/SKILL.md`
- OBSERVED: `bom/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/pom.xml`
- OBSERVED: `README.md`
- HYPOTHESIS: `SECURITY.md` (new file in the root)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/client/quarkus/deployment/package-info.java` (deliverable 31: line 20 says "wired-but-empty skeleton (Plan 05)")
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/` (deliverable 25: the converters to fuzz are in `commons/transport`)
- HYPOTHESIS: `.github/workflows/integration-tests.yml` (deliverable 30: passes the App secrets, lines 47 to 49; changes only if the operator agrees)
- HYPOTHESIS: `.github/workflows/e2e-tests.yml` (deliverable 30: passes the App secrets, lines 40 to 42; changes only if the operator agrees)

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part B follows part A; part C follows part B; part D follows parts A and B; part E follows
  parts A, B, C and D. The order of the deliverables keeps this.
- Overlaps with (part A): part B of this plan (`WrkBenchmarkConverter`, `WrkResultPostProcessorTest`), part D of this
  plan (`wrk-scripts/`), part E of this plan (wrk `pom.xml`)
- Adjacent to (part A): part C of this plan (the CI job that runs this processing)
- Order (part B): after part A of this plan.
- Overlaps with (part B): part C of this plan (`ReportDataGenerator`), part D of this plan (`MetricsComputer`,
  `performance-scoring.adoc`), part E of this plan (`TrendDataProcessor`, `data-loader.js`)
- Order (part C): after part B of this plan.
- Overlaps with (part C): part B of this plan (`ReportDataGenerator`, `performance-scoring.adoc`)
- Adjacent to (part C): part A of this plan (its new failures now stop this job), part H of this plan (other workflow
  files)
- Order (part D): after part A of this plan and part B of this plan.
- Overlaps with (part D): part E of this plan (`benchmark-core/pom.xml`, `JmhBenchmarkConverter` tests)
- Order (part E): after part A of this plan, part B of this plan, part C of this plan and part D of this plan.
- Overlaps with (part E): part H of this plan (`benchmarking-common` if the client of SX-11 is changed)
- Overlaps with (part F): plans of this epic that add session or BFF classes (their gate entry), and every plan that
  adds a row to `doc/developer/test-impl-mapping.adoc`
- Adjacent to (part F): PLAN-22 of the epic `client-framework-aspects` (SA-1, VC-17): it changes
  `token-sheriff-validation/`, the validation extension and `doc/validation/`. This part must not touch the `typ` check
  of `TokenHeaderValidator` or `expected-token-type`.
- Adjacent to (part G): part H of this plan (the same release path, no shared file)
- Overlaps with (part H): part E of this plan (`benchmarking-common`, if the client of SX-11 is changed)
- Adjacent to (part H): part G of this plan (the same release path, no shared file; its `pom.xml` would take the module
  of SX-11 if the operator stops publishing it), part C of this plan (another workflow file)

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-03-build-benchmark-release.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
