# PLAN-19: Sanitiser hardening and JSON escaping

epic: client-framework-aspects
workstream: WS-06

> Staged plan spec — one shippable unit of work, ready for `/plan-marshall` hand-off.
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no
> brief, so every per-plan carry is authored here and nowhere else.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and
> hand-off contract.

## Objective

Harden `ErrorTextSanitizer` against log forging and disguising (CWE-117) beyond its current bidi ranges, add
an escape mode that keeps printable non-ASCII text readable, and add a helper that renders an exception's
cause chain with every message escaped. API Sheriff keeps its own escaper (`RuleSupport.renderForMessage`)
because the library leaves Unicode format characters and lone surrogates unescaped and escapes every
non-ASCII character. Also remove the library's own duplicate JSON string escaper.

## Deliverables

1. **Wider unsafe set.** Escape every `Character.FORMAT` character (zero-width characters, BOM, tag
   characters, not only the bidi ranges U+202A-U+202E and U+2066-U+2069) and every unpaired surrogate, in
   all `ErrorTextSanitizer` entry points. Keep existing outputs for inputs that contain none of these.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
2. **Unicode-preserving escape mode and cause chain.** An entry point that escapes control characters,
   line separators U+2028/U+2029, format characters and lone surrogates while leaving printable non-ASCII
   as written, with the caller's length cap and truncation marker. A helper that walks an exception's
   cause chain (cycle-safe, bounded depth) and returns its messages escaped by that mode.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
3. **One JSON string escaper.** `JwkThumbprintUtil.escapeJsonString` (validation) and the client's
   `internal.JsonEscaper` implement the same escaping. Keep one implementation in the validation module
   and have the other delegate or be removed; the thumbprint bytes must not change.
   - Skills: pm-dev-java:java-core
   - Persona: implementer
4. **Tests and documentation.** Per-character tests for each newly escaped class; the old-output
   regression set; the Unicode-preserving mode with umlauts and CJK kept; cause chains with a cycle and
   with deep nesting; thumbprint test vectors (RFC 7638 §3.1) unchanged. Update the COMMONS requirement for
   the sanitiser (next free id if a new one is needed, allocated at write time) and the test mapping.
   - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: module-tester

**Done when:**

- A test logging a value with U+200B, U+FEFF and a lone U+D800 shows each escaped; it fails at
  `6faf79a5`.
- The existing `ErrorTextSanitizer` and `JwkThumbprintUtil` tests hold at `6faf79a5` and after,
  unchanged.
- `./mvnw -pl token-sheriff-validation,token-sheriff-client -am verify` is green.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Escaping only widens: no character escaped today may become unescaped in an existing entry point.
- Additive public API; the client module keeps compiling against validation without new dependencies.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: `ErrorTextSanitizer` offers `sanitize(String)`, `sanitize(String, char, int, String)` and `escapeNonPrintableAscii(String, int, ...)`, all through one private `isUnsafe` test — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/error/ErrorTextSanitizer.java` § lines 114-197.
- HYPOTHESIS: `isUnsafe` covers controls and the bidi ranges U+202A-U+202E and U+2066-U+2069 but not other `Character.FORMAT` characters or lone surrogates — confirm/refute at `ErrorTextSanitizer.java` § `isUnsafe` (verify-at-outline; reported by the 2026-12-06 analysis).
  - verdict: corroborated | checked_at: 8acd9d22fac6f98995111432ac926a36960aab14 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: ErrorTextSanitizer.java at 4b742470:244 isUnsafe was isControlCharacter||isUnicodeLineSeparator||isBidiControl with a per-char loop and no surrogate handling, so neither other Character.FORMAT characters nor lone surrogates were escaped (three-layer read, L1-1; merged code at 8acd9d22 adds isFormatCodePoint)
- OBSERVED: a private JSON string escaper exists in `JwkThumbprintUtil` and a public internal one in the client — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/util/JwkThumbprintUtil.java` § `escapeJsonString` (line 123) and `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/JsonEscaper.java` § line 38.
  - verdict: corroborated | checked_at: 8acd9d22fac6f98995111432ac926a36960aab14 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: Both escapers existed at the baseline and mapped every character identically (quote and backslash to a backslash pair, b f n r t short forms, other controls below U+0020 to lower-case u%04x, everything else verbatim); only the case order of the checks differed (three-layer read, L1-6; merged JsonStringEscaper.java:54)
- OBSERVED (consumer side): API Sheriff escapes format characters and lone surrogates and keeps printable non-ASCII in `RuleSupport.renderForMessage`, plus an escaped cause chain — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/config/validation/rule/RuleSupport.java` § lines 153-276; its PR #663 kept it because `escapeNonPrintableAscii` escapes all non-ASCII.

## Expected Surface

- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/error/ErrorTextSanitizer.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/util/JwkThumbprintUtil.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/JsonEscaper.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/error/`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/util/` — thumbprint tests (verify-at-outline)
- OBSERVED: `doc/commons/requirements.adoc` [append]
- OBSERVED: `doc/developer/test-impl-mapping.adoc` [append]

## Dependencies and Sequencing

- Depends on: PLAN-14
- Sequencing note: PLAN-14 edits `internal/JsonEscaper.java`, part of this plan's JSON-escaping duplication. Transferred 2026-12-07 from `consumer-seams-0-9-11` PLAN-03.
- Overlaps with: PLAN-17 and PLAN-18 through appends to `doc/developer/test-impl-mapping.adoc`.
- Adjacent to: PLAN-16 deliverable 7 edits `doc/commons/requirements.adoc`
  (the "Former identifiers" intro) — append here vs. rewrite there; sequence if both run at once.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-19-sanitiser-hardening-and-json-escaping.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
