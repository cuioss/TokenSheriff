envelope_version=1
sender_type=plan
sender_id=rb-15-dependabot-pull-requests
epic=quality-report-2026-12
kind=landing
created=2027-01-02T19:42:53Z

```landing-facts
schema=landing-facts/1
plan_id=rb-15-dependabot-pull-requests
epic=quality-report-2026-12
pr=#1120
merge_state=merged
cleanup_owed=false
deliverables_total=2
deliverables_done=2
total_tokens=unknown
harness=claude
model=claude-opus-5-6
effort=not-named
plugin_version=0.1.2373
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=0
review_body_findings_handled=0
sonar_open_new_issues=0
```

# Landing of PLAN-15: the open Dependabot pull requests

## Deliverables

1. `dsl-json` 2.2.0: done with #1120, which contains the commit of #1118. The CI log names the failing rows, 5, 6 and 7, the
   three with a backslash. `ProviderAnswerLimits.duplicateTopLevelMember` uses one reader and one hash. Every removed or changed
   row is in the pull request with its reason, and so is the list of behaviour changes of the library. `verify -Ppre-commit`
   and the native integration tests were green at `e1d30c3d` and again at the final head `9566c15e`, the merge of `main` up to #1125, locally and in CI.
2. Every other Dependabot pull request: #1118 was the only open one, on 2027-01-01 and right before the merge. Dependabot had not
   closed it 16 minutes after the merge, so it was closed by hand with a comment. None is open now.

#1120 is merged as `16778015`, at the fourth try of the queue. Every workflow run of that commit on `main` is green (Maven Build with the
snapshot deploy, Integration Tests, End-to-End Tests, Scorecard).

For the hand-off notes to API Sheriff, Audit Notary and the NiFi extensions, a consumer can notice:

- A member name written with an escape is read as its plain form: userinfo, token, error and pushed authorization answer, JWT
  header, JWKS, discovery. An answer whose only `sub` is written `\u0073ub` was refused and is accepted. Where nothing checks for
  repeats (JWT header, JWKS, discovery, pushed authorization answer), an escaped repeat wins when it comes last, as a plain one does.
- An answer with `sub` beside `su\b` is no longer refused as a repetition.
- Refused now: an `expires_in` above 64 bits (2.1.0 read 36893488147419106832 as 3600), a number in a claim with an exponent
  above the `int` range, and a JWT header or JWKS with an illegal escape in a member name.

- A number that ends in a dot with whitespace behind it (`1. `) was refused by the `double` reader and is read now. Only values of
  ignored JWK members are read that way (`JsonValueReader`, #1122): such a key set is no longer refused.

## Hypotheses

- "One hash covers what the converters of 2.2.0 bind by": CONFIRMED by generating the converters of the mapped types with both
  versions. Those of 2.2.0 call `fillName()` only (12 places); those of 2.1.0 called `fillName`, `fillNameWeakHash` and
  `getLastHash`. The slow path (`bindSlow`) no longer exists.
- `TokenResponseAdversarialTest` in the surface: CONFIRMED. Two rows of
  `shouldNotRejectCredentialOnDuplicateErrorMember` rested on the old hashes and stayed green on 2.2.0 without testing anything.
  CI could not show this, and the spec named only the three userinfo rows.
- A premise corrected: the log of run 53104552938 does name the rows of the failing method.

## Findings

- Own review: a sentence of `doc/client/specification/token-handling.adoc` that described two comparisons, and a missing test for
  the overflow of `expires_in`. Both fixed.
- Sourcery: one thread, malformed JWT JSON accepted after an escaped unknown member. Answered with measurements and not changed;
  Sourcery resolved it. It later marked its comment as
  "Addressed in 9566c15e" with the claim that the JWT parser checks for well-formed JSON now. That is not so: nothing was changed there (Residue).
- CodeRabbit reviewed up to `37f3ad69` without a finding. No reviewer saw the two later commits, `79d1a35c` and `9566c15e` (CodeRabbit was
  rate limited). Both only merge `main`, without a conflict; the own changes are the ones it reviewed.
- Sonar: 0 open, quality gate OK, coverage of new code 84.6 %.

## Decisions taken without asking

- The comparison of names was dropped next to the one of hashes: equal names have equal hashes.
- A test and a sentence in `doc/validation/security-reference.adoc` pin the reading of an escaped `alg` in the JWT header.
- The commit trailer is the one of the session, not the one `resolve` names.

## Questions asked

- Whether the cases 2.2.0 accepts and 2.1.0 refused are acceptable (Standing Constraints). Answer: accept and land.
- After the second drop from the queue: enqueue again, add diagnosis, or fix the test first. Answer: enqueue again.
- After the third drop: how to go on. By the time of the answer #1121 was merged into the branch. Answer: enqueue, and once more if only
  the unstable TLS test (Residue) drops it.

## Residue

- `BffLoginSpecIT.shouldStartLoginAtIdentityProvider` dropped #1120 from the merge queue three times (runs 53214551230,
  53217541193, 53273089603) and #1115 once (52958925409, with `dsl-json` 2.1.0). Fixed by #1121, by another session. Cause as that
  session reports it, not checked here: the realm files defined no HS512 key, Keycloak created it on first use, two first
  requests at the same moment created two, and the running login was answered with 200 "Your login attempt timed out". A new
  runner image changed the class order and so made the case likely. `main` with the fix was merged into #1120 and every gate passed again.
- Unstable test of #1121: `BackChannelHostnameVerificationTest.shouldRefuseSanMismatchByDefault` failed once in CI (run 53324912133,
  line 226): the cause chain held a `ClosedChannelException` instead of the certificate error. Green on the one rerun. The session
  of #1121 fixes it with #1127.
- One Dependabot alert is open on 2027-01-02: 146 (high, `io.jsonwebtoken:jjwt-impl`, `bom/pom.xml`, no fixed version).
  Alert 151 (low, `glob`) was closed by #1125.
- No check for well-formed JSON stands in front of the JWT header, payload and JWKS parser, with either version. Of the same
  malformed headers 2.1.0 accepted 778 and 2.2.0 accepts 702. The client has such a check (`requireWellFormed`).
- `WellKnownConfigurationConverter.isSecurityLimitViolation` looks for "Digits buffer limit exceeded", which neither version
  of the library writes; both write "Too many digits detected in number". Found by the review, not changed.
- The pushed authorization answer has no check for repeated members, unlike the token, error and userinfo answer.
- Runbook: `main` moved by #1121, #1122 and #1125 while the pull request was ready, and each move cost a round of all gates. After the sessions
  were asked to hold their merges, one round was enough.
