# Landing Analysis: PLAN-26 — Final follow-up: the injected principal and the last small findings

epic: client-framework-aspects
workstream: WS-12
pr: #1087 (`2a1c4868`)

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-27 from the inbox message
> `rb-26-final-follow-up-001.md` (sender `rb-26-final-follow-up`, runbook lane, `/land-spec`, model
> `claude-fable-5-2`, plan-marshall 0.1.2351). The message is a lead; every point below names what it was checked against.

## Deliverable Fidelity vs Spec

Checked against git (`git diff 18298872 2a1c4868`, 45 files, 1924 lines added, 131 removed), GitHub (#1087 merged, checks, threads,
the log of the merge-queue run) and a read of the whole production change and of the documents.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1 The start check sees an injected `JsonWebToken` and `Principal` | shipped, premise corrected | `TokenSheriffProcessor.findInjectedTokensWithoutScope`, resolved with ArC's `BeanResolver`; the refusal and WARN `TokenSheriffBff-113` name the ways out |
| 2 The check lists no place that needs no scope | shipped for (a), (b), (c); (d) refuted by a test | `beanClassesRunningDefault`, `isCalledByContainer`, `isLifecycleCallback`; ArC does intercept `Iterable.forEach`, so the place stays, as the spec asked for that case |
| 3 `IssuerConfig` | shipped, premise corrected | `isNotPrinted`, `requireNoNullElement` for a disabled issuer; ` at+jwt` with outer blanks always matched and still builds |
| 4 Three small corrections | shipped-as-specified | `Proof.toString`, `TokenHeaderValidator.labelOf`, `AGENTS.md` |
| 5 Java level in the documents | withdrawn (operator, #1083); replaced by the compiler setting | `<release>${cui.rewrite.java.level}</release>` in `token-sheriff-validation/pom.xml` |

**Surface.** All 45 files lie inside the declared surface. No other plan was in flight.

## Three-Layer Analysis

Read inline by the orchestrator, **by reading, no build, no test run, no write**. No leaf was dispatched.

- **Read at `2a1c4868`:** the whole production diff, the diff of every document, the pull request text, the lane's progress file.
- **Not read:** the test classes, the text of the review threads.
- **Verdict:** no blocker, no major, no medium; three minors, two infos.

### Layer 1 — Specified

- **L1-1 (info): two premises of the spec were wrong, and the lane found both.** An application with `@Inject Principal` did not start
  without a message, it did not build at all: `JsonWebToken` is a `Principal`, so two producers of the extension matched. The orchestrator had
  read only that Quarkus' own producer is a `@DefaultBean`. The operator chose the fix, `@Typed(JsonWebToken.class)`.

### Layer 2 — Implemented

- **L2-1 (info): the exemption is stricter than the spec.** A class with a scope at class level is listed all the same when it has or inherits a
  lifecycle callback, a producer, an observer, a disposer or a method with `@NoClassInterceptors`. The error is a refusal too many.

### Layer 3 — Correct

- **L3-1 (minor, the lane's residue): a `@Context JsonWebToken` or `Principal` parameter of a resource method is not seen.** The security
  reviewer asked for it as a follow-up. BFF-12, the guide and the threat model name the limit, with the other ways the check cannot see.
- **L3-2 (minor, the lane's residue): the producers and observers of a class are read from annotations in the index,** with a list of known
  annotation packages, and not from the beans ArC discovered. An annotation transformer of the application is therefore not seen.
- **L3-3 (minor): the rule for an exempt bean class is written out in full four times** (the guide twice, BFF-12, the configuration reference), each in one
  sentence of about 60 words. One place and links would keep the documents brief and in step.
- **Also minor, outside the plan:** `Map.copyOf` of `claimMappers` in `IssuerConfig` fails on a `null` entry without a message.
- **Checked and closed:** every doubt lists the place: no target bean, a superclass outside the index, several matching beans, an unknown
  annotation. The extension's own injection point is left out by its class, not by a name.

### Conformance to the Project's Own Rules

| Rule | Verdict | Evidence |
|------|---------|----------|
| Secure by default, relaxation explicit and logged | holds | refusal at start, WARN 113 |
| No new property, event type or log record | holds | diff; the template of record 113 got one more argument |
| `.github/project.yml` untouched | holds | file list |
| `token-sheriff-validation` uses Java 21 only | holds | compiled at release 21 in the merge-queue run |
| Merge through the queue, checks green, comments resolved | holds | 18 checks passed, 9 skipped, 5 threads, 0 open |
| Security review before the merge | lane's claim | three readings, no must-fix at the end |

## Metrics and Anomalies

- `total_tokens`: unknown (`landing-check` reports the key as missing).
- **The compiler setting works:** merge-queue run 52166123843 (`merge_group`, `2a1c4868`) ran `verify -Dmaven.compiler.release=25` and logged
  "Compiling 143 source files with javac [debug release 21]" and the same for 252 test sources (read in the log).
- The workflow runs of `2a1c4868` on `main` are green: Maven Build, Integration Tests, End-to-End Tests, Scorecard (read).
- Sonar: the lane claims 0 open findings and 89.5 % coverage of new code. Read after the merge: `undecidable`
  (`head_revision_unavailable`); the analysed revision `2cacf623` is the head.
- The final head had no review run of its own (CodeRabbit "skipping"), but CodeRabbit answered in its threads at that head. Sourcery did not
  review (quota).
- **The integration-test command was not run at the final head by the lane;** it extended the exemption for documents to comment lines and says so. The
  required check `integration-tests / test` ran at that head and passed, and so did the run on `main`.
- **Tools, the lane's notes:** a build routed to the build server drops `QUARKUS_NATIVE_NATIVE_IMAGE_XMX` and `MAVEN_OPTS`, and the first native build was
  killed; `ci checks wait` lists a neutral "skipping" under `failing_checks`; `wait-for-queue-settle` answers `settle: merged` with
  `pr_state: open`; `sonar read_open_issues` refuses `--analysed-revision` alone; `build_server queue` is unknown to the running daemon.

## Routing and Merge Behavior

One pull request, merged through the merge queue. `main` was merged once before (#1084 to #1086, no conflict).

## Reconciliation Actions

- Row PLAN-26: `shipped`, `pr=1087`, `landing=landings/PLAN-26.md`, `plan_marshall_plan_id=26-final-follow-up`; row, spec and
  charter WS-12 archived.
- Claims of the spec: the three hypotheses `corroborated` (the third for `@PostConstruct` by test, for `@PreDestroy` by the lane's reading); the
  claim on the producer of `Principal` `contradicted`, rescoped by the lane.
- `epic.md`: the last Open Defect retired; hand-over entry for PLAN-26; Decisions; the hand-off notes per consumer in `handoff/`.
- Inbox: `rb-26-final-follow-up-001.md` archived.

## Follow-Ups

- L3-1 to L3-3 and the `claimMappers` message go to the epic `quality-report-2026-12` when this epic closes (`handoff/quality-report-2026-12.md`).
