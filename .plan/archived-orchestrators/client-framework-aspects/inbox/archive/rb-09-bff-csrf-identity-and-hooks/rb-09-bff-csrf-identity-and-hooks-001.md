envelope_version=1
sender_type=plan
sender_id=rb-09-bff-csrf-identity-and-hooks
epic=client-framework-aspects
kind=landing
created=2026-12-23T21:29:02Z

```landing-facts
schema=landing-facts/1
plan_id=rb-09-bff-csrf-identity-and-hooks
epic=client-framework-aspects
pr=#1040
merge_state=merged
cleanup_owed=false
deliverables_total=7
deliverables_done=7
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=high
plugin_version=0.1.2315
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=17
review_body_findings_handled=17
sonar_open_new_issues=0
```

## Deliverables

Pull request #1040, merged through the merge queue as `ea419013` (head `eeef2eeb`, 74 files or fewer; the reviewer
limit of 100 was not reached).

1. BFF-4 CSRF check: done. Router handler ahead of the authentication on every unsafe request that carries the session
   cookie's name; logout checks itself; callback and back-channel receiver are the two exceptions; no disabling knob.
   Optional token (`sheriff.bff.csrf.token.enabled`, header `X-CSRF-Token`).
2. BFF-5 SecurityIdentity: done. `BffAuthenticationMechanism`, `BffIdentityProvider` over the framework-free
   `SessionGate`. A refused request does not move the idle deadline (test in `SessionGateTest`).
3. BFF-6 hooks and BFF-7 answers: done (`ReturnAddressPolicy`, `SessionAugmentor`, `SessionViewContributor`,
   `StepUpRequirement`, defaults replaceable).
4. Tests: done. 581 tests in the runtime module and 30 in the deployment module at the head; 7999 in the reactor.
5. Documents: done. `doc/bff/requirements.adoc`, `architecture.adoc`, `threat-model.adoc`; prefix `BFF` in
   `RequirementIdSources`; log-message ranges; README links.
6. BFF-10 token refresh: done. At most one token request per session in 30 seconds, decided one request at a time.
7. PLAN-08 minors (a) to (f): done. Seen failing at the PLAN-08 code: (a) 502 instead of 400 with the real
   `CredentialRejectedException` and `ClientAuthenticationFailedException`, for login and step-up; (b) Strict
   replacement; (d) a token of 6300 characters sent to a booted application; (f) no WARN 107. Exceptions: (c) and (e)
   were not seen failing at `b58a0ba8`; their tests assert the behaviour at the head.

## Hypotheses

- The spec copy named in the call and the copy `spec_source` names differ (`spec_differ: true`): the main-checkout
  copy lacks deliverable 7. The run followed the copy named in the call.
- Quarkus hands every request to a route paused. A `pause()`/`resume()` pair in a handler loses the body, and
  `request.body()` hangs; a body is read with `handler`/`endHandler`. Found by the boot test, not by reading.
- The integration-tests module does not depend on the BFF modules (no hit for `bff` in its pom).

## Findings

- For the session module (follow-up, recorded as residual risks in `doc/bff/threat-model.adoc`):
  - `SessionRefreshCoordinator` checks the handle when it reads the bundle; `TokenLifecycleManager` selects the bundle
    again by session id. A step-up between the two lets a refresh asked for under the old handle act on the elevated
    grant, and a final refusal then ends the elevated session.
  - The coordinator recognises only the handle the last reissue retired. A request under a handle retired two step-ups
    ago gets `GONE`, and the BFF clears the cookie of a live session.
  - `GONE` also clears the cookie when a newer login replaced the session in the meantime.
- `Paths.isOwn` counts the paths of features that are switched off.
- An `AuthenticationFailedException` thrown by an application's augmentor is swallowed by the mechanism.
- `allow-forwarded=false` is not read for (f); "honoured" means `quarkus.http.proxy.proxy-address-forwarding=true`.
- `review-gate` reported `review_body_findings_total: 0`; the review bodies held 17 findings (own count: 10 in the
  first review, 1 in its follow-up, 6 in the review of `6675b3e7`). Each is answered in a comment on the pull request.
  Inline threads: 11, all resolved.
- Sonar: first read listed 4 issues (S8491, S2147 twice, S9357), fixed in `be5186d3`. At `eeef2eeb`: 0 issues,
  0 hotspots, quality gate OK, new coverage 97.4 %.

## Decisions taken without asking

- Design: thin mechanism and provider over `SessionGate`; CSRF handler at router order -250; literal OR of trusted
  `Origin` and `Sec-Fetch-Site: same-origin`; trusted origins are the redirect URI's origin plus
  `sheriff.bff.csrf.trusted-origins`; token stateless, HMAC keyed per process.
- `recordAccess` at admission: a later 403 by a role policy counts as access. The admission is built from a read made
  after the access.
- Refresh: bound of 30 seconds after a refresh or a refused one; 64 striped locks; side table bounded by
  `max-sessions`; it remembers the last 1,024 ended sessions so that a late refresh records nothing.
- Augmented sessions without their values fail closed; augmentor values under identity-attribute names are dropped.
- `ReturnAddressPolicy`: the answer is used unchanged, carried in the cookie up to 512 bytes of UTF-8, otherwise `/`.
- DPoP-bound sessions are not refreshed. Tokens of a login that fails after redemption are not revoked.
- Review findings declined with reasons in the first round: 5 (body findings 4, 5, 6, 8, 10); the reviewer accepted
  them.
- The integration-test command ran once, at `46729898`, green. It was not repeated for the later commits: they
  change only the BFF modules and documents, which its reactor does not contain. The CI integration and end-to-end
  checks passed at every pushed head.
- Reviewer coverage: CodeRabbit's last formal review is of `6675b3e7`. It was rate-limited afterwards; `33ea6649`,
  `948f75c3` and `eeef2eeb` were checked by it in comment replies only ("I checked `948f75c`", "I checked
  `eeef2eeb`"), not in a formal review.
- Sourcery refused the size (6,010 changed lines above its 2,500); it is optional, no split.
- Executor 0.1.2315 against a lane of 0.1.2316: continued under the owner's decision of 2026-12-22.

## Questions asked

None.

## Residue

- Follow-up for the session module: the two retired-handle findings above.
- (c) and (e) have no red run at `b58a0ba8`.
- Runbook: see the note to the user (paused requests under Quarkus; `-pl <runtime> -am` fails the extension
  dependency check, the deployment module must be the target; a `+`-joined `-Dtest` pattern ran no test and reported
  success; three formatter rewrites each cost one more `verify`).
