# Landing Analysis: PLAN-19 — Sanitiser hardening and JSON escaping

epic: client-framework-aspects
workstream: WS-06
pr: #982 (https://github.com/cuioss/TokenSheriff/pull/982), merged through the merge queue as `8acd9d22`

> Landing record for one shipped plan. Lives at `landings/PLAN-19.md`. Written by the
> `analyze` verb after verifying claims against ground truth (actual code, artifacts,
> PR state) — a pasted claim is a lead, never a fact.

Source: inbox message `sanitiser-hardening-and-json-escaping-008.md` (kind `landing`), drained 2026-12-09, with seven
`candidate-lesson` messages (`-001`..`-007`) from the same sender.
Lane facts as sent: 6 of 6 deliverables, `claude-sonnet-5-5` at effort `low`, 23,526,270 tokens, 56,424 s wall clock,
plugin 0.1.2253. Functional review 6 met / 0 residuals / 0 not met / 0 unevidenced; code review 0 blocking, 6 advisory,
5 rules cited. The four review and Sonar facts are `unknown` (the lifecycle producer records none of them), so the
landing check reports `complete: false`, `missing_keys` = `unresolved_review_threads`, `review_body_findings_total`,
`review_body_findings_handled`, `sonar_open_new_issues` (see the Open Defect in `epic.md`).

## Deliverable Fidelity vs Spec

Checked against the merge commit's diff (28 files, +1122 / −159), read through `git diff 4b742470 8acd9d22`. The lane
counts six deliverables; the staged spec has four, so the outline split them (the lane's `deliverables_total=6` is the
outline's count, not the spec's).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Wider unsafe set | shipped-as-specified; the existing-test premise it rests on did not hold (L1-2) | `ErrorTextSanitizer.java:416-417` `isUnsafe` now ends in `isFormatCodePoint`, which is `Character.getType(cp) == FORMAT` (`:424-425`); unpaired surrogates escaped through the code-point-aware `isUnsafeAt` |
| 2. Unicode-preserving escape mode and cause chain | shipped-as-specified | `escapePreservingUnicode` (`ErrorTextSanitizer.java:279-`), `renderCauseChain` (`:320-337`, identity-set cycle guard, `MAX_CAUSE_DEPTH`), `cut` (`:369-376`) |
| 3. One JSON string escaper | **shipped-modified**: the escaper became a new public class `validation.util.JsonStringEscaper` rather than staying a private helper (L2-4) | `JsonStringEscaper.java`; `JwkThumbprintUtil`, `PrivateKeyJwtAuth`, `DpopProofGenerator`, `PublishableJwk` delegate; no `JsonEscaper` reference remains in any `.java` file at the merge (`git grep` empty) |
| 4. Tests and documentation | shipped-as-specified, with four stale documents left behind (L2-6..L2-9) | `ErrorTextSanitizerFormatCharacterTest` (263 lines), `ErrorTextSanitizerUnicodePreservingTest` (337 lines), `JsonStringEscaperTest` (rename R060 plus one test); `requirements.adoc` COMMONS-14 retitled `Sanitised rendering of untrusted text` (`:268`), `error-model.adoc` +94 lines, `test-impl-mapping.adoc`, ADR-0022 Amendment |

## Three-Layer Analysis

The landing was read on three layers — the spec, the deliverable trace, and the merged code — by one read-only leaf
(`execution-context-level-3`, resolved on `orchestrator.analyze`), and the orchestrator re-read the points below at their
`file:line` against `8acd9d22` before writing them here. The reading is **by reading, no build, no test run, no write**:
what only a run could show is tagged `not shown by reading`.

- **Dispatch:** one read-only leaf per landing — reason: the landing is 28 files across two modules whose central
  question (UTF-16 boundary handling and byte-identity of a moved escaper) is a read of merged code, and this landing's
  read shares no context with PLAN-18's or PLAN-01's.
- **Verdict:** layer 1 findings (1 major, 2 minor, 2 not shown by reading); layer 2 findings (6 minor, 1 not shown by
  reading); layer 3 findings (1 minor, 1 not shown by reading).
- **Points the orchestrator re-read at `8acd9d22`:** `ErrorTextSanitizer.java:279-290,320-352,369-376,416-425`;
  `ErrorTextSanitizerTest.java:63-80` and the hunks of `InboundErrorNormalizerTest` / `LogSanitizerTest` that move U+206A;
  `ErrorTextSanitizerFormatCharacterTest.java:160-190`; `git grep JsonEscaper` (empty);
  the absence of `validation/util/package-info.java`; `token-decryption.adoc:214`, `doc/commons/README.adoc:73`,
  `doc/commons/architecture.adoc` (no `escapePreservingUnicode` / `renderCauseChain` match), `test-impl-mapping.adoc:167-168`,
  ADR-0022 Decision lines 50-54; `6faf79a5` is an ancestor of `4b742470` (so "at `6faf79a5`" is "at the parent").
  **Not re-read, so recorded as the leaf's reading only:** the byte-identity comparison of the old and new JSON escapers
  per character class (L1-6, L2-3), the mutation checks on `cut` (L2-2), `UncheckedThrowBoundaryTest.java:270`, the
  `HttpJwksLoader.resolveIssuer` reflection trace, and the supplementary-Cf / H,H,L / H,L,L walk of `isUnsafeAt` (L3-1).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-1 | "HYPOTHESIS: `isUnsafe` covers controls and the bidi ranges … but not other `Character.FORMAT` characters or lone surrogates" | checked | confirms | `ErrorTextSanitizer.java:244` at `4b742470`: `isControlCharacter \|\| isUnicodeLineSeparator \|\| isBidiControl`, one char at a time. Persisted: claim 1 `corroborated` |
| L1-2 | Done-when: "The existing `ErrorTextSanitizer` and `JwkThumbprintUtil` tests hold at `6faf79a5` and after, unchanged" | checked | refutes | contradicts Deliverable 1 at U+206A..U+206F (Cf). The merge edited `ErrorTextSanitizerTest.java:66` (U+206A moved to the escaped set) and `:79-80` (kept neighbour U+206A → U+2070), plus `InboundErrorNormalizerTest` and `LogSanitizerTest` (same move). The spec should have named U+206A..206F as an expected change. **Major, spec flaw; the code is right** |
| L1-3 | Standing constraint: "Escaping only widens: no character escaped today may become unescaped" | checked | confirms | `isUnsafe` is the old predicate OR `isFormatCodePoint`; `escapeNonPrintableAscii` unchanged |
| L1-4 | D1: "Keep existing outputs for inputs that contain none of these" | checked | confirms | the one changed output for an old input class is a lone high surrogate at the cut, which was dropped silently and is now kept and escaped; a lone surrogate is itself a newly unsafe class |
| L1-5 | D2 "escapes … format characters … while leaving printable non-ASCII as written" against D1 "every `Character.FORMAT`" | checked | refutes | ZWNJ/ZWJ (U+200C/200D), U+00AD and U+0600..0605 are orthographic in Persian, Indic and Arabic text and in emoji ZWJ sequences. The "readable in any language" mode escapes them as `\u200C` etc. This follows the spec literally and defeats its stated purpose for those scripts; the spec never resolved it. **Minor** |
| L1-6 | D3: "`JwkThumbprintUtil.escapeJsonString` … and the client's `internal.JsonEscaper` implement the same escaping" (claim 2 `OBSERVED: a private JSON string escaper exists in JwkThumbprintUtil and a public internal one in the client`) | checked | confirms | both map `"` and `\` to a backslash pair, `\b \f \n \r \t` to short forms, other chars below U+0020 to lower-case `\u%04x`, everything else (DEL, U+2028/2029, surrogates, non-ASCII) verbatim; only the order of the checks differed. Persisted: claim 2 `corroborated` |
| L1-7 | D2: "returns its messages escaped by that mode" | checked | none | underspecified (list or line, with or without class names); the implementation returns one `" <- "`-joined line of `SimpleName: message`, and escapes the backslash as `\u005C`, which the spec never asked for (a Windows path renders as `C:\u005CUsers`). Defensible, unspecified. **Minor** |
| L1-8 | Done-when "`./mvnw … verify` is green" | not_shown_by_reading | none | needs a run (CI shows it green, below) |
| L1-9 | Done-when "open Sonar read … zero new-code issues and zero hotspots" | not_shown_by_reading | none | needs the Sonar read |

Claims 0 and 3 of the spec's Claim Labels were not tested by this reading and carry no verdict.

**Layer 1 verdict:** findings — 1 major (L1-2), 2 minor (L1-5, L1-7); not shown by reading — 2 (L1-8, L1-9)

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1. Wider unsafe set | `ErrorTextSanitizer.java:416-425` | `ErrorTextSanitizerFormatCharacterTest.java:167` `shouldLogEscapeTextsAtProductionLogSite` drives `HttpJwksLoader.resolveIssuer` with U+200B, U+FEFF and a lone U+D800 and asserts the escaped text in the WARN; the parent sanitiser emits them raw, so it fails there (L2-1, re-read). The class also covers BMP and supplementary Cf, four unpaired-surrogate positions and a positive emoji control | none | checked |
| 2. Unicode-preserving mode and cause chain | `:279-`, `:320-337`, `:369-376` | `ErrorTextSanitizerUnicodePreservingTest`: umlauts and CJK kept, per-class upper-case escapes, exact-max and max+1 cuts, a pair across the cut, a lone high at the cut, a cycle, depth 13 (elided) and depth 10 (no elision), anonymous class name. Mutation check by the leaf: reverting `cut` to the old behaviour fails `shouldKeepUnpairedHighSurrogateAtCut`; dropping the low-surrogate check fails `shouldNotSplitPairAtCut` (L2-2, leaf's reading) | none | checked |
| 3. One JSON string escaper | `JsonStringEscaper.java:54`; `JwkThumbprintUtil`, `PrivateKeyJwtAuth`, `DpopProofGenerator`, `PublishableJwk` | `JwkThumbprintUtilTest` is absent from the diff and still holds the RFC 7638 §3.1 vector (`:42`); `JsonStringEscaperTest` is `JsonEscaperTest` renamed (git R060) with only package, class name, call-site renames and one added test (`shouldPassNonAsciiAndDelThrough`) (L2-3, leaf's reading) | the escaper is new public API in a published package; the spec's declared surface does not list it (L2-4) | checked |
| 4. Tests and documentation | `requirements.adoc`, `error-model.adoc`, `test-impl-mapping.adoc`, ADR-0022 Amendment | n/a (documentation) | four documents left stale (L2-6..L2-9) | checked |

Files the diff touched that no deliverable declares, and how each is explained (L2-5, leaf's reading): Javadoc-only edits for
the widened set in `KeyProcessor`, `JwkKey`, `JweDecryptor`, `HttpJwksLoader`, `TokenSignatureValidator`,
`InboundErrorNormalizer`, `LogSanitizer`, `InsufficientScopeChallengeParser` and `InsufficientScopeChallengeAttackDatabaseTest`
(the outline added them on a Q-Gate finding; message `-003`); call-site retargeting forced by deliverable 3; client
`internal/package-info.java` (its `{@link}` to the removed class would break doclint); `UncheckedThrowBoundaryTest.java:270`
(an allowlist entry the architecture test requires for the new `IllegalArgumentException`); ADR-0022 and
`token-decryption.adoc`. No logic change outside `ErrorTextSanitizer` and the escaper move. No pom is in the diff, so the
client gained no dependency.

Findings:

| Finding | Severity | Claim | Evidence |
|---------|----------|-------|----------|
| L2-1 | info | Done-when (a) is evidenced by a test that fails on the parent | `ErrorTextSanitizerFormatCharacterTest.java:167-190` (re-read) |
| L2-2 | info | the `cut` fix (`cc6571be`) is covered by two discriminating tests | leaf's mutation check, not re-read |
| L2-3 | info | the lane's rename-only claim for `JsonStringEscaperTest` holds | `git` R060, leaf's reading |
| L2-4 | minor | D3 widened the public API of the validation module; `JsonStringEscaper` is not in the spec's declared surface and not listed as public API in the ADR or requirements | `JsonStringEscaper.java:1` |
| L2-5 | info | no unexplained file | see the paragraph above |
| L2-6 | minor | ADR-0022 Decision lines 50-54 still enumerate the old unsafe set, say "a cut that would leave a lone high surrogate keeps one character fewer" and "two forms … and a third"; the Amendment widens the set and adds a fourth form; the cut wording is also inexact after `cc6571be` | ADR-0022 `:50-54` (re-read) |
| L2-7 | minor | `token-decryption.adoc:214` keeps the pre-`cc6571be` sentence "a cut that would leave a lone high surrogate keeps one character fewer" | re-read |
| L2-8 | minor | `doc/commons/README.adoc:73` still calls COMMONS-10..14 "the printable-ASCII escape" though COMMONS-14 is retitled; `doc/commons/architecture.adoc:99-101` lists only `escapeNonPrintableAscii` and omits `escapePreservingUnicode`, `renderCauseChain`, `MAX_CAUSE_DEPTH` (**the lane did not report the `architecture.adoc` omission**) | re-read (grep returns 0) |
| L2-9 | minor | `test-impl-mapping.adoc:167-168` keeps a back-reference to "the former client `JsonEscaperTest`" — accurate, a stale-name risk only | re-read |
| L2-10 | minor | the lane's advisory "`renderCauseChain` class-name branch untested" is half refuted: `shouldRenderAnonymousClassName` covers the empty-simple-name branch; what stays untested is escaping a hostile class name | leaf's reading |
| L2-11 | not_shown_by_reading | the raw-absence loop at `ErrorTextSanitizerFormatCharacterTest.java:183` may be vacuous if `CuiLogger` stores the unformatted template; the first assertion carries the evidence alone | needs a run |

**Layer 2 verdict:** findings — 6 minor (L2-4, L2-6, L2-7, L2-8, L2-9, L2-10); not shown by reading — 1 (L2-11)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `ErrorTextSanitizer.java:335` (`current.getCause()`) and `:352` (`throwable.getMessage()`, re-read) | a `Throwable` subclass whose `getMessage()` or `getCause()` throws (a lazy message builder) | the exception propagates out of `renderCauseChain`, a helper meant for catch and log paths, and masks the original failure; the depth bound does not prevent it | minor |

Clean readings (leaf's reading; the `cut` body was re-read): `cut` and `isUnsafeAt` at every boundary (`maxLength` 0, a pair across the cut, a lone high at the cut, H,H,L, H,L,L, a low at index 0, a supplementary Cf pair); `renderCauseChain` (identity-set cycle detection, the 10th element renders, the 11th adds ` <- ...`, a null message renders the class name alone, a null throwable returns the empty string, each message capped at 256); the JSON escaper's output is byte-identical to both old escapers.

Information (not defects): Cf coverage follows the running JDK's Unicode version, and invisible characters outside Cf stay unescaped (U+034F, the Hangul fillers U+115F/1160/3164/FFA0, U+2800, variation selectors, the spaces U+2000..200A and U+3000) — this meets "every `Character.FORMAT`" as written; `escapePreservingUnicode` is declared `@Nullable` and `appendCauseElement` passes the result straight to `StringBuilder.append`, never null there; `sanitize(String, char, int, String)` does not validate `maxLength` (pre-existing, every caller passes a constant).

**Layer 3 not shown by reading:** L3-2 — a lone surrogate in a DPoP nonce or `htu` becomes `?` when the payload is UTF-8 encoded; the escaper cannot prevent it and whether any caller feeds such a value was not traced (pre-existing, the diff changes no bytes here).

**Layer 3 verdict:** findings — 1 minor (L3-1); not shown by reading — 1 (L3-2)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| `AGENTS.md` § Logging Standards | `CuiLogger`/`LogRecord`, `%s` only, new messages documented | conforms | the diff adds no logger call; the one WARN touched keeps its call site |
| `AGENTS.md` § Javadoc Standards | public API documented with params, returns, exceptions, `@since`; thread safety noted | conforms | `JsonStringEscaper.escape` has no method-level `@since`; its class has one |
| `AGENTS.md` § Javadoc Standards | every package has `package-info.java` | deviates | `validation.util` has none at `4b742470` or `8acd9d22` (re-read: 0); **pre-existing**, the diff adds a public class there |
| `AGENTS.md` § Code Standards | Lombok, modern Java, 4-space indent | conforms | `@NoArgsConstructor(access=PRIVATE)` on `JsonStringEscaper` as on `JwkThumbprintUtil` |
| `AGENTS.md` § Testing Framework | AAA; parameterized tests for 3+ similar variants | conforms | `@ParameterizedTest` / `@MethodSource`; expected escapes built from a `BACKSLASH` constant |
| `AGENTS.md` § Test Class Size | at most 500 lines | conforms | 263 and 337 lines |
| `AGENTS.md` § Documentation Standards | AsciiDoc, `xref:`, key documents current | deviates | `architecture.adoc:99`, `README.adoc:73`, ADR-0022 `:50-54` and `token-decryption.adoc:214` stale (L2-6..L2-8) |
| `AGENTS.md` § Code Standards (`UncheckedThrowBoundaryTest` convention) | a new public throwing method is registered | conforms | `UncheckedThrowBoundaryTest.java:270` (leaf's reading) |
| JSpecify null safety (no explicit `AGENTS.md` rule) | `@Nullable` on nullable parameters and returns; package null-marking | not_shown_by_reading | signatures annotated; `commons.error` and `validation.util` carry no `@NullMarked`; whether the build enforces null analysis was not read |
| `AGENTS.md` § Build | `verify` green; Sonar new-code zero | not_shown_by_reading | needs a build run and a Sonar read |

## Minors kept here (no deliverable)

The default plan profile keeps minor and info findings in the landing record; the one layer-3 defect (L3-1, a minor) is
reported to the operator in this run's summary and becomes a fix-plan only on the operator's word.

| Finding | Severity | File:line |
|---------|----------|-----------|
| L1-5 — ZWJ / ZWNJ / soft hyphen / U+0600..0605 escaped by the "preserving" mode | minor | `ErrorTextSanitizer.java:279` |
| L1-7 — cause-chain shape and backslash-as-`\u005C` unspecified | minor | `ErrorTextSanitizer.java:320` |
| L2-4 — `JsonStringEscaper` is new public API, undeclared | minor | `JsonStringEscaper.java:1` |
| L2-6 — ADR-0022 Decision stale against its Amendment | minor | `doc/adr/0022-…adoc:50-54` |
| L2-7 — pre-`cc6571be` cut wording | minor | `doc/validation/specification/token-decryption.adoc:214` |
| L2-8 — README and architecture table omit the new helpers | minor | `doc/commons/README.adoc:73`, `doc/commons/architecture.adoc:99-101` |
| L2-9 — back-reference to the former client test | minor | `doc/developer/test-impl-mapping.adoc:167-168` |
| L2-10 — hostile class-name escaping untested | minor | `ErrorTextSanitizerUnicodePreservingTest.java:261` |
| L3-1 — `renderCauseChain` propagates a throwing `getMessage()` / `getCause()` | minor | `ErrorTextSanitizer.java:335,352` |
| L3 info — Cf coverage depends on the JDK's Unicode version; invisible non-Cf characters stay | info | `ErrorTextSanitizer.java:416` |
| `validation.util` has no `package-info.java` (pre-existing) | info | `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/util/` |

## Metrics and Anomalies

- Tokens: 23,526,270 (lane's fact; no per-phase figure in the message).
- Duration: 56,424 s of wall clock (about 15.7 h), the longest of this epic's landings so far.
- Anomalies: the finalize ran a `weakened_test` finding on the renamed `JsonEscaperTest` that an operator override cleared
  as a false positive (L2-3 bears the lane out); `refresh-runtime-stamp` returned `refreshed: false` (`model_unknown`), so
  model and effort are the start-time self-reports; the branch was rebased after #980 landed, which added a consumer of the
  class deliverable 3 deleted (message `-001`); an unpaired-high-surrogate truncation defect was caught by two review bots,
  not by the plan's tests, and fixed in-run in `cc6571be` (message `-005`).

## Routing and Merge Behavior

- Review: Sourcery and CodeRabbit raised four inline findings on `ebeec381` (cause-chain separator, unpaired high surrogate at
  the cut — reported twice, truncation marker). Two were accepted with a rationale on their threads (the `" <- "` separator
  is the specified format and parsed by no consumer; the marker is a caller-supplied constant documented as appended
  unescaped), two were fixed in `cc6571be`. Re-read at 2026-12-09T13:34:45Z with `runbook_lane review-gate --pr-number 982`:
  `unresolved_review_threads` 0, `review_body_findings_total` 0, `review_body_findings_handled` 0, `merge_allowed: true`.
  The landing wrote all three `unknown`, which is read as the claim it is, not as a difference. The pull request's comment
  listing reports `unresolved: 4`, but its four unresolved rows are the two review bodies and two issue comments, which
  carry no resolution state; all four inline threads show `resolved: true` (`created_at` 11:27-11:31Z, replies 11:44-12:54Z,
  all before the merge at 13:00Z). **The reviews' bodies named 3 and 1 findings, so a `review_body_findings_total` of 0 is
  the gate parser's count of the current state, not the bodies' own; `review_body_findings_handled` is not re-verified (the
  plan's progress file is gone).**
- CI/merge: 25 of 25 checks pass at the read (`ci checks status`), including `Run JMH Benchmarks` (pass after 880 s; the lane
  reported it still pending when its wait ended, non-required). Merged through the merge queue at 13:00:26Z as `8acd9d22`;
  the branch was rebased onto `main` after #980 and `PublishableJwk` needed the retargeting fix (message `-001`).
- Sonar: the landing carries `unknown`; the lane's narrative says `sonar-roundtrip` confirmed 0 new-code issues (hotspots not
  counted). **Not re-read by this analysis**, so the figure is the lane's own and unmeasured at the merge gate; the
  `build / sonar-build` check passes.

## Reconciliation Actions

- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-19 --status shipped`
- [x] row `pr` stamped — `orchestrator queue --set-row PLAN-19 --field pr --value 982`
- [x] row `landing` stamped — `orchestrator queue --set-row PLAN-19 --field landing --value landings/PLAN-19.md`
- [x] row `plan_marshall_plan_id` stamped — `orchestrator queue --set-row PLAN-19 --field plan_marshall_plan_id --value sanitiser-hardening-and-json-escaping`
- [x] claims 1 and 2 of the spec persisted `corroborated` through `corpus set-verdict` (the layer-1 mapping; L1-2 names no claim label, so nothing is persisted for it)
- [x] epic.md narrative reconciled (queue annotations, decisions, Open Defects, consumer hand-off notes)
- [x] seven candidate-lesson messages dispositioned (see Follow-Ups)
- [x] resume anchor updated; `queue-view.md` regenerated
- [x] `archive-plan` run after the inbox messages were consumed

## Follow-Ups

Plan profile: `default` (`orchestrator profile get`: no pointer, document present). Routing applied: minors and info stay in
the table above; the one layer-3 defect (L3-1) is reported to the operator and is staged only on their word.

- Candidate lessons: `-005` → lesson `2026-12-09-13-001` (token-sheriff-validation, anti-pattern). Discarded: `-002`
  (recurrence of `2026-11-17-06-001`, the finalize test-integrity check reading a non-deletion as a weakened test — here a
  test-class rename), `-006` (the `--path` flag on `architecture search` is not declared; recurrence of the never-invent-flags
  rule), `-007` (unverified: the message itself says the call and staging path were not re-derived and the plan workspace
  is gone). **Held, not consumed:** `-001` (a rebase onto a moved `main` invalidates a delete-or-rename consumer sweep and
  per-deliverable build results), `-003` (a change to a shared sanitiser contract sweeps Javadoc text listing the old set),
  `-004` (plan documents write invisible characters as visible escapes) — all three are plan-marshall-owned and refused here
  as a wrong-store filing; they join the two held from PLAN-18.
- `adr-propose` left one candidate ADR for the user (one public RFC 8259 escaper in `validation.util`); none was created.
  `JsonStringEscaper` is now public API without an ADR line (L2-4).
- A documentation sweep covering L2-6..L2-9 would be one small doc-only plan (four documents). Not staged; the operator's word.
- L1-5 matters to the consumer that motivated the plan: API Sheriff's `RuleSupport.renderForMessage` can be replaced by
  `escapePreservingUnicode` only if ZWJ/ZWNJ/soft hyphen being escaped is acceptable; recorded in the consumer hand-off notes.
