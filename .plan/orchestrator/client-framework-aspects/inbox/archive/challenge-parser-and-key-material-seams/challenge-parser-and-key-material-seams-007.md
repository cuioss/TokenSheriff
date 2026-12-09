envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:21Z

component=token-sheriff-client
category=improvement
created=2026-12-09

# Derive the accepted-case set of a key-type test from the enum, with an exhaustive switch

CodeRabbit flagged `PemKeyPairLoaderContentTest` (PR #980) for a hand-listed set of accepted key types. The fix derives the accepted cases from `KeyType.values()` with an exhaustive switch, as `PemKeyPairLoaderTest.supportedKeyPairs()` already does.

## Solution

When a test must cover every supported variant of an enum, build its parameter source from the enum and switch exhaustively over it, so adding a constant fails compilation or the test instead of silently leaving the new variant uncovered.

## Impact

A hand-written list drifts from the enum and the gap is invisible until a variant ships untested.
