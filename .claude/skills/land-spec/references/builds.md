# Builds of a Land Spec Run

`plan-marshall:build-maven:maven run --command-args "<goals>" --project-dir <worktree>`, with a Bash timeout of 600000.

- Before the first build, record both:
  `plan-marshall:build-server-client:build_server preflight --project-path <worktree>` (`ready|disabled|down`) and
  `plan-marshall:runbook-lane:runbook_lane build-routing --worktree <worktree>`.
- Pass no `--execution-mode`: the default sends the build to the build server when it is `ready`, else runs it
  in-process. Only if `build-routing` answers `in_process`, pass `--execution-mode in_process`.
- Pass no `--timeout` but where this section names one. The build then runs under the bound the project has learned for
  that command (twice the measured duration, at most 1800 s, kept for all worktrees in the run configuration of the main
  checkout), which fits the long `verify -Ppre-commit` as well as a short one. An explicit `--timeout` replaces the
  learned bound, also with a lower one: the one number `resolve` gives is below the duration of `verify -Ppre-commit`
  and ends it as `timeout`.
- `running` or `queued` with a `job_id` is the normal answer for a build longer than 300 s, not a failure: the call is
  a bounded wait. Re-attach with `plan-marshall:build-server-client:build_server wait --job-id <id> --bound 540`, again
  until `job_status` is terminal. Never background a routed build and never start it a second time.
- Keep the line `job_id` in what you print of a build call. A filter (`grep`, `tail`) that drops it leaves a queued
  build you can neither wait for nor start a second time. A lost id is in the newest file in
  `~/.plan-marshall/marshalld/journal/` whose content names the worktree.
- A terminal `timeout` means the build ran past its bound. That happens for a command the project has not measured (the
  default is 300 s), for a measured one the plan has made longer, as a new module does, and for any command while other
  builds load the machine, as a second session does: the bound comes from a measured duration, which a loaded machine
  exceeds. Run it once more with an explicit higher `--timeout`; the end of the log says whether a test had failed by
  then: a failed test is a failure to fix before the retry, never one a green retry passes over. Never blindly retry a
  `killed` one: its `message` says why it ended. `daemon_shutdown` (the build server was stopped) and `not_taken_over`
  (a new build server did not take it over, and it never ran) are no result of the change: start it once more when
  `preflight` answers `ready`.
- One wait per Bash call: a build, a `build_server wait`, a `ci checks wait` or a `wait-for-queue-settle` is the only
  waiting command of its call. Two of them in one call run past the Bash timeout of 600000, and the call goes to the
  background.
- Every full build can wait in the queue behind builds of other sessions, so make each one count: collect the fixes you
  already know of into one commit before you submit it, and use the tests of one module (below) in between. End a build
  of your own, queued or running, with `plan-marshall:build-server-client:build_server cancel --job-id <id>`: it ends as
  `killed` with the reason `cancelled`, and nothing builds it instead. Never pass `--force`, and never cancel a build of
  another session. Do not edit the worktree while one runs: its result would belong to no commit, and the gate's
  rewrites would mix with your edits. Reading, and a reviewing agent that edits nothing, can go on beside it.
- The build server orders every build of the machine, of all repositories, routed or in process: agree no order of
  builds by message, and watch neither processes nor the free memory. Before a long build, and before you wait for one,
  read `plan-marshall:build-server-client:build_server queue`. It lists every build with its `state`, `waiting_reason`
  and `waiting_on`, its `eta` and its expected and latest end (`expected_end_at`, `latest_end_at`); `no_parallel_state`
  says whether a build that runs alone runs or goes next. The answer of a build call, of `submit` and of a `wait` that
  returns `running` or `queued` holds the same fields for your own build. `waiting_reason: memory` says that the machine
  is short of memory: the build starts when there is room again, so wait and change nothing. `n/a` means that nothing is
  known, never zero. A build started outside `maven run`, by hand or by a script, takes no part in that order: start
  every build through it. Never stop a build you did not start.
- Pass `--no-parallel` to `maven run` for every native-image build, the integration-test command and every build with
  `-Pintegration-tests`, `-Pjfr` or `-Pbenchmark` among them: it then starts only when no other build runs, and no other
  build starts while it runs, over all repositories and both routes. Parallel heavy builds can exhaust the memory of
  the machine, and the kernel then kills one. While it waits it holds no slot, and the wait does not count against
  `--timeout`; in process it waits at most 30 minutes and then reports `run_alone_wait_expired`: the
  build never started, so submit it again, after a look at `queue`. Its result reads
  `no_parallel: true` when the flag applied. In process, run such a build as a background command of Bash, since its
  wait and its build pass the Bash timeout of 600000; a routed one returns within its bound.
- A routed build does not take the environment of the call: a result with `env_not_applied` names the variables
  (`MAVEN_OPTS`, `MAVEN_ARGS`, `QUARKUS_*`) the build ran without. Give such variables to `maven run` with `--env`,
  quoted inside the option (`--env "MAVEN_OPTS=-Xmx1g QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g"`), never in front of the call.
  A build with `--env` always runs in process: pass `--no-parallel` for a heavy one and `--timeout` where the command
  has no learned duration, and run it as a background command of Bash.
- When `queue` lists builds that run beside yours, give `"verify -Ppre-commit"` `--timeout 1800` at once: the learned
  bound comes from a quieter machine and can end such a build as `timeout` with no test failed.
- `Port already bound: 8081` in a boot test of a Quarkus module is no result of the change: many of these tests use the
  default test port, and a build of another session held it. Run the build once more with `--no-parallel`.
- `timeout_source: floor` in a result says that the measured duration was short and the least bound applied, 300 s for
  Maven: a loaded machine exceeds it. An in-process retry with a bound above
  540 runs as a background command of Bash, because the Bash timeout of 600000 ends it in the foreground; a routed build
  is never backgrounded.
- A run of the tests of one module takes a `--timeout` from the start too:
  `"test -pl <module> -am -Dsurefire.failIfNoSpecifiedTests=false -Dtest=<pattern>" --timeout 900`. Without `-am` the
  modules below come from `~/.m2`, stale or missing, and the build does not compile; with it, the surefire flag lets
  their tests pass without a match. `-Dtest` applies to every module of the reactor: name the classes of this module by
  its package (`<package as path>/**/*Test`), not by a bare class name a module below may match too. The flag also lets
  the module itself pass without a match: read the test count at the end of the log, and a run that ran no test of the
  module tested nothing. The command is not measured, so the default bound of 300 s ends it as `timeout`. In-process,
  the Bash timeout of 600000 ends it first: give it `--timeout 540` there. Before a commit, name the module's whole base
  package, not only the package you work on: tests that check the whole module, as of assertion messages, builders or
  test doubles, can lie in another package, so tests green in their own package can fail there. When a green log shows no count, read it in `<module>/target/surefire-reports/`. Several patterns are
  separated by commas; a list separated otherwise ran no test.
- The exit code of a build call is no result. A call whose output goes through a filter (`| grep …`) ends with the
  exit code of the filter, and the note of the harness on a background command then reads "exit code 0" for a build
  that was killed or that Maven ended with `BUILD FAILURE`. The result is `status`, or
  `job_status` for a routed build, and the lines `BUILD SUCCESS` and `Tests run:` at the end of the log.
- Read `status` in process or `job_status` for a routed build, `errors` and `log_file`, of every result. The answer of
  `build_server wait` holds no test count: it is at the end of the log `log_file` names. There, `status: success` says
  only that the wait worked: the result of the build is `job_status`. Wait for a build by its job id and take the log
  from its own answer, not the newest log of the directory: while a build is queued, that one belongs to the build
  before it.
- `status: indeterminate` with `submit_not_confirmed` means that a build server may have the build: do not start it
  again, since a second submit is a second build. Find the first one in `build_server queue` (`queue_view: listed`) or
  in `plan-marshall:manage-build-server:manage_build_server logs --root <worktree>`, and take its result with
  `build_server wait --job-id <id>`.
- Indent a wrapped line of Java as the gate does, 8 columns from the start of its statement and no deeper. The `:` of a wrapped
  conditional and a chained call inside an argument are the usual misses.
- Write static imports as the gate leaves them in the module you work in (`AGENTS.md`, _Code Standards_): in
  `token-sheriff-validation`, three or more of members of one type are one star import
  (`import static org.junit.jupiter.api.Assertions.*;`).
- The integration stack is one per machine (`AGENTS.md`, _One Integration Stack per Machine_). Start every build with
  `-Pintegration-tests`, `-Pjfr` or `-Pbenchmark` with `--no-parallel` (above): no other build, and so no other stack,
  runs beside it. Before a start of the stack by hand, look for containers of the project (`docker ps`). Stop a build of
  your own before its `clean` removes a stack another session is running.
- Start the integration-test command with the memory limits of `AGENTS.md`, _One Integration Stack per Machine_, with
  `--env`: `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a background
  command of Bash, since such a build runs in process. Set in front of the call, they reach no routed build
  (`env_not_applied`). Without them the kernel can kill the native-image build (exit code 137, no test failed) even
  alone on the machine.
