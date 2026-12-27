envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:20Z

component=token-sheriff-client
category=bug
created=2026-12-09

# Optional whitespace in an HTTP challenge list is SP and HTAB only, never Unicode whitespace

CodeRabbit flagged the strict challenge-list path of `BearerChallengeParams` (PR #980): trimming parameters with a general whitespace test would accept a U+2003 (em space) before a parameter. RFC 9110 defines OWS as SP and HTAB. The fix trims only SP and HTAB outside quoted values, so a U+2003 refuses the value, and a regression test covers it.

## Solution

In a strict header lexer use an explicit `' '` / `'\t'` test for optional whitespace. Do not use `String.strip()`, `trim()` of a wider class, or `Character.isWhitespace`, which admit characters the grammar does not.

## Impact

A lenient trim in a security-relevant header parser turns a malformed header into an accepted one, which is the strict-by-default contract this seam exists to keep.
