# Epic: Token Sheriff 0.9.11 — library seams that retire API Sheriff's remaining copies

slug: consumer-seams-0-9-11

> Hand-written narrative for one epic under `.plan/orchestrator/consumer-seams-0-9-11/`. The layout and
> authority contract live in the central standard — see
> `persona-plan-orchestrator/standards/orchestration-model.md`. The ledger JSON files
> (`status.json`, the `queue/{PLAN-ID}.json` rows) and `resume_anchor.md` are the machine
> authority; any statement here that conflicts with them is stale prose.
>
> START HERE and the Ordered Queue are not in this file. They live in the generated,
> git-tracked `queue-view.md` next to it (see the Persist / Stop-Resume Contract in that
> standard). `queue-view.md` is never hand-edited. A merge conflict in it is never merged by
> hand: merge the source files, run
> `python3 .plan/execute-script.py plan-marshall:plan-orchestrator:orchestrator regenerate-view --slug consumer-seams-0-9-11`
> on the merged tree, and `git add` the result.

## Vision

API Sheriff adopted the 0.9.10 seams in its PR #663 and kept several gateway copies on purpose, each
because the library seam behaved differently. A reuse analysis on 2026-12-06 (API Sheriff session,
both repositories read at `main`: Token Sheriff `6faf79a5`, API Sheriff `4c7507cb`) found that in four
areas the gateway's behaviour is the better one or the library lacks an API. The right fix is in the
library, not a second copy in the consumer:

- **JWKS rotation pickup (security).** The opt-in unknown-kid refresh (ADR-0030) installs a fetched key
  set only when it holds the kid that triggered it. A caller presenting an invented kid therefore claims
  the window and makes the library discard a genuine rotation's key set. API Sheriff's `RetryingJwksLoader`
  (~1,040 lines) publishes on a comparison basis instead (a fetched set is installed when it adds at least
  one key id to the set captured at claim time). This affects every library consumer, not only the gateway.
- **Readiness.** `LoaderStatus` reports a stale-degraded key set as `UNDEFINED`, the same as one never
  loaded, so a readiness probe cannot tell `loading` from `unavailable`.
- **Challenge parsing and key material.** No public parser takes several `WWW-Authenticate` lines with
  mixed schemes; `PemKeyPairLoader` reads only a `Path` and refuses with fixed texts; no builder produces a
  publishable public JWK.
- **Log sanitising.** `ErrorTextSanitizer` does not escape Unicode format characters or lone surrogates and
  has no mode that keeps printable non-ASCII.

**Done** means: the three staged plans have shipped, Token Sheriff 0.9.11 is released (an operator act,
outside this queue), and a hand-off note to API Sheriff names which gateway copy each seam retires. The
API Sheriff side is owned by API Sheriff's own epic `api-sheriff-tokensheriff-dedup`, workstream WS-02,
which is parked until 0.9.11 is on Maven Central.

**Not in this epic.** Step-up and refresh/logout helpers the same analysis found (a step-up verifier for a
stored `acr`/`auth_time`, PAR-pushed step-up initiation, a parsed granted-scope set on `RotationResult`,
`RefreshRedemption.liveToken`, logout `state` generation in `EndSessionFlow`) sit on surfaces the
`client-framework-aspects` epic already owns (its PLAN-02, PLAN-04 and PLAN-07). They were routed to that
epic's inbox as `finding` messages instead of being staged here.

## Queue annotations

- PLAN-01 — the security item; emit first. Its new ADR supersedes ADR-0030's install rule; the ADR number
  is allocated at write time, never assumed.
- PLAN-02 / PLAN-03 — disjoint from PLAN-01 by module (client vs. validation `jwks`); PLAN-02 and PLAN-03
  share only appends to `doc/developer/test-impl-mapping.adoc`.

## Decisions

- 2026-12-06 — Epic created from the API Sheriff reuse analysis. Three plans in two workstreams:
  WS-01 (JWKS key-set lifecycle) and WS-02 (consumer seams). Rationale: each plan is one library module's
  worth of change, ≤6 deliverables, independently releasable.
- 2026-12-06 — Step-up and refresh/logout helpers routed to `client-framework-aspects` via its inbox, not
  staged here: same files as that epic's PLAN-02 (`StepUpResultVerifier`), PLAN-04 (`lifecycle`, `logout`)
  and PLAN-07; staging them twice would create a duplicate-work collision. Filed as
  `client-framework-aspects/inbox/consumer-seams-0-9-11-001..003.md` (kind `finding`); that epic's
  `analyze` drain decides whether to append them to its specs.
- 2026-12-06 — Duplicate-work read: `corpus cross-check` found 112 scan-population overlaps, all against
  archived epics (`quality-report`, `api-sheriff-seams`) or shared requirement/mapping documents; none is
  in the gate population. Archived `api-sheriff-seams` PLAN-09 (#916) hardened `BearerChallenge` and never
  attempted multi-challenge parsing, so PLAN-02 here is not a repeat.
- 2026-12-06 — `parallelization_scope` 2 (operator). The plan-profile is the default: this executor does
  not register the `profile` verb.
- 2026-12-06 — No release plan is staged. Cutting 0.9.11 is an operator act after the three plans ship.

## Open Defects

- Tooling (plan-marshall): `orchestrator corpus spec-skills` fails in this repository's executor with
  `internal_error: No module named 'extension_base'`, so the `Skills:` lines of PLAN-01..03 were filled by
  hand from the installed skill list, not from the project's domain configuration. Re-run the verb after
  the next executor regeneration (`marshall-steward`) and reconcile — source: decompose 2026-12-06.
- Tooling (plan-marshall): `inbox write --target-plan PLAN-NN` refuses a ledger plan id with
  `invalid_target_plan`; the three findings to `client-framework-aspects` were written without it (they
  would have queued anyway, the targets being `staged`) — source: decompose 2026-12-06.

## Watches

- `client-framework-aspects` PLAN-02 and PLAN-11 append to `doc/client/requirements.adoc` and
  `doc/developer/test-impl-mapping.adoc`, as PLAN-02 here does — re-run `corpus cross-check` before
  emitting PLAN-02 if either is running.
