# Landing Analysis: PLAN-01 — ADR-0033, session and BFF layers above the engine

epic: client-framework-aspects
workstream: WS-01
pr: #983 (https://github.com/cuioss/TokenSheriff/pull/983), merged through the merge queue as `b30fb088`

> Landing record for one shipped plan. Lives at `landings/PLAN-01.md`. Written by the
> `analyze` verb after verifying claims against ground truth (actual code, artifacts,
> PR state) — a pasted claim is a lead, never a fact.

Source: inbox message `plan-01-adr-session-and-bff-modules-006.md` (kind `landing`), drained 2026-12-09, with five
`candidate-lesson` messages (`-001`..`-005`) from the same sender.
Lane facts as sent: 2 of 2 deliverables (the outline merged the Quarkus comparison into the ADR, so the lane counts two
where the spec lists three), `claude-sonnet-5-5` at effort `medium`, 16,435,144 tokens, 10,427 s wall clock, plugin
0.1.2253. Functional review 2 met / 0 residuals / 0 not met / 0 unevidenced; code review 0 blocking, 3 advisory, 3 rules
cited. `sonar-roundtrip` was recorded `skipped` on the operator's selection (the docs-only PR is path-filtered out of
`build / sonar-build`, so Sonar holds no analysis of #983), so `sonar_open_new_issues` is `unknown` and the landing check
reports `complete: false` with the single missing key `sonar_open_new_issues`.

## Deliverable Fidelity vs Spec

Checked against the merge commit's diff (6 files, +553 / −16), read through `git show --stat b30fb088`; the leaf read
`git diff 8acd9d22 b30fb088`. The diff touches only `doc/`: no `src/`, no `pom.xml`.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. ADR-0033 with twelve decisions | shipped-as-specified, with defects in the text (L3-1..L3-9) | `doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc` (+497); Q1..Q12 keep the spec's order and titles, each with Decision, Rationale and Rejected alternatives; Q8 is retitled "CSRF model and logout proof"; Q12 carries the accepted cost, five measurable split-out triggers and five binding mitigations; `doc/adr/0001-….adoc:65` carries the Risks cross-reference |
| 2. Quarkus OIDC comparison | shipped-modified: merged into the ADR as a section; native-image row delivered as "Unverified" (L2-2) | ADR § "Quarkus OIDC comparison" cites file and line range at the Quarkus 3.40.1 tag, the version `cui-quarkus-parent` 1.7.7 pins |
| 3. Scope statements updated | shipped-as-specified, with wording left in five documents outside the four named (L2-3) | `doc/README.adoc`, `doc/client/README.adoc`, `doc/client/architecture.adoc` (+51), `doc/client/threat-model.adoc`; the "We do not build a BFF here" sentence no longer appears anywhere under `doc/` |

## Three-Layer Analysis

The landing was read on three layers — the spec, the deliverable trace, and the merged text — by one read-only leaf
(`execution-context-level-3`, resolved on `orchestrator.analyze`), and the orchestrator re-read the points below at their
`file:line` against `b30fb088` before writing them here. The reading is **by reading, no build, no asciidoctor, no test, no
write**: what only a run or a closed source could show is tagged `not shown by reading`. For a documentation-only landing,
layer 3 means contradictions inside the ADR, decisions that do not follow from their stated evidence, claims the repository
contradicts, broken cross-references and a security reading of the decided guards.

- **Dispatch:** one read-only leaf per landing — reason: the landing is a 497-line decision record whose twelve decisions
  drive nine staged plans, so each claim in it has to be tested against the repository, and this read shares no context
  with PLAN-18's or PLAN-19's.
- **Verdict:** layer 1 findings (1 major, 3 minor, 3 not shown by reading); layer 2 findings (4 minor, 1 not shown by
  reading); layer 3 findings (1 major, 9 minor, 3 not shown by reading).
- **Points the orchestrator re-read at `b30fb088`:** ADR § Q3 (`:211-218`), Q4 (`:226-230`), Q8 (`:289-304`), Q10
  (`:344-348`), the header paragraph naming CLIENT-31 to CLIENT-33 as taken (`:168-173`); a grep of the whole ADR for
  "pending" (no pending-login cookie or browser binding appears anywhere); `doc/client/requirements.adoc:127-135`
  (CLIENT-5), `:806-872` (CLIENT-31, -32, -33 headings); `doc/LogMessages.adoc:22-29`; `doc/adr/0001-….adoc:65`;
  `git show --stat`. **Not re-read, so recorded as the leaf's reading only:** every Quarkus line citation (the Quarkus
  source is not available locally), every consumer fact (API Sheriff and Audit Notary figures and ADR numbers), the xref
  target and anchor walk, the `TokenLifecycleManager` / `TokenStore` / `PrivateKeyJwtAuth` code cross-checks behind Q2, Q5
  and Q9, and the `~/.m2` read of `cui-quarkus-parent` 1.7.7.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | "This is the rule CLIENT-33 (PLAN-04) implements", "Pending-login defaults (CLIENT-31, PLAN-03)", "CLIENT-31 to CLIENT-35 belong to PLAN-02 to PLAN-04" | checked | refutes | at `8acd9d22` `doc/client/requirements.adoc` already holds CLIENT-31 (`:808`, multi-challenge parsing), CLIENT-32 (`:847`, PEM loading), CLIENT-33 (`:871`, publishable JWK), all from PLAN-18 (#980); the highest id is CLIENT-33 (re-read). **Major, spec flaw**: the ADR corrected it (`:171-173`), but the staged specs PLAN-02, -03, -04, -06, -07, -08, -09 and charters WS-01, WS-02 still carry the old ids. CLIENT-34 and CLIENT-35 are still free |
| L1-2 | Q12 trigger "3 or more releases in which only session/BFF code changed (check with `git log -- <module dirs>` between tags)" | checked | refutes | a path-filtered log shows the matching commits and hides an engine commit in the same release, so it cannot prove "only". The ADR replaced it with `git diff --name-only` between tags (`:413-415`). **Minor, spec flaw, corrected** |
| L1-3 | "next free number (ADR-0032 was taken by PLAN-17)" | checked | confirms | `doc/adr` ends at 0032 before the merge; `0033-…adoc` follows `NNNN-Title_with_underscores.adoc`. Claim 0 already carries `contradicted` / `rescoped: yes`; the reading adds nothing, so nothing is persisted |
| L1-4 | claims 1, 3, 4, 5 (ADR-0001 Risks, `TokenStore` Javadoc, "We do not build a BFF here", CLIENT-24) | checked | confirms | each holds; each already carries `corroborated` from `cleanup`, so nothing is persisted |
| L1-5 | claim 2 (snapshot deploys cancelled at the 30-minute cap since 2026-09-04) | not_shown_by_reading | none | the file says so and no snapshot published since build 47, but raises the timeout to 60; whether deploys still fail at 60 is not shown. The settled `corroborated` verdict stands |
| L1-6 | HYPOTHESIS "Quarkus OIDC web-app mode lacks per-source pending-login fairness and a published refresh-disposition rule" | not_shown_by_reading | none | the ADR marks the hypothesis "confirmed" and cites `CodeAuthenticationMechanism.java` and `OidcTenantConfig.java` line ranges at tag 3.40.1 (`:118-133`); the source is not available locally, so none of them can be checked. Both conclusions are absence claims over named files. The settled `unverifiable` verdict stands |
| L1-7 | Done-when "open Sonar read … zero new-code issues and zero hotspots" and "AsciiDoc build of `doc/` is clean" | not_shown_by_reading | none | no Sonar analysis exists for the PR (path-filtered out); the xref targets and anchors exist by a static walk, the asciidoctor build was not run |

**Layer 1 verdict:** findings — 1 major (L1-1), 1 minor (L1-2); not shown by reading — 3 (L1-5, L1-6, L1-7)

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1. ADR-0033 | `0033-….adoc:176-194` (Q1), `:195-441` (Q2..Q12) each with Decision / Rationale / Rejected alternatives; `:406-421` accepted cost and five measurable triggers; `:425-434` five mitigations; `0001-….adoc:65` | n/a (documentation) | none | checked |
| 2. Quarkus comparison | ADR § comparison, `:62-160`; every Quarkus statement cites file and line range at 3.40.1 | n/a | the native-image row says "Unverified … not examined" and, in the same bullet, asserts "`OidcBuildStep.java` holds no native-image registration of its own" (L2-2) | checked |
| 3. Scope statements | `doc/README.adoc:35`, `doc/client/README.adoc`, `doc/client/architecture.adoc`, `doc/client/threat-model.adoc` | n/a | none (`doc/adr/0001` is explained by deliverable 1, question 12) | checked |

| Finding | Severity | Claim | Evidence |
|---------|----------|-------|----------|
| L2-1 | info | no file in the diff lacks a deliverable; nothing under `src/`, no `pom.xml` | `git show --stat b30fb088` (re-read) |
| L2-2 | minor | spec deliverable 2 asks the comparison to cover native image; the row is honestly "Unverified" and contradicts itself in one bullet | `0033-….adoc:150-153` |
| L2-3 | minor | the lane's advisory F1 holds and is wider: receivers, the session cookie and CSRF are still described as "the BFF application's" concern in `doc/client/requirements.adoc:260,568`, `step-up-and-logout.adoc:202-207`, `token-handling.adoc:438`, `test-strategy.adoc:491`, `doc/validation/threat-model.adoc:395`, while the new `architecture.adoc` table puts back-channel termination in `token-sheriff-session` and the cookie / CSRF check in `token-sheriff-bff-quarkus` | leaf's reading |
| L2-4 | minor | the lane's advisory F3 holds: "the proposal that first described the layer", "Former hypothesis" and "Ship both modules as proposed" cite documents the ADR never identifies | `0033-….adoc:54,118,129,176` |
| L2-5 | minor | the lane's advisory F2 holds: Q1 says "API Sheriff has no equivalent" of the extension's step-up part while the Context and the comparison name API Sheriff's upstream-challenge step-up | `0033-….adoc:30,144-148,178-180` |
| L2-6 | info | the lane's claim that cited requirement ids were corrected holds: the final text cites CLIENT-5 and CLIENT-24 correctly and names CLIENT-31..33 only as taken | `0033-….adoc:168-173` (re-read) |
| L2-7 | not_shown_by_reading | whether the staged specs still carry the old ids: the leaf may not open `.plan/`; **the orchestrator checked it (grep): they do**, see L1-1 | grep of the epic tree |

**Layer 2 verdict:** findings — 4 minor (L2-2, L2-3, L2-4, L2-5)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `0033-….adoc:228-230,289-296` (re-read) | the `form_post` authorization callback, a cross-site `POST` from the identity provider, whose `state` the attacker supplies | Q8 exempts the callback from the mandatory `Origin` / `Sec-Fetch-Site` check and says it is protected "instead by the session-bound `state` check of CLIENT-5". That check protects only if the callback is matched to the browser that started the login, and CLIENT-5 leaves "bound to the user's session" to the relying party. The ADR decides no browser binding for the pending-login record: a grep for "pending" finds no pending-login cookie and no attribute, Q3 describes only a server-side store with a per-source share, and Q4 sets the session cookie to `SameSite=Lax`, which is not sent on the cross-site `POST` that `form_post` produces. If the pending login is found by `state` alone, an attacker's own code and state can be posted from the victim's browser (login CSRF, session fixation). The exemption is sound only with a browser-bound pending-login cookie that survives a cross-site `POST`, and the ADR never says so | **major** |
| L3-2 | `0033-….adoc:291-293` | a request carrying neither `Origin` nor `Sec-Fetch-Site`, or `Origin: null`, or `Sec-Fetch-Site: same-site` | Q8 makes the check mandatory and not switchable but does not say whether absent headers fail open or closed, or whether same-site is refused; that is the load-bearing detail of the check | minor |
| L3-3 | `0033-….adoc:300-303` | an unauthenticated back-channel logout receiver under load | the receiver is "accepted only after it validates the signed logout token" (sound; the engine replay guard fails closed), but it gets no size or rate limit, though the validation threat model asks the consuming application for them, and the ADR does not say which module hosts the endpoint | minor |
| L3-4 | `0033-….adoc:44-50,228-236,446-448` | the Context's eight "no reason behind it" differences | two are never decided ("handle distinct from the internal id" versus "internal id in the cookie"; "what counts as activity", let-through requests only versus every request), and Q4 leaves the session cookie's `Secure`, `HttpOnly`, `__Host-`, `Path` and name open, while Consequences says the open differences "are settled once" | minor |
| L3-5 | `0033-….adoc:296-297,370-375,380` | the optional anti-CSRF token | Q8 delivers it through the Q11 session view; Q11's Rationale says it travels in the same view unconditionally and its decided field list has no token field | minor |
| L3-6 | `0033-….adoc:252-254,277-279` | a shared `TokenStore` | Q5 calls `TokenStore` the SPI a BFF plugs a shared store into; Q7 decides "no shared-store SPI". Session metadata (idle, bounds, the per-subject index) lives in the session module, so a shared `TokenStore` alone would not give a shared session, and the ADR does not say so | minor |
| L3-7 | `0033-….adoc:178-180,266-273,326-327` | the single-consumer test | Q6 rejects moving cookie mode in because it is "a large surface with a single consumer"; Q9 says API Sheriff consumes the session module "but not the extension", and Q1 says the extension's step-up, pseudonym and first-login parts are "designed ahead of their first consumer", so the extension also has one prospective consumer. The test is applied to one module and not the other | minor |
| L3-8 | `0033-….adoc:346-347` (re-read) against `doc/LogMessages.adoc:22-29` (re-read) | the log-message identifier decision | Q10 allocates "one new log-message identifier range per module … after the highest range"; the repository allocates one prefix per module (`TokenSheriff`, `TokenSheriff_Q`, `TokenSheriffClient`) and level-based ranges INFO 1-99, WARN 100-199, ERROR 200-299 shared by every prefix, so there is no highest range to allocate after and the decision states no value. It should be a new prefix per module | minor |
| L3-9 | `0033-….adoc:216,348-350` | the pending-login store's threat | Q3 ties the defaults to API Sheriff threat BFF-20 and Q10 moves BFF-20 and BFF-21 to the `doc/bff/` threat model, but the ADR never says which artifact hosts the pending-login store (the spec places it among the engine seams), so its threat would sit in the extension's threat model, not with the store's module | minor |
| L3-10 | `0033-….adoc:182-185,139-140` | Q1's "web-app mode has no CSRF check" | the comparison supports only that `CodeAuthenticationMechanism.java` and `OidcTenantConfig.java` contain no CSRF check; Quarkus also ships separate CSRF extensions that the comparison does not look at, so the sentence is wider than the evidence | not shown by reading |

Information (not defects, leaf's reading): Q2 (refresh then access, best effort, local session destroyed first) follows from
its rationale and fits `TokenLifecycleManager.revokeAndClear`, but the ADR does not cite CLIENT-13 / CLIENT-22 and the
step-up-and-logout specification, which already fix revoking both tokens at logout, so it presents as open something the
engine spec settled; Q5 does not say that DPoP opt-in (Q9) forces the session module through the sender-constrained refresh
path; Q3's per-source share of 256 against a total of 10,000 lets about 40 distinct sources fill the store, and "source" is
not defined; Q10 keeps API Sheriff's BFF-20 / BFF-21 names distinct from the new `BFF-*` prefix, and no `SESSION-` or `BFF-`
identifier exists in `doc/` yet, so there is no collision.

**Layer 3 not shown by reading:** L3-10, and the Quarkus line citations and consumer facts named above (the sources are not
available to a reader).

**Layer 3 verdict:** findings — 1 major (L3-1), 8 minor (L3-2..L3-9); not shown by reading — 1 (L3-10)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` § Documentation Standards | AsciiDoc header with TOC, section numbering and highlight.js | conforms | ADR `:1-6` |
| `AGENTS.md` § Documentation Standards | cross-references use `xref:`, never `<<>>` | conforms | every link in the six changed files |
| `AGENTS.md` § Documentation Standards | blank line before every list | conforms | the leaf read the whole ADR |
| `AGENTS.md` § Documentation Standards | package and ArchUnit patterns with literal periods, never U+2026 | conforms | ADR `:426` |
| `AGENTS.md` § Documentation Standards | xref targets and anchors exist | conforms | files and anchors checked by the leaf (`[#CLIENT-5]`, `[#CLIENT-24]`, `[[_bff_binding_shapes]]`, `[#quarkus-oidc-comparison]`); the build was not run |
| sibling ADR convention (ADR-0032, ADR-0010) | adr-metadata block, Status / Context / Decision / Consequences / Alternatives / References | conforms | ADR `:8-13`; the summary line is a single very long line |
| `doc/README.adoc` index convention | a new ADR is listed in the hub index | conforms | `doc/README.adoc:35` |
| spec standing constraint | documentation only | conforms | `git show --stat` (re-read) |
| spec standing constraint | the ADR records decisions and authors no requirement text | conforms | the ADR assigns requirement texts and ids to the building plans and creates no `CLIENT-`, `SESSION-` or `BFF-` requirement |
| spec standing constraint | consumer facts from the corpus analysis or the consumer repositories | not_shown_by_reading | cited sources and consumer repositories not opened |
| `CLAUDE.md` § Git Workflow, spec Done-when | Sonar read recorded | not_shown_by_reading | not in git; the lane reports `unknown` |

## Minors kept here (no deliverable)

The default plan profile keeps minor and info findings in the landing record. Every layer-3 defect (L3-1 to L3-9) is
reported to the operator in this run's summary, and none becomes a staged plan without the operator's word.

| Finding | Severity | File:line |
|---------|----------|-----------|
| L1-2 — path-filtered `git log` trigger in the spec (corrected in the ADR) | minor | `doc/adr/0033-….adoc:413-415` |
| L2-2 — native-image row "Unverified" and self-contradicting | minor | `doc/adr/0033-….adoc:150-153` |
| L2-3 — "BFF application" wording left in five documents outside the four named | minor | `doc/client/requirements.adoc:260,568`; `doc/client/specification/step-up-and-logout.adoc:202-207`; `token-handling.adoc:438`; `test-strategy.adoc:491`; `doc/validation/threat-model.adoc:395` |
| L2-4 — unidentified "proposal" / "former hypothesis" references | minor | `doc/adr/0033-….adoc:54,118,129,176` |
| L2-5 — "API Sheriff has no equivalent" against the named step-up | minor | `doc/adr/0033-….adoc:30,144-148,178-180` |
| L3-2..L3-9 — see Layer 3 | minor | `doc/adr/0033-….adoc` as listed |

## Metrics and Anomalies

- Tokens: 16,435,144 (lane's fact; no per-phase figure in the message).
- Duration: 10,427 s of wall clock (about 2.9 h).
- Anomalies: the code review caught three authoring defects before merge (requirement ids that collided with CLIENT-31..33,
  a Q8 heading that promised a "logout proof" the body did not decide, and the path-filtered trigger check), and CodeRabbit
  found three Major / Minor correctness defects in Q8 and Q12 that were fixed in `9af45cc5` (messages `-003`, `-004`, `-005`);
  the Q8 additions (logout proof, callback exemption, back-channel receiver) are the author's, added in review, not taken
  from the spec — and the callback exemption is the one the reading found incomplete (L3-1); the lane's `sonar-roundtrip`
  first recorded `failed` (count undecidable) and was re-recorded `skipped` on the operator's explicit selection so the
  pre-merge gate would admit the merge — no Sonar issue was dismissed; a docs-only plan will hit the same gate every time.

## Routing and Merge Behavior

- Review: Sourcery approved (two review bodies, 12:26Z and 13:06Z); CodeRabbit raised three inline findings at 12:32Z (an
  Origin check that would reject the default `form_post` callback — Major; one that would reject back-channel logout —
  Major; the path-filtered trigger check — Minor), all fixed in `9af45cc5` and resolved at 13:23Z. Re-read at
  2026-12-09T13:55:02Z with `runbook_lane review-gate --pr-number 983`: `unresolved_review_threads` 0 (agrees with the
  landing), `review_body_findings_total` 0 and `review_body_findings_handled` 0 against the landing's 3 and 3. **Classified
  by the time of the records that differ (`landing-payload-spec.md` § "Re-reading a landing's review numbers"):** the
  three findings are CodeRabbit's inline threads created at 12:32:15Z, and every review record predates the merge at
  13:32:56Z, so no post-merge record explains the difference; it is `undecidable` (the gate-read time was not retained), not a
  false claim. `review_body_findings_handled` is not re-verified (the plan's progress file is gone).
- CI/merge: 23 of 23 checks pass at the read; merged through the merge queue at 13:32:56Z as `b30fb088`. The lane reports
  the post-merge JMH run still pending when its wait ended (non-required).
- Sonar: `unknown` in the landing, and truly not measurable: `build / sonar-build` is path-filtered out for a docs-only PR,
  so Sonar holds no analysis of #983. Not re-read here; nothing was dismissed.

## Reconciliation Actions

- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-01 --status shipped`
- [x] row `pr` stamped — `orchestrator queue --set-row PLAN-01 --field pr --value 983`
- [x] row `landing` stamped — `orchestrator queue --set-row PLAN-01 --field landing --value landings/PLAN-01.md`
- [x] row `plan_marshall_plan_id` stamped — `orchestrator queue --set-row PLAN-01 --field plan_marshall_plan_id --value plan-01-adr-session-and-bff-modules`
- [x] no layer-1 claim verdict is persisted: every claim the reading touched already carries a settled verdict, and L1-1 names no claim label
- [x] epic.md narrative reconciled (queue annotations, decisions, Open Defects, consumer hand-off notes)
- [x] five candidate-lesson messages dispositioned (see Follow-Ups)
- [x] resume anchor updated; `queue-view.md` regenerated
- [x] `archive-plan` run after the inbox messages were consumed

## Follow-Ups

Plan profile: `default`. Routing applied: layer-3 defects reported to the operator, not staged; minors kept above; the
layer-1 spec flaw (L1-1) names the specs to correct and is recorded as an Open Defect for `cleanup` to apply, because the
fix is a renumbering across seven staged specs and two charters, not a one-line fold.

- **Stale requirement ids in the staged corpus (L1-1).** CLIENT-31, -32 and -33 are taken. PLAN-03 (CLIENT-31), PLAN-04
  (CLIENT-32, CLIENT-33), PLAN-06 (consumes CLIENT-32, -33), PLAN-08 (cites CLIENT-31), PLAN-09 (cites CLIENT-31) and
  WS-01 / WS-02 must be renumbered to the next free ids; PLAN-02's CLIENT-34 and CLIENT-35 (and PLAN-06, PLAN-07's use of
  them) are still free and stay. The staged specs say "check the id is free" in places, but the ids appear in many sentences.
  Lesson `2026-12-09-13-002` records the rule: a spec names the allocation rule, not a range.
- **L3-1 changes what PLAN-03, PLAN-08 and PLAN-09 must specify:** a browser-bound pending-login record that survives a
  cross-site `POST`, as a requirement of the pending-login store, with the Q8 exemption stated against it. Whether that is
  an ADR-0033 amendment or only a requirement in those specs is the operator's decision.
- Candidate lessons: `-001` → lesson `2026-12-09-13-002`; `-003` and `-004` merged into lesson `2026-12-09-13-003`
  (token-sheriff-client, anti-pattern; the Q8 exemptions it records are carried into the PLAN-09 and PLAN-06 re-grounding).
  **Held, not consumed:** `-002` (a question heading that names several concerns must be settled for each by its body) and
  `-005` (a path-filtered `git log` cannot prove "only X changed"); both generic and plan-marshall-owned, refused here as a
  wrong-store filing.
- The Open Defect on external citations of "ADR-0032" is now due: the ADR number is fixed at 0033.
- Documentation sweep for L2-3, L2-4 and L2-5 would be one small doc-only plan. Not staged; the operator's word.
