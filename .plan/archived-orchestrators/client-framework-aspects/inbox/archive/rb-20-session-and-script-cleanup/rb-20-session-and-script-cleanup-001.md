envelope_version=1
sender_type=plan
sender_id=rb-20-session-and-script-cleanup
epic=client-framework-aspects
kind=landing
created=2026-12-23T14:10:07Z

```landing-facts
schema=landing-facts/1
plan_id=rb-20-session-and-script-cleanup
epic=client-framework-aspects
pr=#1030
merge_state=merged
cleanup_owed=false
deliverables_total=4
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=high
plugin_version=0.1.2314
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=6
review_body_findings_handled=6
sonar_open_new_issues=0
```

# Landing of PLAN-20-session-and-script-cleanup

Pull request #1030, merged through the merge queue as `b589e903` on 2026-12-23. Branch
`fix/20-session-and-script-cleanup` and its worktree are removed.

## Deliverables

1. **Module documentation: done.** `token-sheriff-session/README.adoc` and `token-sheriff-session/doc/README.adoc`
   exist; `README.md`, `AGENTS.md` and `doc/README.adoc` name the module. `verify-links`: 0 broken links in every
   changed `.adoc`.
2. **Start script: done, with one deviation from the deliverable's wording (see Decisions).** The caller decides the
   image (`DOCKER_IMAGE_TAG` or the JFR overlay), a passed tag and a passed `LOG_TARGET_DIR` are kept, the `jfr`
   profile passes its tag. Write access for the container user is given to the files it writes, not to their
   directories. Run and read at the merged head `2411b7b0`:
   - `clean verify -Pintegration-tests -pl …integration-tests -am`: 168 integration tests, 0 failures; `quarkus.log`
     written on the fresh `target/` (67,942 bytes, one start line).
   - `verify -Pjfr … -DskipTests -Djacoco.skip=true`: `:jfr` image with the overlay, 168 integration tests, one
     start line, recording of 2,632,319 bytes.
   - Start with no settings while a `:jfr` image was on the host: ran `distroless`.
   - `LOG_TARGET_DIR=caller-logs` from another directory: the log appeared there (run at `28de7be8` and `0f89fb0c`;
     that code is unchanged in `2411b7b0`).
   - Not run: the benchmark profile, which is the caller that passes its own `LOG_TARGET_DIR` and the JFR overlay.
3. **`max_age=0`: done.** `StepUpResultVerifier.verify(…, Instant stepUpStartedAt)` in a plain and a subject-bound
   form; `SessionStepUp` keeps the start in its transaction. Red at `e32fb276`: three tests of
   `SessionStepUpReauthenticationTest` errored with "stale … max_age". A `max_age` above 0 takes the old path
   unchanged.
4. **Retired handle: done.** `SessionRefreshOutcome.HANDLE_RETIRED`; `GONE` for a logged-out or expired session.
   Red at `e32fb276`: `SessionRefreshCoordinatorTest.shouldNotRefreshUnderARetiredHandle` got `GONE`. The class
   Javadoc of `ServerSessionBinding` names `reissue`.

Sonar at `2411b7b0`: 0 open issues, 0 hotspots, no rule left open; quality gate OK, coverage of new code 100 %.

## Hypotheses

- `token-sheriff-session/README.adoc` is a new file: confirmed (no such file at `e32fb276`).
- `token-sheriff-session/doc/` is a new folder: confirmed.
- The OBSERVED claims hold at `e32fb276`: `SessionStepUp.java:321`, `StepUpResultVerifier.java:108,257`,
  `SessionRefreshCoordinator.java:260-263`, `ServerSessionBinding.java:65`, start script lines 33-49, 73, 121-123, 139.
- The spec's surface names `StepUpResultVerifierTest.java`. That file is at 398 of its 400 lines; the tests are in
  the new `StepUpResultVerifierStepUpStartTest`.

## Findings

- **PLAN-08's workaround can go.** Its worktree widens `max_age` by a clock skew (default 30 seconds,
  `BffRuntimeConfig`, `TokenSheriffBffProducer.java:326-331`) because a `max_age` of 0 was refused as stale. After
  #1030 `SessionStepUp.complete` measures a `max_age` of 0 against the start of the step-up, and it completes with no
  skew. Keeping the allowance now has a cost: `begin` answers `SATISFIED` without a redirect for an authentication
  up to 30 seconds old, and an `auth_time` up to 30 seconds before the start is accepted. The Javadoc sentence
  "`max_age=0` works only with an allowance above zero" is false after the merge.
- **`HANDLE_RETIRED` is a new enum constant.** No `switch` over `SessionRefreshOutcome` exists on `main` or, at my
  look, in PLAN-08's BFF module. A BFF that clears the cookie on every outcome but `REFRESHED` must not clear it on
  this one.
- **The integration environment is one per machine, not one per checkout.** The compose project name
  (`token-sheriff-quarkus-integration-tests`), the image tags and the host ports are the same in every worktree. The
  `clean` of one `-Pintegration-tests` run (`down --rmi all`) removes the containers and images of a run in another
  worktree. PLAN-08's session and this one broke each other's runs several times; we then took turns by message.
- **The build server creates `target/` with mode 700** (umask 077). A file in it that is writable for everyone is
  still out of reach for the container user. The first version of the file approach failed on this in the Maven run
  and passed by hand, where `target/` had mode 755.
- **Quarkus renames a non-empty log file at start** (`rotate-on-boot`, and at 100 MB). The container user cannot
  rename in a directory it may not write: one `LogManager` error on the console, logging goes on.
- **`test-impl-mapping.adoc`** got lines appended, as PLAN-08's change does: expect a conflict there.
- CodeRabbit read 0 of its 6 review-body findings into `review-gate` (`review_body_findings_total: 0`); my count is
  6: 3 in the body of the review of `0ae7163f`, 3 in the body of the review of `28de7be8` and its summary.
- Sourcery reviewed nothing: its monthly quota was used up.

## Decisions taken without asking

- **Write access goes to files, not to directories.** The deliverable says to give the container user write access
  to the log directory and `target/jfr-output`, "as the script already does for the retry probe" (`chmod a+rwx`).
  With the default log directory that is the module's `target/`, which holds the native executable; CodeRabbit
  refused it as CWE-732. The script now creates `quarkus.log`, the probe's `quarkus.log` and
  `target/jfr-output/jwt-profile.jfr` with `a+rw` and gives their directories `a+x` only. The retry probe's
  directory is no longer opened either. Every "Done when" is met this way.
- **The log file stays writable for every local user.** CodeRabbit's summary asks for this to be corrected or
  accepted. I accepted it in a reply: the script cannot give a file to the container's user without root. The
  operator may want another answer for a shared host.
- A custom `StepUpResultVerifier` that adds a rule for `max_age=0` in a form without the start is no longer reached
  for it. Documented in the Javadoc and CLIENT-34, not changed.
- The initiation delay in the `max_age=0` window is documented in the threat model, not enforced.
- Beyond the surface: `StepUpHandler.verifyResult` overload; `HANDLE_RETIRED` at the first lookup and at an empty
  engine answer too; the JFR overlay added for the tag `jfr`; a tmpfs for the probe in the overlay; the stop script
  selects every compose profile; the JFR overlay with another tag is refused; the benchmark skill's log path and its
  connection sweep (no benchmark run); `doc/session/threat-model.adoc`; a recording revocation client in
  `SessionRefreshInterleavingTest` and `SessionRefreshCoordinatorTest`; unused `catch` parameters as `_`.
- Branch prefix `fix/`.
- Executor skew at setup: 0.1.2311 against lane 0.1.2313, last number only; continued. At the end both read 0.1.2314.
- **Commits no reviewer reviewed:** `0f89fb0c`, `e4792b1f` (merge of `origin/main`) and `2411b7b0`. CodeRabbit's
  reviews cover `0ae7163f` and `28de7be8`; its reviews of the later heads were refused by its rate limit. It read
  `0f89fb0c` in two thread follow-ups and marked the major finding as addressed.
- I stopped two of my own builds (process ids 11799 and 32333): the first before its `clean` would have removed the
  other session's running stack, the second because the script had to change again.
- I exchanged messages with the session of PLAN-08 to take turns on Docker.
- Builds run again with an explicit `--timeout` after a `timeout` under machine load: `verify -Ppre-commit` (2700)
  and the unmeasured JFR command (1800).

## Questions asked

None.

## Residue

- The benchmark profile was not run. Its log path in the `run-benchmark-suite` skill is from reading.
- The switch of a running application between image variants appends to the existing `quarkus.log`; a directory an
  earlier version of the script opened (`chmod a+rwx`, only on machines that ran this branch before `4dc8a8df`)
  stays open until `clean` removes it.
- One compose project per machine: a project name per checkout would turn the silent removal into a port conflict;
  neither is in this plan.
- Runs lost to the environment: one native-image build killed for lack of memory, one JFR run and three starts whose
  Keycloak missed its health window while other builds loaded the machine.
- What the runbook missed: it has no word on a second session that uses Docker in the same repository; the local
  integration gate needs the machine's one compose stack for about 15 minutes per run, and this plan started it
  eight times (four green, one failed on my change, one out of memory, two I stopped).
- Once I ended a build call with `&`; the job ran on the build server and I attached to it by its id.
