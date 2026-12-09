# Landing Analysis: PLAN-18 — Challenge parser and key-material seams

epic: client-framework-aspects
workstream: WS-06
pr: #980 (https://github.com/cuioss/TokenSheriff/pull/980), merged through the merge queue as `24bd26b6`

> Landing record for one shipped plan. Lives at `landings/PLAN-18.md`. Written by the
> `analyze` verb after verifying claims against ground truth (actual code, artifacts,
> PR state) — a pasted claim is a lead, never a fact.

Source: inbox message `challenge-parser-and-key-material-seams-009.md` (kind `landing`), drained 2026-12-09.
Lane facts as sent: 5 of 5 deliverables, `claude-sonnet-5-5` at effort `low`, 31,878,400 tokens, 44,994 s wall clock,
plugin 0.1.2253. Functional review 5 met / 0 residuals / 0 not met / 0 unevidenced; code review 0 blocking, 5 advisory,
4 rules cited. The five advisories sit in the plan's decision log only.

## Deliverable Fidelity vs Spec

Checked against the merge commit's diff (23 files, +3264 / −132), read through `git show 24bd26b6`.

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Multi-challenge `WWW-Authenticate` parsing | shipped-as-specified, with one policy tension (L3-2) | `flow/WwwAuthenticateParser.java:93`, `flow/ParsedBearerChallenge.java`, `BearerChallengeParams.parseChallenges` (:164), `parseChallenge` overloads on both parsers, `BearerChallenge.insufficientUserAuthentication()` (:142). One lexer: the parser wraps `BearerChallengeParams`; no second splitter. `parse(String)` bounds unchanged (8192 characters). |
| 2. `PemKeyPairLoader` content overload and typed refusals | **shipped-modified**: the overload is named `loadContent`, the spec says `load` (L2-1) | `auth/PemKeyPairLoader.java:208` `loadContent(byte[], KeyPairPolicy)`; `PemKeyPairRefusedException` with 17 reasons, message texts kept. |
| 3. Publishable public JWK | shipped-as-specified, guard is vacuous inside `build()` (L3-1) | `dpop/PublishableJwk.java` (`PRIVATE_MEMBERS` at :78 holds exactly `d p q dp dq qi oth k`), `JwkPublicMembers.requireP256Curve` public (:183). |
| 4. Tests | shipped-as-specified | `WwwAuthenticateParserTest`, `ParsedChallengeParserMethodsTest`, `MultiChallengeStepUpAcceptanceTest`, `PemKeyPairLoaderContentTest`, `PublishableJwkTest`, `BearerChallengeUserAuthenticationTest`, `StepUpChallengeRoundTripTest`. None of the four existing test classes is in the diff. |
| 5. Requirements and documentation | shipped-as-specified, plus unrequested README/test-strategy edits that the outline added on a Q-Gate finding | CLIENT-31..33 follow CLIENT-30 (`requirements.adoc:802`); step-up section, test-mapping rows, `README.adoc`, `test-strategy.adoc`. |

## Three-Layer Analysis

The landing was read on three layers — the spec, the deliverable trace, and the merged code — by one read-only leaf
(`execution-context-level-3`, resolved on `orchestrator.analyze`), and the orchestrator re-read every point recorded as
`checked` below at its `file:line` against the merge commit before writing it here. The reading is **by reading, no
build, no test run, no write**: what only a run could show is tagged `not shown by reading`.

- **Dispatch:** one read-only leaf per landing — reason: reading 3,264 added lines of merged code across two modules is
  the depth the dispatch rule exists for, and this landing's read shares no context with any other.
- **Verdict:** layer 1 findings (2 minor); layer 2 findings (1 major, 3 minor); layer 3 findings (5 minor, 1 not shown by reading).
- **Points the orchestrator re-read at `24bd26b6`:** `PemKeyPairLoader.java:179,191,205-222,270-278,352-364`,
  `PublishableJwk.java:74-80,205-215,250-266`, `JwkPublicMembers.java:57-61`, `BearerChallengeParams.java:164-200,490-515`,
  `README.adoc:74-78`, `requirements.adoc` heading grep, `PublishableJwkTest.java:183-196,247-270`, and the diff stat for
  the four existing test classes. **Not re-read, so recorded as the leaf's reading only:** the baseline-sha grep behind
  C7, the `PublishableJwk.use(...)` consistency and RSA-modulus findings (L3-4), the `requireOneKeyPair` catch clause
  (L3-5), and the quoted-string / SP / HTAB walk through `splitTopLevel`, `unquoteStrict`, `trimOws` (clean reading).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-0 | `BearerChallengeParams` is a package-private final class with an 8 KiB bound | checked | confirms | `BearerChallengeParams.java:69,72` at the merge; :61,64 at the baseline |
| L1-1 | `StepUpChallengeParser.parse(String)` and `InsufficientScopeChallengeParser.parse(String)` take one header value | checked | confirms | signatures unchanged by #980 |
| L1-2 | API Sheriff carries its own RFC 9110 lexer (consumer side) | not_shown_by_reading | none | another repository |
| L1-3 | `BearerChallenge` offered only `insufficientScope()` | checked | confirms | `BearerChallenge.java:131`; `insufficientUserAuthentication()` added at :142 |
| L1-4 | `PemKeyPairLoader` exposed only `load(Path)` and `load(Path, KeyPairPolicy)` with fixed `IllegalArgumentException` texts | checked | confirms | `PemKeyPairLoader.java:179,191` |
| L1-5 | The P-256 check in `JwkPublicMembers` was private | checked | confirms | `JwkPublicMembers.java:183` now public |
| L1-6 | API Sheriff `ClientSigningKey` re-implements the PEM parse (consumer side) | not_shown_by_reading | none | another repository |
| L1-7 | No public-JWK builder with a private-member guard existed (HYPOTHESIS) | checked | confirms | no hit in the merged tree outside `PublishableJwk`; not re-run at the baseline sha |
| L1-8 | Done-when (i) and (ii) say the new tests "fail at `6faf79a5`" | checked | refutes | the new types do not exist there, so the tests fail by compile error; that holds for any new API and does not show the behaviour is discriminated. The discriminating evidence is the in-test control cases (e.g. `parse(String)` still refusing the joined line). |
| L1-9 | Deliverable 1 says other schemes are "skipped, not refused" | checked | refutes | the standing "strict by default" line and the fail-closed whole-value refusal disagree with it (see L3-2); the spec never says which wins |

**Layer 1 verdict:** findings — 2 (L1-8, L1-9, both minor); 2 not shown by reading (L1-2, L1-6). Verdicts for claims 0..7
are persisted on the spec's `## Claim Labels` (`corroborated` ×5, `unverifiable` ×2); the spec moves to `plans/archive/` in
this reconciliation.

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `WwwAuthenticateParser.java:93`, `BearerChallengeParams.java:164`, `StepUpChallengeParser.java:98`, `InsufficientScopeChallengeParser.java:132`, `BearerChallenge.java:319` | `MultiChallengeStepUpAcceptanceTest:52` (Basic then step-up Bearer, `acr_values=mfa`), `WwwAuthenticateParserTest` (several lines, before/after another scheme, two Bearers, escapes, 16 values / 32 challenges / 8192 bounds) | none | checked |
| 2 | `PemKeyPairLoader.java:194,208,218`; the `Path` overload reads at most `MAX_FILE_BYTES + 1` (:240) | `PemKeyPairLoaderContentTest` (419 lines; `SizeBound` accepts 16384, refuses 16385) | **L2-1: spec and Done-when (ii) name `load(byte[], KeyPairPolicy)`; landed as `loadContent`**. The narrative says "5 of 5 met" without flagging the rename. | checked |
| 3 | `PublishableJwk.java:78,256,260`, `JwkPublicMembers.java:183` | `PublishableJwkTest` | L2-3: the guard is tested through the static helper only (below) | checked |
| 4 | — | see rows above | none | checked |
| 5 | `requirements.adoc:802`, README and mapping rows | n/a (documentation) | L2-4: `README.adoc:76` ("Spec — Token handling") now cites CLIENT-32 and CLIENT-33, but `token-handling.adoc` is not in the diff; the two ids are realised in no specification section (requirement text and a test-strategy row only) | checked |

Narrative claims the diff bears out: single lexer, `parse(String)` contracts untouched, the 17-value `Reason` enum with
`getMessage()` byte-identical (a test pins each value to the loader constant), `kid` default through
`JwkThumbprintUtil.computeThumbprint` (`PublishableJwk.java:256`), the four existing test classes untouched. Two
narrative points that differ: the `Path` overload does **not** call `loadContent`; both delegate to the private
`loadChecked` (:218), equivalent in effect (L2-2, info); and the narrative's residue quotes the new heading as
"Challenge-parser and key-material seam requirements" where `requirements.adoc:802` reads
"Challenge-parsing and key-material seam requirements". Touched files no deliverable explains: none.

- **L2-1 (major):** spec/implementation name drift for the byte overload. Behaviour matches deliverable 2.
- **L2-3 (minor):** deleting the `requireNoPrivateMembers(assembled)` call at `PublishableJwk.java:260` fails no test; the guard is tested through the static helper only (`PublishableJwkTest.java:247-270`).
- **L2-4 (minor):** README row over-states where CLIENT-32/33 are specified.
- **L2-5 (minor, not shown by reading):** Done-when (iv) (client `-am verify` green) and (v) (Sonar zero at head) rest on the lane's reports; the merge commit was not re-read by Sonar.

**Layer 2 verdict:** findings — 4 (1 major, 3 minor); 1 not shown by reading.

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `PublishableJwk.java:260` | any builder input: `assembled` holds only `kty`, `use`, `alg`, `kid` and the allow-listed key members | `requireNoPrivateMembers(assembled)` can never fire, so the "defence in depth" the Javadoc and CLIENT-33 describe is dead code. The real protection is the allow-list plus `JwkPublicMembers.of`; the public static helper stays useful for callers' own maps. | minor |
| L3-2 | `BearerChallengeParams.java:500` (the list path), `parseChallenges` :164-174 | the single value `Basic realm=example.com:8080, Bearer error="insufficient_user_authentication", acr_values="mfa"` — the unquoted `example.com:8080` is not a token (`:` is not a tchar) | `readSegment` returns false, `parseChallenges` returns `Optional.empty()` for the whole value, and `WwwAuthenticateParser` refuses the whole parse: a valid step-up challenge is lost because of a malformed Basic challenge. Fail closed, an availability trade-off; tested and documented as strict, so a policy choice, not a bug. Contradicts the spec's "skipped, not refused" (L1-9). | minor |
| L3-3 | `PemKeyPairLoader.java:274-275` | a public block that decodes as no supported key type (e.g. DER `30 03 02 01 00`) | `Reason.KEY_TYPE_NOT_ALLOWED` is thrown for a corrupt public key as well as for a policy refusal; a caller branching on `reason()` tells them apart only through an empty `detectedKeyType()`. Documented in the enum and the message. | minor |
| L3-4 | `PublishableJwk.java:208-215` (`alg`), `use(...)` | `use("enc")` with `alg("RS256")`; an RSA public key of 1024 bits | the builder checks `alg` against the key family (EC accepts only ES256) but not `use`/`alg` consistency, and `JwkPublicMembers.of` has no modulus floor, so it can publish a JWK a verifier refuses. No path leaks private material. | minor |
| L3-6 | `JwkPublicMembers.java:59` | — | the sentence "A refused key raises an `IllegalArgumentException` with a fixed message" was spliced onto the end of an existing Javadoc line, giving a line over 120 characters. Cosmetic; doclint passes. | minor |

**Layer 3 not shown by reading:** L3-5 — `requireOneKeyPair` (`PemKeyPairLoader.java:358`) catches `GeneralSecurityException`
only, while the Javadoc says every refusal is a `PemKeyPairRefusedException`; whether a JDK provider raises a
`RuntimeException` (e.g. `ProviderException` from `Signature.sign()`) for a key the decoder accepts cannot be shown
without running it.

Read and found clean: quoted-string escapes and the `unquoteStrict` closing-quote rule, SP/HTAB handling (U+2003 is not
OWS; the scheme separator is `1*SP`), the header guard order, the 16/32 counting, the 16 KiB bound on both paths,
the regular-file check then bounded stream read, no key bytes or path in any refusal message, and the thread-safety and
null-safety of the new public types.

**Layer 3 verdict:** findings — 5 (all minor); 1 not shown by reading (L3-5).

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| AGENTS.md | Logging: CuiLogger, `%s`, `LogSanitizer` on header-derived text, no new INFO/WARN/ERROR | conforms | `BearerChallengeParams.java:495,501,507,512` (debug only) |
| AGENTS.md | Javadoc on every public type, `@since`, thread-safety stated | conforms | cosmetic exception at `JwkPublicMembers.java:59` (L3-6) |
| AGENTS.md | Preferred overloads (ADR-0006) | conforms | `StepUpChallengeParser` stays the public non-final class; `parseChallenge` is a differently typed overload; the loader is final |
| AGENTS.md | Narrow catches, no `RuntimeException` / `Throwable` catch | conforms | `IllegalArgumentException`, `GeneralSecurityException`, `IOException` only |
| AGENTS.md | Pre-1.0: no `@Deprecated`, no transitional comments | conforms | none added |
| AGENTS.md | Unchecked-throw accounting (`UncheckedThrowBoundaryTest`) | conforms (the test passing is not shown by reading) | the exemption map is re-keyed and extended for `UserAuthenticationBuilder` |
| AGENTS.md | New test classes at or under 500 lines | conforms | largest is `PemKeyPairLoaderContentTest` at 419 |
| AGENTS.md | Parameterized tests for three or more similar variants | **deviates** | `PublishableJwkTest.java:185-195` holds three near-identical wrong-family refusals in one `assertAll` (and two more in `shouldAcceptAlgOfKeyFamily`, lines 121-129) |
| AGENTS.md | AsciiDoc standards, requirement ids in sequence | conforms | CLIENT-31..33 follow CLIENT-30 |
| AGENTS.md | No new dependencies, JSpecify null safety | conforms | no `pom.xml` in the diff |
| AGENTS.md | Unchecked-throw accounting for the client-side throw sites | not_shown_by_reading | `UncheckedThrowBoundaryTest` scans the validation module only; whether a client-side equivalent exists was not searched |
| CLAUDE.md | Git workflow (branch, PR, queue, comments resolved) | not_shown_by_reading | PR and repository state, not diff content |
| AGENTS.md | Pre-commit validation sequence and OpenRewrite markers | not_shown_by_reading | a run-only matter |

## Minors kept here (no deliverable)

Under the epic's `default` plan profile (**Handling leftovers**): minors and infos stay in the landing record and are not
chased; a layer-3 defect is reported to the operator in the same turn and becomes a fix-plan spec only on the operator's word.

| Finding | Severity | File:line |
|---------|----------|-----------|
| L1-8 Done-when "fails at the baseline" is a compile error for new APIs | minor | spec Done-when (i), (ii) |
| L1-9 "skipped, not refused" vs strict whole-value refusal | minor | spec deliverable 1 |
| L2-3 guard tested through the helper only | minor | `PublishableJwkTest.java:247-270` |
| L2-4 README row over-states where CLIENT-32/33 are specified | minor | `README.adoc:76` |
| L3-1 dead guard call in `build()` | minor | `PublishableJwk.java:260` |
| L3-2 one malformed other-scheme challenge drops a valid Bearer | minor | `BearerChallengeParams.java:500` |
| L3-3 corrupt public key reports `KEY_TYPE_NOT_ALLOWED` | minor | `PemKeyPairLoader.java:274` |
| L3-4 builder does not check `use`/`alg` consistency or key strength | minor | `PublishableJwk.java:208` |
| L3-6 Javadoc run-on line | minor | `JwkPublicMembers.java:59` |
| conformance: wrong-family tests not parameterized | minor | `PublishableJwkTest.java:185-195` |

## Metrics and Anomalies

- Tokens: 31,878,400 (measured subset as sent); the lane did not publish a per-phase split in the landing.
- Duration: 44,994 s wall clock (about 12.5 h).
- Anomalies: the post-merge CI wait hit its deadline with only the Performance Benchmark (JMH) job still running; the other 24 checks were green, so the merge head's benchmark result is **unconfirmed**. `emit-landing:done` is written before its own record; `archive-plan` runs after the emission and is not in `steps`.

## Routing and Merge Behavior

- Review: CodeRabbit raised four inline findings (U+2003 as OWS, a tab as scheme separator, an over-broad test-strategy row, a hand-listed key-type set), all fixed or answered and resolved; the optional Sourcery bot declined the PR for size. The landing carried `unresolved_review_threads`, `review_body_findings_total` and `review_body_findings_handled` as `unknown` (the lifecycle publishes no `review-gate` facts), so the landing is **incomplete** at those three keys. Re-read on 2026-12-09 through `runbook_lane review-gate --pr-number 980`: 0 unresolved threads, 0 review-body findings, 0 handled, `merge_allowed: true`, reason `all_handled`. The landing's value was `unknown`, not a number, so there is no numeric difference to classify; `review_body_findings_handled` was **not re-verified** against the run's `finding:` lines (the progress file is not present for a lifecycle plan), which is not a difference.
- CI/merge: merged through the merge queue as `24bd26b6` (PR state `merged`, read through the CI abstraction). Per the lane's own report (not re-read here), 24 of the other post-merge checks were green and the JMH benchmark job was still running at the deadline.
- Sonar: the landing's `sonar_open_new_issues=0` is the roundtrip's confirmed read at PR head `5ea3fe14` (0 new-code issues, 0 security hotspots). The merge commit was not re-read, by the lane or by this analysis; no `step.sonar-roundtrip.open_issue_rules` was sent. Recorded as `0` at the PR head only.
- Parallelism: no collision is recorded in the landing; whether the declared overlap with PLAN-19 on `doc/developer/test-impl-mapping.adoc` caused one is not shown (PLAN-19 has not landed).

## Reconciliation Actions

- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-18 --status shipped`
- [x] row `pr` stamped — `#980`
- [x] row `landing` stamped — `landings/PLAN-18.md`
- [x] row `plan_marshall_plan_id` stamped — `challenge-parser-and-key-material-seams`
- [x] epic.md narrative reconciled: Release 0.9.11 progress, a hand-off note for API Sheriff, an Open Defect for the incomplete landing
- [x] layer-1 verdicts persisted for claims 0..7 of the spec (`corpus set-verdict`, producer `client-framework-aspects/analyze`)
- [x] resume anchor updated in `resume_anchor.md`
- [x] `queue-view.md` regenerated

## Follow-Ups

Routing applied under `standards/plan-profiles/default.md` (**Handling leftovers**, **Creating plans**): nothing is staged
without the operator's word.

- **L2-1 (major, spec drift):** no live spec cites `load(byte[], …)`; the only mentions were in PLAN-18's own spec, which is archived by this reconciliation. API Sheriff must call `PemKeyPairLoader.loadContent`, which the hand-off note in `epic.md` § Consumer hand-off notes now says.
- **L3-1 … L3-4, L3-6, L2-3, L2-4:** layer-3 findings reported to the operator in this turn; kept in this record, not staged. L3-2 is the one with a consumer effect (API Sheriff, below).
- **Operator question carried by the lane:** keep the new heading in `doc/client/requirements.adoc:802`? It is merged as "Challenge-parsing and key-material seam requirements"; left as is unless the operator says otherwise.
- **Eight `candidate-lesson` messages:** two promoted to lessons `2026-12-09-09-001` and `-002` (HTTP OWS is SP and HTAB only; the scheme separator is `1*SP`); two held, because their component `plan-marshall:phase-3-outline` belongs to another repository's store and the wrong-store guard refused the filing; four discarded as not reproducible, already covered, or duplicates (see the decision log).
