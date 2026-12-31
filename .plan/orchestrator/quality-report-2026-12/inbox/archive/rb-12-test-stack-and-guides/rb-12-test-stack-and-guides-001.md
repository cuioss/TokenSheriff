envelope_version=1
sender_type=plan
sender_id=rb-12-test-stack-and-guides
epic=quality-report-2026-12
kind=landing
created=2026-12-31T08:20:31Z

```landing-facts
schema=landing-facts/1
plan_id=rb-12-test-stack-and-guides
epic=quality-report-2026-12
pr=#1113
merge_state=merged
cleanup_owed=false
deliverables_total=12
deliverables_done=12
total_tokens=unknown
harness=claude
model=claude-fable-5-2,claude-opus-5-6
effort=not-named
plugin_version=0.1.2369
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
```

# Landing of PLAN-12: test stack and guides

Pull request #1113, merge commit `faa2117f`, final head `d1ddcb3e`, 50 files.

## Deliverables

Finding ids: finding 003, L3-1 to L3-5, L2-1, L2-2, TQ-8, TQ-24, QK-18, DV-2, QK-22, DV-10, QK-26, DV-30, QK-27, DV-25, QK-28, QK-29.

1. **A failed start says what failed**: met. Port case and provider case shown with real containers for Keycloak, for both start scripts. For Dex, Zitadel and the application only `StackStartFailureTest` (recording `docker` and `curl`) shows the port case: on this machine no start gets past Keycloak's port.
2. **A failed start leaves nothing running**: met, with real runs for: nothing before, a container that was there stopped, `KEEP_STACK_ON_FAILURE`, `SIGTERM`, an output whose reader is gone, a stopped container of another directory.
3. **A failed screenshot fails no test**: met. The cause of the protocol error is NOT found. Tried: 400 full-page pictures of a blank page without `--disable-web-security` and 400 with it, all taken; one occurrence in the last 60 end-to-end runs of CI (52776320690, queue run of #1107, 264 ms into a test). The flag was not brought back.
4. **Checks that hold**: met, each seen to fail first.
5. **Dead and weak test code**: met.
6. **Configuration examples that start**: met (`ConfigurationExamplesTest`; four examples failed before).
7. **Test samples that refuse**: met (`TestingConfigurationGuideSamplesTest`; both samples threw nothing before).
8. **Native image samples**: met. The native integration build ran in CI, not locally.
9. **Commands, names, versions**: met. `BearerTokenResponseFactory.ErrorEntity` is not added, because the class no longer exists.
10. **Javadoc**: met.
11. **Two dependencies**: met, by the operator's decision (below).
12. **One metadata file**: met; status `preview` by the operator's decision.

### Behaviour a consumer can notice (API Sheriff, Audit Notary, NiFi extensions)

- `token-sheriff-validation-quarkus` no longer brings `quarkus-hibernate-validator`. An application that used `jakarta.validation` only through it declares it itself.
- `token-sheriff-client-quarkus` declares `jakarta.ws.rs:jakarta.ws.rs-api`.
- Dev UI health: "At least one issuer has no confirmed key set (…)" replaces "… no usable keys (…)"; stale keys end with "; the keys loaded at … stay in place".
- `start-integration-container.sh`, also used by `benchmarking/benchmark-integration-wrk`: a failed or interrupted start writes `app-logs-start-failure-<service>-<time>.txt` and stops what it started; `KEEP_STACK_ON_FAILURE`; `KEYCLOAK_WAIT_SECONDS`, refused when it is no positive number; new last lines. `start-dev-environment.sh` has the same messages and the same limit check.
- `build-native-if-needed.sh` keeps a second stamp file: one more native build after the change.
- `npm ci` in the build of the deployment module; the tracked `quarkus-extension.json` and the `version` of the private npm package are gone; the integration application embeds no certificate or key resources.

## Hypotheses

- "The removed browser flag causes the protocol error of the screenshot": neither confirmed nor refuted, see deliverable 3. `playwright.config.cjs` is therefore unchanged.

## Findings

- Gate 2, first agent: two high (a container that was there stopped was kept running; a key pattern left in the native guide), three medium, the rest low or informational. Fixed, except that the stale-keys test stays three methods, because its first case asserts more than the other two.
- Gate 2, second agent, on the fixes: the cleanup died when the reader of the script's output was gone and left the containers up; `SIGHUP` skipped it; Compose starts a stopped container of another checkout again under the shared project name (confirmed with a throwaway project). Fixed in `4511d5e0`, each test seen to fail first.
- CodeRabbit: 8 inline findings in two reviews and 2 findings in a review body (own count; the gate reports the same). All fixed but one: the wording of `TokenSheriff-131` on RFC 7519 is right to criticise and belongs to PLAN-04 and PLAN-08; answered on the pull request.
- Sonar: 2 findings at the first read (`java:S5778`), fixed; 0 at the final head.

## Decisions taken without asking

- Cleanup by container id, never by Compose project; the Compose network stays.
- A stopped container of another checkout that this start started is stopped again.
- The `version` of the private npm package is removed instead of set.
- `ConfigurationExamplesTest` puts a temporary key set in place of a printed `jwks.file-path`.
- `StackStartFailureTest` has 566 lines, above the 500 of `AGENTS.md`; the pull request says why.
- Edits to the RFC 7519 wording in `token-sheriff-validation` and `doc/` were made and then returned to `main`, because PLAN-04 and PLAN-08 own them.
- No review covers `d1ddcb3e` (rate limit); CodeRabbit confirmed two of its three fixes in their threads.
- Commit trailer: the attribution lines of the session, without the plan-marshall trailer.

## Questions asked

- `quarkus-hibernate-validator`: "Remove the validator".
- Status of the extension: "preview".
- JAX-RS API of the client extension: "Declare jakarta.ws.rs-api".
- Dead host ports: "I restart it now"; the fault was still there afterwards.
- Merge without a local integration run: "Accept the CI run".

## Residue

- **Red run on `main`, not caused by this change**: Dependabot Updates 52928202313 for `glob` in `token-sheriff-validation-quarkus-deployment`. The installed `glob` is below 15.0.14, the first fixed version, and Dependabot's update path would downgrade `babel-jest` from 30.5.2 to 30.4.1. It needs a newer `babel-jest` or an override of `glob`; not rerun, since the answer would be the same. The run for `js-yaml` on the same lock file succeeded. Maven Build with the snapshot deploy, Integration Tests, End-to-End Tests and Scorecard are green at `faa2117f`.
- **Machine**: host ports 1090 and 1443 of the operator's notebook answer for no container (last checked 2026-12-31 08:00). Until that is repaired no local integration run of any checkout can pass. The integration-test command did not run locally for this plan.
- The cause of the screenshot protocol error is open. It costs no test any more; the warning "Start screenshot failed" in `test-run.log` shows the next occurrence.
- PLAN-08: `doc/validation/faq/keycloak.adoc` and `doc/validation/security-reference.adoc` still cite RFC 7519 for `sub`.
- The executor is one version behind the lane at the end of the run (0.1.2369 and 0.1.2370); they were equal at the start.
- The spec's surface let a reviewer's comment lead into files of two other plans; the ownership stands only in the texts of PLAN-04 and PLAN-08.
