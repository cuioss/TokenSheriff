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

- 16 plans, all on the `runbook` lane. PLAN-01, 02, 04, 05, 06, 07, 09, 11, 12 and 15 have shipped; PLAN-14 and PLAN-16 run, the other four are staged. A plan is one
  pull request for one topic of one artifact, and numbers its deliverables through all parts.
- The four staged specs were read again on 2027-01-02 at `16778015` where a cited file had changed. The section "Re-Grounding Notes" of a spec counts before its deliverables.
- Order: PLAN-08 and PLAN-13 are free to start as soon as a slot is free. PLAN-13 shares 16 files with PLAN-10. PLAN-03 names whole source
  trees and is emitted beside another plan only on the operator's word. PLAN-10 is held (Watches).
- Size. Files per plan, estimated: PLAN-03 89, PLAN-08 70, PLAN-10 86, PLAN-13 55, PLAN-14 10. PLAN-06 (estimated 67) took 79, PLAN-09
  (estimated 81) took 91. Every spec tells its run to stop at a deliverable boundary before 100 files.
> ↪ Archived to history.md § "Order and sizes of the queue, replaced on 2027-01-02" — the order before PLAN-06 and PLAN-09 landed
> ↪ Archived to history.md § "Queue annotations replaced on 2026-12-30" — the order and sizes before PLAN-05 and PLAN-07 landed
- PLAN-16 comes from no finding: seams a standalone BFF application lacks, on the operator's word of 2027-01-02. It shares most of its files
  with PLAN-10 and never runs beside it. It is emitted on the operator's word only, as PLAN-10 is. Proposed order: before PLAN-10.
- PLAN-10 and PLAN-16 are the only plans whose surface holds main code of the BFF extension, of its deployment module, or `doc/bff/`.
  PLAN-10 is emitted on the operator's word only (Watches). Its part L (deliverables 36 to 38) finishes SC-4, SA-3 and CF-2
  there.
- BF-27 and SE-2 have the same cause in two modules; both are in PLAN-10 (parts D and I) under the one rule
  the operator decided on 2026-12-29: at most half of the total for one caller.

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
- 2026-12-29 — The operator: stage the fix plan with the residue of the two classes (PLAN-11), and emit PLAN-11 and PLAN-05
  next. The eleventh plan goes past the "five to ten" of 2026-12-26 on that word.
- 2026-12-29 — PLAN-11 landed as #1098 (`ca321818`): four of five deliverables, one half of the third dropped because its
  premise was refuted by a booted application. `landings/PLAN-11.md`.
- 2026-12-29 — Inbox `rb-11-quarkus-check-gaps-001.md`: reconciled. Residue folded as notes: PLAN-10 (environment names;
  a test that can fail by chance), every staged spec (how the memory limits reach the build). No file surface added.
- 2026-12-29 — `handle-open`, decided by the orchestrator above the threshold of 90: the limits of CLIENT-41 stay as
  built (93). 32 KiB per string is the size of the largest token the validation module reads
  (`JweDecryptionConfig.java:51`), 128 KiB holds three such tokens and the rest of the answer
  (`ClientConfiguration.java:81, 88`), and both are settings. The entry on `SECURITY.md` is accepted as it is (95). The three
  defects of PLAN-02 are closed (95).
- 2026-12-29 — `handle-open`, answer of the operator on SC-2: keep waiting, and hold PLAN-10 until then. PLAN-04 and PLAN-06
  go before PLAN-10.
- 2026-12-29 — `handle-open`, answer of the operator on the memory limits: fix the cause in plan-marshall. Filed as a finding
  in the inbox of its epic `live-blockers`: `maven run` gets the `--env` option the other build tools have. Until then the
  staged specs keep the in-process command.
- 2026-12-29 — `handle-open`, answer of the operator on SD-7: count both cases (a refused address, a login callback with the
  wrong `state`) as security events, beside the warnings. No staged plan covers it. Follow-up to stage on the operator's word
  after PLAN-05 has landed: a public way to hand a counter to the client engine, the event types, the metrics in the client
  extension, a requirement id and the documents.
- 2026-12-29 — `handle-open`, answer of the operator on `jjwt`: it stays in the BOM. The published test generators need it, and
  the tests of API Sheriff take its version from there. PLAN-03 raises it when a fixed version exists (its default).
- 2026-12-29 — `handle-open`, answer of the operator on BF-5: keep 401 for an anonymous request with another method, answer 405
  with `Allow` where a route is reached. PLAN-10 (deliverable 34 with its note) is written to that.
- 2026-12-29 — `handle-open`, answer of the operator on BF-27 with SE-2: one rule for both stores, stricter than the default of
  the spec. One caller may hold at most half of the total. An explicit bound above that is refused at start, a defaulted one is
  lowered and logged, a total too small to split stays accepted. A step-up counts twice (stored and in flight), so its bound per
  user is at most a quarter of the total. PLAN-10 deliverables 13 and 27 are rewritten to that.
- 2026-12-29 — `handle-open`, answer of the operator on the chores: Dependabot pull request #1050 is merged (`0f1c2327`), issues #358
  and #182 stay open. With this every item of the run is put to the operator.
- 2026-12-30 — PLAN-05 landed as #1100 (`ce47fb3f`) and #1107 (`3ce1238f`) with all 28 deliverables, PLAN-07 as #1106 (`052a659e`)
  with 26 of 34. `landings/PLAN-05.md`, `landings/PLAN-07.md`. `findings-disposition.md`: 228 open, 13 partly, 166 fixed.
- 2026-12-30 — Inbox: `rb-05-client-token-endpoint-and-store-001.md` and `rb-07-quarkus-dev-ui-tests-guides-001.md` reconciled;
  `-002.md` discarded, replaced by `-003.md` (same text with a priority); `-003.md` observed (Open Defects).
- 2026-12-30 — Cleanup. 325 claims of the six staged specs are stamped at `150d7497`; five were contradicted by the landings and
  are corrected in the notes. The memory limits now go through `maven run --env` (plan-marshall 0.1.2369, #1110). #1111 changed
  only `AGENTS.md` (the integration stack, review comments) and touches no claim but line numbers.
- 2026-12-30 — The operator: stage both follow-ups, PLAN-12 (test stack, and the eight deliverables PLAN-07 left out) and PLAN-13
  (client: the residue of PLAN-05 and SD-7), and emit PLAN-12 and PLAN-04 next. The epic has 13 plans on that word.
- 2026-12-30 — Residue folded as notes: `dependabot.yml` into PLAN-03, the cache eviction and the order of the JWE keys into
  PLAN-06, three Javadoc sentences and CLIENT-12 into PLAN-09.
- 2026-12-30 — `handle-open`, answer of the operator on the Dependabot pull requests: merge them now. #1103, #1104, #1108 and #1109 are
  merged (`2ac4e7a3`). PLAN-12, already running, changes the same `package.json` and lock file and takes them over with `main`.
- 2026-12-31 — PLAN-12 landed as #1113 (`faa2117f`), PLAN-04 as #1114 (`656295c9`) and #1115 (`8696934d`). `landings/` has both
  records. `findings-disposition.md`: 169 open, 9 partly, 229 fixed.
- 2026-12-31 — `handle-open`, decided by the orchestrator above the threshold of 90: the watches on Sonar (95; 103 issues read
  on `main`), on host port 1090 (95; dead for both runs that landed today) and on `jjwt` (97; Dependabot alert 146 names no
  fixed version) stay as they are. None of them needs a plan now.
- 2026-12-31 — `handle-open`, answer of the operator on the name `ParsedBearerChallenge`: rename it to `ParsedChallenge` in PLAN-13
  (deliverable 7).
- 2026-12-31 — `handle-open`, answer of the operator on L3-1 of PLAN-12: a fix plan. Staged as PLAN-14 (two deliverables, the proof
  first). `jakarta.ws.rs-api` as a direct dependency of the validation extension is agreed with that answer.
- 2027-01-01 — `handle-open`, answer of the operator on the unstable `BffLoginSpecIT`: into PLAN-14, as deliverable 3. The message
  first, then the cause; no retry.
- 2027-01-01 — `handle-open`, answer of the operator on the `glob` alert 151: into PLAN-14, as deliverable 4. The watch was out of date:
  the override exists, only its version and the lock file are old. With this every item of the run is put to the operator.
- 2027-01-01 — The operator: a small plan that lands all open Dependabot pull requests and fixes the code where needed, emitted after the
  ledger has landed. Staged as PLAN-15. One is open: #1118 (`dsl-json` 2.2.0), red in one test that rests on a defect of 2.1.0.
- 2027-01-01 — PLAN-14 holds three unrelated small topics in one pull request. That is an exception to "one topic of one artifact", made by
  the operator's answers of 2026-12-31 and 2027-01-01. PLAN-13 waits for PLAN-15.
- 2027-01-01 — The operator: PLAN-06 and PLAN-15 run; emit PLAN-09 beside them, "2 files is no problem". The two files shared with PLAN-15
  are `token-sheriff-client/pom.xml` and `TokenResponseAdversarialTest`; one ADR is shared with PLAN-06. This makes three plans in
  flight, once, on that word; the limit of the epic stays 2.
- 2027-01-02 — PLAN-09 landed as #1121 (`61e9f66a`) with all 12 deliverables, PLAN-06 as #1122 (`947c391b`) with all 21. `landings/` has
  both records. `findings-disposition.md`: 121 open, 9 partly, 277 fixed.
- 2027-01-02 — PLAN-09 also repaired the unstable `BffLoginSpecIT`, on the operator's word to its run. Deliverable 3 of PLAN-14 is taken out;
  PLAN-14 now has three deliverables, and the `glob` update is the third.
- 2027-01-02 — Answers of the operator to the run of PLAN-06: a key that names `alg` verifies that algorithm only (VC-6); the key is looked
  up on every cache hit (SA-2); RSA keys have at most 8192 and 32 bits (SD-2); a published private member is only reported (SA-9).
- 2027-01-02 — Cleanup. 217 claims of the five staged specs are stamped at `947c391b`. Those that cite a changed file were read again; the
  others keep their verdict. What #1121 and #1122 did or moved is in the notes of each spec. The remedy for the dead host ports
  is in `AGENTS.md` since #1123.
- 2027-01-02 — `handle-open`, decided by the orchestrator above the threshold of 90: the watches on Sonar (95; 34 issues, and the
  plans left change the modules that hold them) and on `jjwt` (97; alert 146 names no fixed version) stay. The stale sentence on "five
  refresh-path classes" in `AGENTS.md` is carried by PLAN-03, deliverable 21 (96). SC-2 and `SECURITY.md` were decided before.
- 2027-01-02 — `handle-open`, answer of the operator on the gate gap of `TokenEndpointClient` (L3-1 of PLAN-09): into PLAN-13, as
  deliverable 8. With this every item of the run is put to the operator.

- 2027-01-02 — The ledger landed as #1124 (`46ed5913`). #1123 (`81c47275`) had landed before it and corrected `AGENTS.md`: the sentence on
  "five refresh-path classes" and the remedy for the dead host ports. Both notes of PLAN-03 are adjusted.
- 2027-01-02 — PLAN-14 emitted beside PLAN-15, on the operator's word of the same day ("land and emit"). The two share no file.
- 2027-01-02 — The operator: write a spec for the gaps that keep a project such as Audit Notary from being a standalone BFF server, after a
  check of the other orchestrators. Nobody builds them: not this epic, not the three archived ones, not API Sheriff, not Audit Notary. Staged as
  PLAN-16 and not folded into PLAN-10, which is near the size limit, is held, and bars new public API.
- 2027-01-02 — The operator: the documentation belongs to the same task, rewritten from the start README on by the four usages (validate,
  acquire, session, BFF), each linking to its plain or Quarkus module. Added to PLAN-16 as deliverable 6, which makes it six, unsplit on the
  operator's word; the README of the BFF extension is a new document on that word.
- 2027-01-02 — PLAN-15 landed as #1120 (`16778015`) with both deliverables. `landings/PLAN-15.md`. No finding of the report belonged to it.
  The operator had accepted to its run that escaped member names are read as their plain form.
- 2027-01-02 — The `glob` update, deliverable 3 of PLAN-14, landed on its own as #1125 (`accc1c96`) and closed alert 151. PLAN-14 is still running with
  the other two. #1126 raised the organisation's workflows.
- 2027-01-02 — Cleanup. 213 claims of PLAN-03, 08, 10 and 13 are stamped at `16778015`. PLAN-13 takes up the missing check for repeated members of the pushed
  authorization answer and the texts on the hash; PLAN-08 the text of the digits limit. Three file surfaces added to PLAN-13, one to PLAN-08.
- 2027-01-02 — `handle-open`, decided by the orchestrator above the threshold of 90: both leftovers above go into the two plans as notes (93: the same check and
  the same record the plans already work on). The watches on Sonar (95; 34 issues, unchanged) and on `jjwt` (97; no fixed version) stay.

## Open Defects

- L3-1 of PLAN-15 (`landings/PLAN-15.md`), minor: the validation module accepts a JWT header whose JSON is broken inside a member nobody reads. RFC 7515
  section 5.2 asks for completely valid JSON. Older than PLAN-15, and no forged token gets through. For the operator: a check in PLAN-08, or leave it.
  [keep: open_item — waits for the operator's answer]

> ↪ Archived to history.md § "Defects staged as PLAN-12 on 2026-12-30" — both are deliverables 1 to 3 of PLAN-12

- `SECURITY.md` (PLAN-03) is a new file in the repository root. The surface reader cannot resolve a bare file name that
  does not exist yet, so the entry is reported `unresolved` and takes no part in the overlap check. No other plan names
  the file. [decided 2026-12-29: accepted as it is; closes when PLAN-03 lands]
> ↪ Archived to history.md § "Defects closed by PLAN-11 on 2026-12-29" — L3-1 to L3-3 are fixed by #1098

> ↪ Archived to history.md § "Landing messages without a token figure, PLAN-04 and PLAN-12 among them" — the lane does not observe the figure; nothing else is missing
> ↪ Archived to history.md § "Defect staged as PLAN-14 on 2026-12-31" — L3-1 of PLAN-12 is the subject of PLAN-14

> ↪ Archived to history.md § "Defect taken into PLAN-14 on 2027-01-01" — the unstable `BffLoginSpecIT` was fixed by #1121 (PLAN-09), so PLAN-14 no longer holds it

> ↪ Archived to history.md § "Defect taken into PLAN-13 on 2027-01-02" — the gate gap of `TokenEndpointClient` is deliverable 8 of PLAN-13

## Watches

> ↪ Archived to history.md § "Watches settled at the cleanup of 2026-12-27" — SA-1 has landed, `client-framework-aspects` is closed, and the report copy is on `main`

- SC-2 is not staged in this epic; the operator decides on it. PLAN-10 and PLAN-16 are the only plans whose surface holds main code of
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`, of its deployment module, or `doc/bff/`: ask the operator before either is
  emitted — re-check at every `next`.
  [decided 2026-12-29: keep waiting, PLAN-10 is held; see Decisions]
  [keep: open_item — SC-2 is still open, and the watch gates the emission of PLAN-10]
- Sonar: 34 issues are open on `main` at `16778015` (read 2027-01-02; 103 on 2026-12-31): 19 in the client, 6 in the session module, 9 in
  the Quarkus extensions, none in `token-sheriff-validation`. 26 of them are `java:S7467`. Every spec tells its run to fix the ones in the files it changes. After the
  last plan of a module has landed, read what is left and stage a small plan for it, or record why it stays — re-check at every
  landing. [decided 2027-01-02: keep watching; see Decisions]
> ↪ Archived to history.md § "Watch on the host ports, settled on 2027-01-02" — cause and remedy are known, local runs start again
- Not work of a plan, decided by the operator on 2026-12-29: issues #358 (done by #375, no Java file on `main` names the
  adapter or `HttpServletRequest`) and #182 (a limit of the IDE, names the old prefix `sheriff.oauth.*`) stay open on GitHub.
  Do not ask again.
- Dependabot alert 146 (`jjwt-impl` up to 0.13.0, high): no fixed version existed on 2026-12-27. PLAN-03 raises it if
  one exists when it starts — re-check at every `next`. Last read 2027-01-02: the alert names no fixed version.
  [decided 2027-01-02: keep watching; see Decisions]
> ↪ Archived to history.md § "Memory limits of the native build, settled on 2026-12-30" — `maven run --env` exists; runbook and specs name it
> ↪ Archived to history.md § "Watch taken into PLAN-14 on 2027-01-01" — the `glob` alert 151 is deliverable 3 of PLAN-14

<!-- condensed: history.md -->
