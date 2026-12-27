envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:22Z

component=token-sheriff-client
category=bug
created=2026-12-09

# The scheme of an HTTP challenge is separated by 1*SP: a tab is OWS elsewhere but not here

CodeRabbit (PR #980, second round) flagged that the multi-challenge lexer accepted a horizontal tab between the auth-scheme and its credentials. RFC 9110 gives `challenge = auth-scheme [ 1*SP ( token68 / #auth-param ) ]`, so only SP separates the scheme, while HTAB is optional whitespace around list elements. The same round also produced two Sonar `java:S3398` findings (single-use private helpers that belonged inside the nested reader class). The fix made the scheme separator SP-only, kept HTAB as OWS elsewhere, added a refusal test and moved the helpers into `ChallengeListReader`.

## Solution

Treat each grammar position separately: a character that is optional whitespace in one production can be forbidden in another. Test the forbidden position explicitly, and give a helper the narrowest scope that uses it, so Sonar S3398 does not fire on the review-driven refactor.

## Impact

A permissive separator lets a malformed challenge parse as valid; and a late helper extraction produced avoidable Sonar findings on the head that was pushed for the fix.
