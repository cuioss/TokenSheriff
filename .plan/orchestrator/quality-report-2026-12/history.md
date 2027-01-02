# History of the epic quality-report-2026-12

> Append-only. Text that left `epic.md` because its subject is closed, verbatim, under the heading its pointer names.

## Watches settled at the cleanup of 2026-12-27

Moved from `epic.md` § Watches on 2026-12-27. SA-1 landed with #1069, #1073, #1074 and #1078; the epic
`client-framework-aspects` was closed and archived on 2026-12-27 and the operator confirmed the order of the two epics
in this epic on the same day; the ledger landed with #1076 and #1089, so `source-report/` is on `main`.

- SA-1 belongs to `client-framework-aspects`. Its PLAN-22 (first part, with VC-17) landed as #1069 on 2026-12-26. Its
  PLAN-23 (second part) is emitted there and its PLAN-24 is staged. While one of them is in flight, the disjointness gate
  compares every candidate of this epic with it. The specs here were grounded at `04ecda64`, before #1069: a plan of
  WS-01 checks its claims about `TokenHeaderValidator` and `expected-token-type` at the start — re-check at every `next`.
- Order of the two epics, reported and not yet confirmed here. The orchestrator of `client-framework-aspects` wrote to
  this epic's inbox (`client-framework-aspects-001.md`, 2026-12-26) that the operator said in that session: "we will
  only start quality epic plans if this epic is closed". Until the operator says otherwise in this epic, record no plan
  of this epic as launched or running and emit no further one before `client-framework-aspects` is closed. PLAN-01 and
  PLAN-02 stay emitted and unlaunched. Its PLAN-23 and PLAN-24 change `token-sheriff-validation/`, the validation
  extension, the BFF extension and their documents: ground the specs of this epic again after both have landed —
  re-check at every `next`.
- The report copy in `source-report/` is on `main` only after the next ledger landing; the operator asks for a landing.
  A lane reads the report at the ledger-worktree path its spec names — re-check when the ledger has landed (the specs
  may then name the path on `main`).

<!-- condense-generation: 1 -->
# Epic: Quality report of December 2026: remediation of the findings

slug: quality-report-2026-12

> Hand-written narrative for one epic under `.plan/orchestrator/quality-report-2026-12/`. The layout and
> authority contract live in the central standard, `persona-plan-orchestrator/standards/orchestration-model.md`.
> The ledger JSON files (`status.json`, the `queue/{PLAN-ID}.json` rows) and `resume_anchor.md` are the machine
> authority; any statement here that conflicts with them is stale prose.
>
> START HERE and the Ordered Queue are not in this file. They live in the generated, git-tracked `queue-view.md`
> next to it. `queue-view.md` is never hand-edited. A merge conflict in it is never merged by hand: merge the source
> files, run `python3 .plan/execute-script.py plan-marshall:plan-orchestrator:orchestrator regenerate-view --slug quality-report-2026-12`
> on the merged tree, and `git add` the result.

## Vision

The quality report of December 2026 reviewed the whole repository at `ea244474`: production code, tests, documents,
build and workflows. It has 410 findings: 1 critical, 59 major, 281 minor and 69 for information. This epic brings every
finding to an end state: fixed in a pull request that names its id, shown to be fixed or wrong at HEAD, or recorded as
needing no action. It is too large for one plan because the findings lie in every module and many of them change what a
validator, a login or a session accepts.

The report is kept unchanged in `source-report/` (twelve files, moved from `doc/quality-report/` when the epic was opened).
`findings-disposition.md` says for every finding where it went. The epic is done when no finding of that file is open
and no plan is in the queue.

Rules of the epic, set by the operator on 2026-12-25:

- Parallelization 2: at most two plans of this epic are in flight.
- Plan profile `default`: every finding that still holds is owned by a staged plan.
- Size of a plan, set by the operator on 2026-12-26: five to ten plans for the whole epic, cut by topic and artifact. The
  limit of a plan is one pull request of at most 100 changed files (the review limit of CodeRabbit), not a number of
  deliverables.
- Plans are launched with `/land-spec <spec>` (queue lane `runbook`), without an effort argument since the operator's
  word of 2026-12-26. The spec path is the one in the ledger worktree,
  `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/`, because the copy on `main` is
  older until the ledger is landed.

## Queue annotations

- 10 plans, all on the `runbook` lane. PLAN-01 and PLAN-02 have shipped; PLAN-03 to PLAN-10 are staged with 230
  deliverables. A plan is one pull request for one topic of one artifact. Its spec lists parts, one per topic, and numbers
  the deliverables through all parts.
- Every staged spec was read again at `3d3ae043` on 2026-12-29 where a cited file had changed. Its section "Re-Grounding
  Notes" corrects its deliverables; where a note and a deliverable differ, the note counts.
- Order. PLAN-03 (build, benchmarks, release) names whole source trees, shares 6 to 39 files with every other plan and is
  emitted beside another plan only on the operator's word. PLAN-04 and PLAN-06 are the code plans of the validation library
  and share 32 files; PLAN-05 is the second code plan of the client; PLAN-07 holds the tests and guides of the extension.
  PLAN-08 follows PLAN-04 and PLAN-06, PLAN-09 follows PLAN-05. PLAN-10 has its dependencies.
- PLAN-05 has a part G since 2026-12-29 (deliverables 25 to 28): the former part F of PLAN-01.
- Size. Files per plan, estimated from the declared surface: PLAN-03 89, PLAN-04 76, PLAN-05 76, PLAN-06 67, PLAN-07 95,
  PLAN-08 70, PLAN-09 81, PLAN-10 86. PLAN-01 was estimated at 71 and stopped at 98 without its last part; PLAN-02 was
  estimated at 80 and took 124 in two pull requests. Expect PLAN-03, PLAN-07 and PLAN-10 to need a second one. Every spec
  tells its run to stop at a deliverable boundary before 100 files.
- PLAN-10 is the only plan whose surface holds main code of the BFF extension, of its deployment module, or `doc/bff/`.
  It is emitted on the operator's word only (Watches). Its part L (deliverables 36 to 38) finishes SC-4, SA-3 and CF-2
  there.
- BF-27 and SE-2 have the same cause in two modules; both are in PLAN-10 (parts D and I), and the operator decides the
  rule once (`open-decisions.md`).

## Decisions

- 2026-12-25 — Epic opened on the operator's word ("create a new epic basing on doc/quality-report"). Slug
  `quality-report-2026-12`, because the archived epic of the earlier review holds `quality-report`.
- 2026-12-25 — The report moved as the first step, as the operator asked: copied byte-identical to `source-report/`
  (ledger commit `3cc9b2ce`), and removed from `doc/` by pull request #1068. Precedent: #827 did the same for the earlier
  report. The two halves reach `main` separately: the removal with #1068, the copy with the next ledger landing.
- 2026-12-25 — Parallelization 2 (stated by the operator in the invocation), plan profile `default` (the operator's
  answer; `consolidating` was the alternative).
- 2026-12-25 — Not staged in this epic: SA-1 and VC-17, which the epic `client-framework-aspects` owns (its PLAN-22 for
  the first part, its open defect for the second; the operator said SA-1 is being worked on), and SC-2, on which the
  operator decides (see Watches).
- 2026-12-26 — Five workstreams, cut by artifact: WS-01 validation, WS-02 client, WS-03 session-bff,
  WS-04 quarkus-validation-extension, WS-05 build-benchmark-repo.
- 2026-12-25 — The findings were re-grounded at `04ecda64` and the deliverables drafted by eight read-only leaves, one
  per slice of a module, instead of the single envelope the `decompose` workflow names: the report is about 1 MB and one leaf
  cannot hold it. The leaves wrote drafts outside the ledger; the orchestrator checked them and wrote every ledger file.

- 2026-12-26 — 364 findings are owned by a plan (353 open, 11 partly fixed), 43 were found fixed on `main` at `04ecda64` (the critical QK-1 among them, by #1054), none needs no
  action, 3 are not staged here. `findings-disposition.md` has the row for each.
- 2026-12-26 — Cut of the plans, on the operator's word ("way too many plans", "repack by topic / artifact", "max 5-10
  plans", "the limit is the 100 file limit by CodeRabbit"): a first cut of 74 plans with at most five deliverables each
  was replaced before any of its plans was launched. Ten plans carry the same deliverables, 12 to 38 per plan. The scope
  guard of about six deliverables per spec is not applied in this epic; the operator's limit is the size of the pull
  request.
- 2026-12-26 — The rows and specs of the first cut were removed, not marked superseded, as the operator said. No queue
  verb removes a staged row, so the 74 row files and specs were removed with `git rm`; the first cut stays in the
  history of the ledger branch (`c64a33c9`). Its two emitted commands (old PLAN-01 and PLAN-02) were never launched.
- 2026-12-26 — Three findings of other modules need a change in the BFF extension (SC-4, SA-3, CF-2). Their BFF side is
  part L of PLAN-10, so that one plan owns that extension. SC-4 has its own deliverable there (PLAN-10 #36); SC-5 stays
  in PLAN-02.
- 2026-12-26 — The choices a finding leaves to the operator are in `open-decisions.md`, each with the default the spec
  is written to. They are not asked one by one before staging; a spec is changed when the operator chooses otherwise.
- 2026-12-26 — Wording shared by DV-28 and VS-29 (RFC 7519 "requires"): PLAN-04 (part G) edits the Javadoc, the log text
  and its catalogue row, PLAN-08 (part F) the other documents.
- 2026-12-26 — #1068 merged as `185da3d8`: `doc/quality-report/` is off `main`. The epic `client-framework-aspects` was
  told through its inbox (`quality-report-2026-12-001.md`), because its PLAN-22 cites the old path.
- 2026-12-27 — The operator in this epic: "we are now closing client-framework-aspects. Before we start in this epoc:
  Cleanup the epic / plans, land and emit the first two plans to start". The rule of 2026-12-26 (no plan of this epic
  before that epic is closed) is thereby confirmed here and met: that epic was closed and archived on 2026-12-27.
- 2026-12-27 — Cleanup, corpus pass. Ten read-only leaves read the 526 claims of the ten specs against `a0e00357`
  (the 75 verify-first clauses are instructions and get no verdict): 441 hold, 58 cannot be settled by reading, 27 were
  refuted. Every refuted claim is corrected in its spec (`rescoped: yes`), so none blocks. `main` then moved to
  `11b6a0e1` (#1091: five files, one line each, "cui-http 3.2" to "3.4" and the README of the validation module); the
  orchestrator read that change, found no claim touched, and stamped the verdicts at `11b6a0e1`. The leaves wrote their
  results to a temporary directory outside the ledger; the orchestrator wrote every ledger file. Four leaves reported
  that a recursive search also printed lines of files under `.plan/`; none used them.
- 2026-12-27 — What `main` has overtaken: SC-5 (PLAN-02 #20) and VS-14 are fixed; nine findings are partly done (BT-19,
  QK-6, QK-11, QK-21, DV-20, VC-24, VS-10, SX-5, TB-3). `findings-disposition.md` has the rows: 342 open, 20 partly, 45
  fixed. `token-sheriff-validation` is Java 21 again (#1083), which every spec that touches it now says. One deliverable
  was changed in place (PLAN-08 #25: the Java 21 part of VC-24 needs no change).
- 2026-12-27 — New choices for the operator, in `open-decisions.md`: BF-5 (PLAN-10 #34: keep 401 for an anonymous request
  with another method, the report's baseline was wrong there) and the `jjwt` entry of the BOM (PLAN-03).
- 2026-12-27 — Inbox `client-framework-aspects-001.md`: observed. The rule it reported is confirmed and met (above).
- 2026-12-27 — Inbox `cui-http-3-4-gateway-contract-001.md`: folded into PLAN-04 (deliverables 2, 5 and 9) and PLAN-05
  (deliverables 5 and 18). cui-http 3.4 is on `main` since #1088; its deadline and its sanitised failure text were
  checked in the released jar. No file surface added. CL-2 keeps the client's own deadline; replacing it by the
  library's is the operator's choice and in no plan.
- 2026-12-27 — Inbox `client-framework-aspects-002.md` (the epic is closed; ten open items handed over by the operator):
  folded. Items 1 and 2 (the start check for injected tokens in `TokenSheriffProcessor`) are notes of PLAN-02, which
  changes that processor; item 3 (`null` entry in `claimMappers`) is a note of PLAN-04 #11; item 4 (the rule for an
  exempt bean class written four times) is a note of PLAN-10; item 5 (Dependabot alert 146, `jjwt`) is a note of PLAN-03
  and a row of `open-decisions.md`; item 6 (49 open Sonar code smells) is a note in all ten specs: a plan fixes the ones
  in the files it changes. Items 7 to 9 are not work of a plan (Watches). Item 10 (SC-2) is unchanged. No file surface
  added: each note is about files its plan already declares.
- 2026-12-29 — PLAN-01 landed as #1095 (`b3afb108`) with 18 of 22 deliverables, PLAN-02 as #1094 (`e0f5e886`) and #1096
  (`3d3ae043`) with every deliverable. `landings/` has both records. `findings-disposition.md`: 290 open, 18 partly, 99
  fixed.
- 2026-12-29 — Part F of PLAN-01 (CF-12, SB-8, TF-11, CF-11, CF-26) is folded into PLAN-05 as part G, not staged as a plan
  of its own: same component, four deliverables, about 14 more files.
- 2026-12-29 — Answers of the operator to the run of PLAN-02, as its message gives them: drop the vendor headers for the
  client address (QK-8); refuse the start on an unknown key (QK-12); correct the texts on relaxed TLS (TQ-19); judge the
  DPoP scheme in the library, and refuse a bound token sent as `Bearer` at once (SA-4); a `__Host-` cookie name and the
  refusal of cross-site requests (SC-1); `getClaim` returns JSON values (QK-16); problem documents (DV-7). The public
  origin is an optional setting (QK-13).
- 2026-12-29 — PLAN-01 was built to every default of `open-decisions.md`; its run asked no question.
- 2026-12-29 — Cleanup. 423 claims of PLAN-03 to PLAN-10 are stamped at `3d3ae043`. The 124 that cite a file changed by the
  three merges, or came with part G, were read by read-only leaves; the other 299 keep their verdict, because no cited file
  changed.

## Open Defects

- `SECURITY.md` (PLAN-03) is a new file in the repository root. The surface reader cannot resolve a bare file name that
  does not exist yet, so the entry is reported `unresolved` and takes no part in the overlap check. No other plan names
  the file.
- Three major defects of PLAN-02 are on `main`, found by reading on 2026-12-29 and not yet reproduced by a test
  (`landings/PLAN-02.md`, Layer 3). No plan owns them; a fix plan needs the operator's word.
  - L3-1: a sub-resource with `@BearerAuth` that an inherited locator creates with `new` passes the build and answers
    without a token (`BearerAuthEnforcement.java:285`).
  - L3-2: a class with `@BearerAuth` that overrides a method of a generic superclass does not build
    (`BearerAuthEnforcement.java:190`, `:415`).
  - L3-3: a setting with a dash given only in a `.env` file stops the start as an unknown property
    (`ConfigurationGuard.java:156`, `:179`).
  - The smaller residue of the same two classes is in the "Minors" table of that record and belongs to the same fix.
- Landing facts incomplete: `rb-01-client-login-flow-001.md` and `rb-02-quarkus-request-handling-001.md` give `total_tokens`
  as `unknown`. The runbook lane does not observe the figure, so it cannot be supplied later.

## Watches

> ↪ Archived to history.md § "Watches settled at the cleanup of 2026-12-27" — SA-1 has landed, `client-framework-aspects` is closed, and the report copy is on `main`

- SC-2 is not staged in this epic; the operator decides on it. PLAN-10 is the only plan whose surface holds main code of
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`, of its deployment module, or `doc/bff/`: ask the operator before it is
  emitted — re-check at every `next`.
  [keep: open_item — the operator has not decided on SC-2, and the watch gates the emission of PLAN-10]
- Sonar, handed over on 2026-12-27: 49 code smells were open on `main`. Every spec tells its run to fix the ones in the
  files it changes. After the last plan of a module has landed, read what is left and stage a small plan for it, or
  record why it stays — re-check at every landing.
- For the operator, not work of a plan (handed over on 2026-12-27): issue #358 is done by #375 and can be closed after
  one check; issue #182 names the old prefix `sheriff.oauth.*` and is a limit of the IDE, update or close it; the
  Dependabot pull request #1050 (`eslint-plugin-unicorn`, development only) is open and mergeable, merge or close it.
- Dependabot alert 146 (`jjwt-impl` up to 0.13.0, high): no fixed version existed on 2026-12-27. PLAN-03 raises it if
  one exists when it starts — re-check at every `next`.
<!-- end-condense-generation: 1 -->

## Defects closed by PLAN-11 on 2026-12-29

- Closed on 2026-12-29: the three major defects of PLAN-02 (L3-1 inherited locator, L3-2 generic supertypes, L3-3 names from a
  `.env` file) are fixed by #1098 (`ca321818`: `BeanClassFiles`, `BeanMethodSignatures`, `ConfigurationGuard.check`).
  `landings/PLAN-11.md` has the record and the minors that stay.

## Queue annotations replaced on 2026-12-30

- 11 plans, all on the `runbook` lane. PLAN-01, PLAN-02 and PLAN-11 have shipped, PLAN-05 is running, the other seven are
  staged. A plan is one pull request for one topic of one artifact. Its spec lists parts, one per topic, and numbers
  the deliverables through all parts.
- Every staged spec was read again on 2026-12-29 at `3d3ae043` and at `ca321818` where a cited file had changed. Its section "Re-Grounding
  Notes" corrects its deliverables; where a note and a deliverable differ, the note counts.
- Order. PLAN-03 (build, benchmarks, release) names whole source trees, shares 6 to 39 files with every other plan and is
  emitted beside another plan only on the operator's word. PLAN-04 and PLAN-06 are the code plans of the validation library
  and share 32 files; PLAN-05 is the second code plan of the client; PLAN-07 holds the tests and guides of the extension.
  PLAN-08 follows PLAN-04 and PLAN-06, PLAN-09 follows PLAN-05. PLAN-10 has its dependencies.
- PLAN-05 has a part G since 2026-12-29 (deliverables 25 to 28): the former part F of PLAN-01. Its run splits: #1100 holds
  parts A to E (deliverables 1 to 20), a second pull request follows with F and G. It files one landing after the second.
- Size. Files per plan, estimated from the declared surface: PLAN-03 89, PLAN-04 76, PLAN-05 76, PLAN-06 67, PLAN-07 95,
  PLAN-08 70, PLAN-09 81, PLAN-10 86. PLAN-01 was estimated at 71 and stopped at 98 without its last part; PLAN-02 was
  estimated at 80 and took 124 in two pull requests. Expect PLAN-03, PLAN-07 and PLAN-10 to need a second one. Every spec
  tells its run to stop at a deliverable boundary before 100 files.

## Defects staged as PLAN-12 on 2026-12-30

- `start-integration-container.sh`, confirmed on `main` on 2026-12-30, high priority as the message says: a dead host port is
  reported as a Keycloak that did not start, and a failed start leaves the containers running. No staged plan owns the file.
- `e-2-e-playwright/utils/test-logger.js:144` (`landings/PLAN-07.md` L3-1): a failed screenshot before a test fails the test
  and can drop a pull request out of the merge queue. No staged plan owns the file.

## Memory limits of the native build, settled on 2026-12-30

- The runbook (`land-spec`) and `AGENTS.md` say to give the memory limits of the native build in the environment of the
  call. They do not reach a routed build, so the kernel kills it. The staged specs carry the way that works; the runbook
  itself (`land-spec/references/builds.md` since #1099) is a file of the repository and has copies in other repositories.
  [decided 2026-12-29: fixed at the cause, in plan-marshall; see Decisions. When `maven run --env` exists, change the notes of the
  staged specs and the runbook]

## Landing messages without a token figure, PLAN-04 and PLAN-12 among them

- Closed: two landing messages carry no token figure; the lane does not observe it
  (`history.md:181-182`). The same holds for the two messages of 2026-12-31 (`rb-12-test-stack-and-guides-001.md`,
  `rb-04-validation-key-loading-and-configuration-001.md`): a recurrence, nothing else is missing.

## Defect staged as PLAN-14 on 2026-12-31

- L3-1 of PLAN-12 (major, `landings/PLAN-12.md`): `jakarta.ws.rs-api` came with the removed `quarkus-hibernate-validator`.
  `token-sheriff-validation-quarkus` registers two JAX-RS classes unconditionally and has RESTEasy only as optional. Whether an
  application without a REST stack fails is not shown; it needs a build. No plan owns it; a fix plan on the operator's word.
  [keep: open_item — not fixed, no plan owns it]

## Defect taken into PLAN-14 on 2027-01-01

- `BffLoginSpecIT.shouldStartLoginAtIdentityProvider` failed once on #1114 and once in the merge queue of #1115 (Keycloak
  answered the credential submit with 200 instead of 302). The cause is not read. No plan owns it.

## Watch taken into PLAN-14 on 2027-01-01

- `glob` below 15.0.14 in the deployment module of the validation extension (Dependabot alert 151, low): its update run is red on
  `main`, because Dependabot's path would downgrade `babel-jest`. It needs a newer `babel-jest` or an override — re-check at every
  `next`.

## Choices of the plans that have shipped, moved on 2027-01-02

From `open-decisions.md`, unchanged. Each plan was built to the default or to the answer its landing record names.

### PLAN-04 validation-key-loading-and-configuration

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| B | VS-1, VS-33 | Deadline derived from the existing timeouts | a new setting |
| B | VS-4 | Each loader owns its executor; the public `getScheduledExecutorService` and `isOwnsExecutor` change meaning | reference counting |
| C | VS-3, VS-7 | Refuse a second `build()` and a duplicate issuer identifier (new refusals) | warn only |
| C | SD-1 | Fixed limit on waiters, no new API | configurable wait and limit, own event, 503 with Retry-After |
| C | SX-6 | WARN above 300 s clock skew | refuse above a bound |
| C | VS-8 | 256 KB for file and string key sets | pass the validator's `ParserConfig` through |
| D | SD-6 | Document only | an off-by-default setting that refuses unresolvable names behind a proxy |
| D | VS-22 | Include the fields in `equals` | remove the generated `equals` |
| D | VS-21 | Refuse the second endpoint call | last call wins |
| F | VS-5 | A new default method on the public `ClaimMapper` SPI | another design |
| F | SX-12 | WARN when a standard mapper is replaced | refuse |
| F | VS-16 | Drop `null` scope entries and split at spaces | reject both |
| H | DV-21 | Move TokenSheriff-200 to the WARN range, so the identifier changes | keep it and note the real level |
| H | VS-9 | Drop claims from `toString` of the content classes | narrow the threat model statement |
| I | VS-23 | An absent claim counts as an empty list, so `providesX(empty)` turns from false to true | keep, and align the other method |

### PLAN-05 client-token-endpoint-and-store

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | CL-1 | Change the public `TokenEndpointClient.requestToken` signature | a preferred overload (ADR-0006 rules it out) |
| B | CL-11 | Keep the header `typ` as `JWT` | `client-authentication+jwt` |
| B | CL-24 | State in the Javadoc that the mTLS binding is not checked | compare `cnf.x5t#S256` |
| C | SB-5 | Started logins: document sticky routing | an export/restore API |
| C | SB-6 | `dpop_jkt`: document as not sent | implement |
| D | CL-3 | A new public accessor in `token-sheriff-validation` for the verified algorithm of an encrypted ID token | another source of the algorithm |
| D | CL-3 | Ed448: refuse with a message that names the algorithm | compute it (may need a dependency) |
| D | CL-20 | Check `at_hash` on refresh | record the exception in CLIENT-21 |
| E | CL-7 | Document that the caller removes ended sessions | give the default store a bound and a maximum age |
| F | CL-12 | Fix the parsing only | also an optional accessor (new public API) |
| F | CL-13 | Retry once on the userinfo nonce | document the limit |
| G | CF-11 | Read `DPoP` challenges (moved from PLAN-01) | state the limit |
| G | CF-12 | Refuse an empty challenge in the `verify` methods, which changes CLIENT-34 (moved from PLAN-01) | keep |

### PLAN-06 validation-keys-dpop-jwe

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | VC-1 | Short EC coordinates stay accepted; a coordinate that does not fit the curve is a typed refusal | refuse short coordinates too |
| B | SD-2 | Upper limits for RSA keys: 8192-bit modulus, 32-bit exponent; they also apply to key set keys | other limits |
| C | SA-5 | Document the reach of the replay store | a public interface for a shared store |
| D | SA-8 | Document only | a require-encryption setting |
| D | VC-21, SA-7 | New refusals of padded tokens and of small decryption keys; an application with such a key no longer starts | warn only |
| E | VC-6 | Require the exact algorithm when the JWK names `alg` | keep the RSA family rule (deliberate since #531, two tests pin it) and record it in an ADR |
| E | SA-9 | A key set that publishes a private member: warn only | also skip the key |
| E | VC-8 | The public record `JwkKey` gets `use` and `key_ops`; its constructor changes | — |
| F | SA-2 | Check the key on every cache hit; needs a non-fetching default method on the public `JwksLoader` | drop cache entries on a key set change; or keep and document |

### PLAN-07 quarkus-dev-ui-tests-guides

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| H | QK-28 | Keep `quarkus-hibernate-validator` and `quarkus-config-yaml` and document why | remove the validator, keep YAML (the drafting pass would recommend this); consumers get both transitively today |
| H | QK-29 | Extension status `preview` | `stable` |
| I | SX-15 | Keep the Dependabot compose allow list, update digests by hand | widen the allow list beyond Keycloak |

### PLAN-09 client-tests-documents-javadoc

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | TL-4 | Add four classes to the CI coverage gate and change its guard test | state the exclusion in ADR-0003 |

## Watch on the host ports, settled on 2027-01-02

- Host port 1090 of the build machine: the session of PLAN-07 found it dead on 2026-12-30 beside a healthy Keycloak container. The
  orchestrator's own read the same evening proves nothing, because no stack was running. Check it with the stack up (`AGENTS.md`,
  One Integration Stack per Machine); if it is dead, Rancher Desktop or WSL needs a restart. Closes with the first local
  integration run that starts. Still dead for the runs of PLAN-12 and PLAN-04 (2026-12-31, ports 1090 and 1443); neither had a
  local integration run.
  [keep: open_item — the port fault of the build machine is still there]
  [decided 2026-12-31: keep watching; see Decisions]
- Settled: local integration runs start again (PLAN-09 at `7ed4e483`, PLAN-15 at `37f3ad69`). The cause is known: when a stack is stopped,
  a DNAT rule for its port can stay in the `nat` table of `dockerd` (distribution `rancher-desktop`), and the port is dead. A restart
  of Rancher Desktop helps until the next stop; deleting the stale rule helps at once. PLAN-03 puts that into `AGENTS.md`.

## Order and sizes of the queue, replaced on 2027-01-02

- Order, on the operator's word of 2026-12-30: PLAN-12 and PLAN-04 next; both have shipped. PLAN-06 is free to start, PLAN-08
  follows it. PLAN-09 and PLAN-13 share about 40 files and never run together; PLAN-13 and PLAN-10 share 16. PLAN-03 names whole
  source trees and is emitted beside another plan only on the operator's word.
- Size. Files per plan, estimated: PLAN-03 89, PLAN-06 67, PLAN-08 70, PLAN-09 81, PLAN-10 86, PLAN-13 50, PLAN-14 13, PLAN-15 5. PLAN-04 (estimated 76)
  needed 143 in two pull requests. Every spec tells its run to stop at a deliverable boundary before 100 files.

## Defect taken into PLAN-13 on 2027-01-02

- L3-1 of PLAN-09 (`landings/PLAN-09.md`), major, a gap in a test gate and no fault of the product: `TokenEndpointClient` is exempted from the
  coverage gate of the refresh path because it "decides nothing about a refresh" (`RefreshPathCoverageGuardTest.java:89-90`,
  `token-sheriff-client/pom.xml:343-347`). It decides whether a refresh counts as rejected, refused for its scope, or already redeemed
  (`TokenEndpointClient.java:311-330, 574-597`). Owned by PLAN-13, deliverable 8, on the operator's word.
