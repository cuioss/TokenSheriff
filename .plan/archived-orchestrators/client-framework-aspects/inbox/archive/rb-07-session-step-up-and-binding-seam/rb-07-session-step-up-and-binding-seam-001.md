envelope_version=1
sender_type=plan
sender_id=rb-07-session-step-up-and-binding-seam
epic=client-framework-aspects
kind=landing
created=2026-12-22T23:31:53Z

```landing-facts
schema=landing-facts/1
plan_id=rb-07-session-step-up-and-binding-seam
epic=client-framework-aspects
pr=#1022
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=high
plugin_version=0.1.2311
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=25
review_body_findings_handled=25
sonar_open_new_issues=0
```

# Landing: PLAN-07 session step-up and binding seam

Pull request #1022, merged through the merge queue as `aab711a7` (55 files, +9,154 / −176). Final head of the branch:
`4e6388c8`. Worktree removed, branch pruned locally and on the remote, main checkout on `main` at `aab711a7`.

## Deliverables

All five are done; one pull request (#1022).

1. **SESSION-8, step-up into the same session** — `SessionStepUp` (`begin` / `complete`), `StepUpStart`,
   `StepUpCompletion`, `VerifiedStepUp`, `SessionStepUpLimits`, `internal.StepUpTransactionStore`. Opaque pending
   action bounded in size, never parsed; single-use transaction with a bounded lifetime; a result for another `iss` or
   `sub` refused; never-creating compare-and-set that re-issues the handle, so a logout during the step-up wins; silent
   satisfaction through the stored-session check; PAR through `Initiation.pushed` (`StepUpHandler.initiatePushed`).
   `amr` is stated as not checked.
2. **SESSION-9, cookie-level binding seam** — `SessionCookieBinding` (raw `Cookie` header in, `Set-Cookie` values out)
   with `ServerSessionCookieBinding` layered over `SessionBinding`; the name `SessionBinding` is not reused. A handle
   re-issue keeps the session's identity; `IdpTermination` declares whether the binding can end a session for the IdP;
   `endAll` takes the CLIENT-35 `LogoutSessionSelector`.
3. **SESSION-10, session-info view** — `SessionInfoView`, `SessionInfoClaimFilter` (validated at construction),
   `SessionInfoClaimSource` (native claim types from `TokenValidator#getRawClaims`), `SessionInfoContributor`,
   `SessionInfoOutcome`. `401` problem JSON without a session, `403` outside the allowlist, `Cache-Control: no-store`
   on every outcome, `resolve` only.
4. **Tests** — 557 tests in the module at the head (499 at the first commit, 13 new test classes then, more since).
5. **Documentation** — `doc/session/requirements.adoc` (SESSION-1 to SESSION-10 complete), `architecture.adoc`,
   `threat-model.adoc`, `doc/developer/test-impl-mapping.adoc`, ADR-0033 follow-up `[#follow-up-cookie-seam]`.

"Done when", each as written:

- (a) `clean verify -pl token-sheriff-session -am` through the build skill at `4e6388c8`: success, 6,367 tests,
  session 557, both JaCoCo checks "All coverage checks have been met".
- (b) The new test classes do not compile at the PLAN-06 merge commit `f11ca9a7`: 64 "cannot find symbol" errors for
  the new types (after a first run that failed for the wrong reason, the `_` variable, was discarded).
- (c) The module documentation lists SESSION-1 to SESSION-10 complete.
- (d) The cookie-mode follow-up is recorded as not needed (ADR-0033 Q6, `[#follow-up-cookie-seam]`; SESSION-9 states
  that this seam is what keeps API Sheriff's cookie mode possible). A stateless sealed-cookie binding in the tests
  runs the step-up and the view over the seam.
- (e) Sonar read at `4e6388c8`, analysis revision equal to the head: 0 open new-code issues, 0 hotspots left to
  review, so no rule is left open. Quality gate `OK`, new-code coverage 98.9 %.

Gates at `4e6388c8`: `verify -Ppre-commit`, `verify`, integration tests, pull request checks (23, none failing),
review gate `merge_allowed: true`, Sonar as above.

**Security audit (the spec's extra gate).** A second fresh agent with `plan-marshall:persona-security-expert` audited
the diff at `413b8350`, before the pull request was opened, and reported only. No critical or high finding; ten low or
informational ones:

- S1 one user saturates the transaction store across re-logins — fixed (bound per subject, capacity reserved before
  the request is built; later extended to slots reserved per owner).
- S2 a cookie name without `__Host-` — fixed (prefix required; a duplicate cookie of the name is no session).
- S3 quadratic scan of a hostile `Cookie` header — fixed, with a test.
- S4 a logout under the cookie a step-up just retired ends nothing — first documented only, then fixed in `92ac0801`
  when the first review raised it again.
- S5 `begin` answers "satisfied" for a challenge without a constraint — fixed (refused).
- S6 an in-flight refresh writes the old grant's claims onto the stepped-up record — fixed (`reissue` with the tokens
  is one step under the session lock).
- S7 the grant is not tied to the transaction by the module — fixed (nonce compared in constant time).
- S8 a contributor supplies a protocol claim name while the ID token does not validate — fixed (`PROTOCOL_CLAIMS`).
- S9 a completed step-up drops the previous grant unrevoked — documented as residual risk.
- S10 threat-model gaps — documented.

A fresh agent with the code-reviewer persona checked the diff against every "Done when": no blocker; thirteen points,
fixed where they held (R11, nullable record components, left as the null-safety standard has it).

## Hypotheses

- API Sheriff's `SessionBinding` is framework-neutral — confirmed (`API-Sheriff …/bff/session/SessionBinding.java:71-72`).
- Its user-info endpoint is framework-agnostic, resolve-only, with an allowlist — confirmed
  (`UserInfoEndpoint.java:76-78,148,162-170`).
- Its step-up merges into the live session after a silent-satisfaction check — confirmed
  (`StepUpCoordinator.java:50-79,207-211`).
- `reissue` is a compare-and-set on record and handle generation — confirmed (`SessionBinding.java:140-157`).
- `doc/LogMessages.adoc` only if log records are added — none added (the module logs at DEBUG only); not touched.
- Verify-first clause — ADR-0033 (Q5, Q6, Q11) and the landed PLAN-05 and PLAN-06 (`f11ca9a7`, #1009) were read
  before scoping.
- False premises, corrected in the work: a `ResolvedSession` could not be built outside its package, so no binding
  outside the module was possible (`ResolvedSession.of`, with a binding-owned state); the handle seam had no token
  read (`SessionBinding.tokens`); and "a retired handle ends nothing" of PLAN-06 made a logout lose against a
  step-up, against the spec (see Decisions).

## Findings

- Five CodeRabbit reviews (15:35Z, 16:42Z, 18:16Z, 19:14Z, 20:35Z on 2026-12-22). Ten inline threads, all answered
  and resolved. 25 findings in review bodies by my own count (7 + 6 + 5 + 6 + 1), each answered in one of five
  comments on the pull request. The review gate reported `review_body_findings_total: 0`: it parsed none of them.
- Fixed from reviews: store time kept monotone; `Max-Age` rounded up; slot reservation, also per owner; the latest
  retired handle still ends the session, and an end that found its session ends it by id; `auth_time` read as a
  NumericDate with FLOOR in both readers; `tokens` reads nothing under a retired handle; the refresh back-off bound to
  the refused refresh token; the refresh preflight through the handle check; deadline saturation at `Instant.MAX`.
- Declined or documented as residual risk: the displaced grant is not handed back for revocation; a refresh can still
  start between the preflight and the engine's own read; the back-off is best effort across a step-up; a token store
  that fails during the engine's cleanup can cost the stepped-up grant; a lost completion response strands the
  stepped-up session until the previous cookie ends it; of two step-ups of one session the one that completes last
  states the session's authentication.
- One statement of mine on the pull request was wrong and is corrected there: the third comment said
  `SessionInfoViewTest` pins the exact content of `PROTOCOL_CLAIMS`; it checked eight of fifteen names. The test now
  pins the exact set.
- Sonar's first read (at `435d5d3e`) listed 19 new-code issues with the quality gate `OK`: `java:S5778` (15),
  `java:S6206`, `java:S1452`, `java:S107`, `java:S1192`. All fixed in `4d83c0d6`, none dismissed.
- 28 mutations of the hardening and review fixes each turned the intended test red.
- Changed lines of the session main sources: 604 of 611 covered, 259 of 262 branches. Not reachable by a test:
  `ServerSessionCookieBinding` 207–208 and 240, `SessionStepUp.Transaction.toString`, `ValidatedIdTokenClaims` 62
  (one branch) and 99–100, the `NoSuchAlgorithmException` of SHA-256 in `StepUpTransactionStore`, `SessionInfoView`
  235 (one branch).

## Decisions taken without asking

- **Commits no reviewer saw:** `b19d8a14` (merge of `origin/main` `7b0a2e1a`), `1469acc4` (Javadoc, three documents
  and one test for the fifth review's finding) and `4e6388c8` (merge of `origin/main` `a40a9e66`, one line of the
  root `pom.xml`). CodeRabbit paused its reviews after `4d83c0d6`; `resolve` marks it
  `review_complete_after_handling`.
- Names and shape of the seam: `SessionCookieBinding`, `ServerSessionCookieBinding`, `IdpTermination`,
  `BoundSession`; the code exchange is a consumer-supplied `Exchange`, so the consumer keeps client authentication,
  DPoP and the stored token.
- Additions to PLAN-06 types: `ResolvedSession.of` / `isResolvedBy` / `bindingState`, `SessionBinding.tokens`,
  `SessionBinding.reissue(…, tokens)`.
- **Changes to PLAN-06 contracts:** the latest retired handle still ends the session (it resolves nothing else);
  `SessionBinding.tokens` reads nothing under a retired handle; `SessionRefreshCoordinator` binds its back-off to the
  refused refresh token and answers `GONE` for a retired handle before it refreshes; a token write that fails during
  a re-issue ends the session with the cause `LOGOUT`.
- `amr` is not checked (a challenge names `acr_values` and `max_age` only); it is reported in `VerifiedStepUp`.
- A step-up takes `acr`, `amr` and `auth_time` as one set from the new ID token; one it omits is cleared.
- Of two step-ups of one session, the one that completes last states the session's authentication, also when it is
  the older of the two. Refusing the older result was weighed and not taken.
- `__Host-` prefix mandatory; a duplicate cookie of the name is no session; `Max-Age` rounded up.
- Transactions bounded per subject and in total; reserved slots counted, at most twice the per-user bound.
- Contributor rules: never a protocol claim, never beyond the allowlist, a validated token claim wins. An ID token
  that is absent or does not validate gives `200` with the metadata only. Expired ID tokens are remembered, so a
  polled view does not log one warning per poll.
- `SessionInfoClaimFilter` is a record and `SessionInfoContributor.contribute` returns `Map<String, Object>` (Sonar).
- The JaCoCo class list of `session-lifecycle-coverage-check` is extended by the new classes, with a negative
  control.
- No new `LogRecord`, no new dependency.
- **Edited outside the expected surface:** `token-sheriff-client` (`StepUpResultVerifier` reads `auth_time` as a
  NumericDate, with its test and one sentence of CLIENT-12 in `doc/client/requirements.adoc`), ADR-0033, and
  `doc/README.adoc`.
- `origin/main` was merged in three times (`af1051bb`, `7b0a2e1a`, `a40a9e66`); the gates were repeated each time.
- The integration tests at `1469acc4` ended as `timeout` once (1,240 s under the learned bound, while another
  session's build loaded the machine; 6,796 tests passed, none failed) and were run once more with `--timeout 2700`.

## Questions asked

- One: `executor-skew` answered `skew` at setup (executor 0.1.2311, lane 0.1.2312), and the runbook says to stop.
  The user answered "ignore skew, continue".

## Residue

For a follow-up:

- **Engine (`token-sheriff-client`):** `TokenStore` / `TokenLifecycleManager` have no exchange that hands back the
  displaced grant and no refresh that takes the expected grant. Four residual risks of the threat model rest on that:
  the displaced grant is not revoked, the refresh window between preflight and the engine's read, the best-effort
  back-off, and the fail-closed clear on a store that cannot be read.
- **Sealed-cookie binding (API Sheriff):** a binding that holds only a key cannot observe that a session ended, so
  the logout-wins rule and the end by the previous cookie do not hold over it. The consumer that adopts the seam has
  to state that or give the binding a way to observe ends.
- **Step-up ordering:** "the last completion wins" is my decision; a rule that keeps `auth_time` monotone would be a
  change of SESSION-8.
- The unreachable lines and branches listed under Findings.

What the runbook missed or got wrong:

- `build_server wait` prints `status: success` for the call itself; the job's state is `job_status`. The runbook says
  "until the status is terminal". I read the wrong field for five builds and went on while they ran; I then read the
  terminal state of each (all `success`, exit code 0) before relying on any of them.
- `review-gate` parsed 0 of 25 review-body findings, so no `--disposition` could attach; the comments are the record.
- CodeRabbit reviewed after every push and raised new findings each time, five rounds in all, and then paused itself.
  With three merges of `origin/main` on top, the gate cycle of about an hour ran nine times.
- The learned bound of the integration-test command (1,240 s) is too tight when a second session builds on the
  machine.
