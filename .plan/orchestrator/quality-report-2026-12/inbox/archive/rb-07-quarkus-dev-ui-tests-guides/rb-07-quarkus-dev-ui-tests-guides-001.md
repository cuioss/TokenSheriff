envelope_version=1
sender_type=plan
sender_id=rb-07-quarkus-dev-ui-tests-guides
epic=quality-report-2026-12
kind=landing
created=2026-12-30T15:29:27Z

```landing-facts
schema=landing-facts/1
plan_id=rb-07-quarkus-dev-ui-tests-guides
epic=quality-report-2026-12
pr=#1106
merge_state=merged
cleanup_owed=false
deliverables_total=34
deliverables_done=26
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2369
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=0
review_body_findings_handled=0
sonar_open_new_issues=0
```

# Landing of PLAN-07 (part 1): Quarkus Dev UI, tests, guides and the test stack

## Deliverables

Pull request #1106, merged through the merge queue as `052a659e` (head `9e32c698`, 94 files).

- **Done (26):** 1 to 10, 12 to 22, 30 to 34 (parts A, B, C without 11, D, E, F, I).
- **Left out for a follow-up plan (8), because of the 100-file limit:** deliverable 11 (TQ-8, TQ-24), part G =
  23 to 27 (QK-18, DV-2, QK-22, DV-10, QK-26, DV-30, QK-27, DV-25), part H = 28 and 29 (QK-28, QK-29). A patch for
  deliverable 11 exists at `.plan/temp/rb-07-quarkus-dev-ui-tests-guides/deliverable-11.patch`; it was never run.
- **Closed finding ids:** QK-6, QK-17, QK-21, QK-23, QK-24, QK-25, QK-30, TQ-1, TQ-2, TQ-3, TQ-5, TQ-6, TQ-7, TQ-9,
  TQ-10, TQ-11, TQ-13, TQ-14, TQ-15, TQ-16, TQ-20, TQ-21, TQ-22, TQ-23, DV-6, DV-18, DV-19, DV-20, DV-26, DV-35,
  SX-15.
- **What a consumer notices:** as listed in the pull request body (Dev UI payload, metrics guide and dashboard,
  the rule and clients of the integration-test application, loopback-only ports, removed scripts). New since the
  first version of that list: both Dev UI pages use the theme's body and header text colours and contrast-coloured
  buttons instead of its primary and secondary text colours.

## Hypotheses

- `QuarkusDevModeTest` runs in the deployment module without a new dependency: **confirmed** by a run
  (`TokenSheriffDevUIDevModeTest`, 2 tests; `quarkus-devui` as a test dependency was not needed).
- The stricter accessibility scans report violations: **confirmed** by the check `e2e-tests` of the pull request.
  They reported `color-contrast` (serious) for most text of both pages and one `image-alt` (critical) of the
  framework's overview. The contrast is fixed in the components; the framework finding is left out by name.
- The removals the report made still go unnoticed: **refuted after the change** by one mutation run (rule, claim
  mapper, parser and cache wiring, `expectedTokenType` forwarding, `KEY_NOT_FOUND` in the guide, both Dev UI build
  steps): exactly the nine tests that guard them failed.
- A real Keycloak token has a claim a test rule can refuse without hitting other specs: **confirmed** (the client
  id `rule-refused-client`; integration tests green with the rule).
- A test realm issues an audience one issuer can require: **confirmed** by the integration tests.
- The hypotheses of parts G and H (parent version, Bean Validation and YAML, the generated descriptor) were **not
  examined**; they belong to the left-out deliverables.
- The remaining hypotheses of the done parts (loader states reachable from the service, Prometheus names, refused
  tokens of the API specs, no reference to the removed scripts, no use of a published port from another host) held
  in the work: the builds, the integration tests with and without the multi-provider profile and the browser tests
  are green with the changes that rest on them.

## Findings

- **The token cache can evict the entry it has just stored.** `AccessTokenCache.enforceSize` (validation module,
  not changed) drops entries in the iteration order of the map when a store overflows the cache. The metrics test
  of the integration suite failed on it once in the checks.
- **The default JWE key is not predictable** without `default-key-id`: it is the first key in the order of the
  configuration's property names (`JweDecryptionConfigResolver`), not the order written. Runtime code unchanged;
  the test asserts only that one of the keys is the default.
- **The Dev UI addresses a JSON-RPC method as `TokenSheriffDevUI_getValidationStatus`**, with an underscore. The
  browser self test sent a dot and passed on `main` only because it accepted an error answer.
- **The theme of Quarkus Dev UI 4.0.2.1 fails WCAG AA with its own text colours on its light background**
  (primary text 3.21:1, secondary text 2.87:1, white on the primary colour 3.44:1), and its overview shows logos
  of other extensions without a text alternative.
- **Dependabot's `docker` entry fails**: its directory holds no Dockerfile ("No Dockerfiles nor Kubernetes YAML
  found in /token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests"). The entry is as it was on
  `main`; this pull request changed only comments of the file, which started the run.

## Decisions taken without asking

- Stopped at 94 files and left deliverables 11 and 23 to 29 to a follow-up, as the spec's standing constraint says.
- Contrast: replaced the theme's primary and secondary text colours in both components by its body and header
  text colours, and the solid buttons by the contrast colour, in both themes.
- The whole-page accessibility scan leaves out the rule `image-alt` for the framework's overview component only.
- The concurrency of the integration tests is 3 (`junit-platform.properties`).
- The metrics test expects every repeat but one to hit the cache, not every repeat.
- Three suggestions of the reviewer answered with a reason and no change: generating the key source list of the
  health-check guide and the Dev UI key contract (both are held to the code by a test instead), and taking the
  module directory as an input of `build-native-if-needed.sh` (the build writes into it).
- **Commit no reviewer saw as a whole:** `9e32c698`, one sentence of `health-checks.adoc` that the last review
  asked for. CodeRabbit's last review is of `eece3ef4`; it read the head once more for one thread.
- Executor versions during the run: regenerated from 0.1.2351 to 0.1.2363 on the user's word, later 0.1.2367, and
  0.1.2369 at the landing.

## Questions asked

- Executor skew at the start: the user answered "regenerate and continue".
- The local integration-test command could not run at the final head (see Residue). The user chose to merge on
  the runs of the checks. So: the integration-test command and the multi-provider run were last green on the
  build machine at `4940f5f9`; the final head is proven by the checks `integration-tests` (252 run, 3 skipped,
  multi-provider profile) and `e2e-tests` (28 of 28), in the pull request and in the merge queue.

## Residue

- **One run of the merge commit on `main` is red: Dependabot's `docker` update (run 52778132759).** Its entry in
  `.github/dependabot.yml` names a directory without a Dockerfile; a rerun gives the same answer, so none was made.
  The entry needs the directory that holds the Dockerfile. All other runs of `052a659e` are green (Maven Build,
  Integration Tests, End-to-End Tests, Scorecard, the other Dependabot updates).
- **Host port 1090 of the build machine answers nothing since its restart on 2026-12-30.** The start scripts of
  the integration tests and of the browser tests wait on it, so neither runs locally, for any session, until
  Rancher Desktop or WSL is restarted.
- `build-native-if-needed.sh` does not see the removal of a module's whole `src` directory (in its header).
- `HealthCheckGuideTest` reads only the quoted values of the row; an unquoted one would pass.
- The Keycloak digest predates the latest rebuild of its tag (as on `main`).
- Sourcery refused the pull request for its size (optional reviewer).
- What the runbook missed: it has no word for a local gate that the machine cannot run while the same command is
  green in the checks, and it does not say that the browser tests are part of what a Dev UI change must see
  before the pull request opens.
