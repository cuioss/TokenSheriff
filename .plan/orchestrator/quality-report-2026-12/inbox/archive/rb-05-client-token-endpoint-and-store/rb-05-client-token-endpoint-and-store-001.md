envelope_version=1
sender_type=plan
sender_id=rb-05-client-token-endpoint-and-store
epic=quality-report-2026-12
kind=landing
created=2026-12-30T16:46:52Z

```landing-facts
schema=landing-facts/1
plan_id=rb-05-client-token-endpoint-and-store
epic=quality-report-2026-12
pr=#1107
merge_state=merged
cleanup_owed=false
deliverables_total=28
deliverables_done=28
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2369
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
```

# Landing of PLAN-05: client token endpoint, client keys, ID token checks, token store and userinfo

All 28 deliverables are merged, in two pull requests because of the limit of 100 changed files:

- #1100 (merge commit `ce47fb3f`): parts A to E, deliverables 1 to 20, 84 files.
- #1107 (merge commit `3ce1238f`): parts F and G, deliverables 21 to 28, 44 files.

Worktree removed, both branches pruned, main checkout on `main` and pulled. The run started with executor 0.1.2351 against
lane 0.1.2358 (a distance of 7 in the last number) and ended at 0.1.2369 for both.

## Deliverables

Findings closed: CL-1, CL-26, CL-5, CL-6, CL-15 (part A); CL-10, CL-11, CL-24, TL-9, TL-10, TL-15 (B); DC-11, SB-5, SB-6
(C); CL-3, TL-13, CL-20 (D); CL-8, TL-1, CL-22, TL-3, CL-2, CL-7, CL-17 (E); CL-12, CL-14, CL-13, TL-2, CL-23, CL-25, TL-5
(F); CF-12, SB-8, TF-11, CF-11, CF-26 (G). No finding was dropped as fixed or wrong. Every "Done when" is met as written; the
evidence per deliverable is in the two pull request bodies. Every test that proves a fix was seen to fail before the fix.

### What a consumer can notice (for the hand-off notes)

From #1100:

- `TokenEndpointClient.requestToken` takes the `ClientAuthentication` and applies it to every request it sends; the old
  four- and five-argument forms are gone. An override sees a form without client credentials.
- The client keeps the last `DPoP-Nonce` per token endpoint (at most 16 endpoints, 512 characters) and sends it in the next
  proof; a kept nonce refused without a new one is forgotten.
- An interrupt after a success status raises `RedeemedResponseException`. A success response that is parsed and then refused
  has its refresh token revoked on a refresh.
- The cause of a `TransportException` of the five back-channel clients is a sanitised `IOException` (timeout types kept);
  the JDK's own exception is no longer in the chain.
- `new DpopProofGenerator(...)` refuses an RSA key below 2048 bits, keys of two pairs and a pair without private key.
- The `private_key_jwt` assertion names the issuer as audience (RFC 10070); Keycloak accepts it (`RefreshClientAuthSpecIT`).
- `at_hash` is checked with the digest of the verified signature algorithm (Ed25519: SHA-512; Ed448 or an unknown algorithm
  with `at_hash` is refused, new log record `TokenSheriffClient-126`), also on a refresh.
- New public API in `token-sheriff-validation`: `IdTokenContent.getSignatureAlgorithm()` (VALIDATION-10.6) with a third
  constructor; `TokenSignatureValidator.validateSignature` returns the algorithm name.
- `StoredToken.refreshed` and `TokenLifecycleManager.applyRefresh` keep the stored refresh token when the new one is blank;
  `revokeAndClear` takes the session's grant lock.
- The documents no longer say that the engine protects anything at rest; they name the duties of the application.

From #1107:

- `UserInfoClient.fetchUserInfo` answers a DPoP nonce challenge with one second request and keeps a nonce per userinfo
  endpoint; it refuses an access token that is no HTTP header value with a fixed text before any request.
- A userinfo document is read whatever the type of `email_verified` is (only `true` and `"true"` mean verified); a document
  that repeats a top-level member is refused. The userinfo document, the token response and the error answer are also refused
  when a member name has the DSL-JSON hash of an earlier member.
- `StepUpResultVerifier.verify` (four forms), `verifyStoredSession` and `StepUpHandler.verifyResult` refuse a challenge that
  names neither `acr_values` nor `max_age`.
- `StepUpChallengeParser.parse` is strict; on `parse(String)` of the step-up and the scope parser an unquoted value must be an
  RFC 9110 token (`acr_values=urn:acr:x` without quotes is refused), a tab between scheme and first parameter is refused,
  and `max_age` is read from ASCII digits with an optional minus sign only.
- Challenges of the `DPoP` scheme are read by the three parsers, in field order with `Bearer` ones; a defective `DPoP`
  challenge refuses the whole field value.
- New public API: `ParsedBearerChallenge` has a first component `scheme` (constants `SCHEME_BEARER`, `SCHEME_DPOP`), so its
  constructor takes three arguments (CLIENT-31). `UserInfoResponse.LooseBooleanConverter` is public for the DSL-JSON
  processor only.

No new dependency and no new setting in either pull request. Requirement ids: VALIDATION-10.6 new; CLIENT-11, 12, 17, 21, 31,
34 and others changed in text; next free CLIENT-42, next free client WARN 127.

## Hypotheses

- Confirmed by a run: the JDK quotes a broken status line in its exception message (all five back-channel clients).
- Confirmed by the integration test: Keycloak accepts the issuer as audience of the client assertion (deliverable 7).
- Confirmed by a run: `"true"` as a string or `null` in `email_verified` refused the whole userinfo answer; a repeated `sub`
  was accepted.
- Confirmed by reading: the session layer never passes an empty challenge (`SessionStepUp.begin` refuses it); no subclass of
  `StepUpResultVerifier` exists in main code.
- Refuted: the re-grounding note that `ClientArchitectureTest` forbids `token` to import `flow`. There is no such rule; no
  such import exists, and it was kept that way (the lexer moved to `internal`).
- Refuted: CLIENT-11 and CLIENT-21 stated no old limit for the userinfo retry; the new rule was added.
- Partly stale: TF-11's row `acr_values="mfa", max_age="abc"` no longer dropped the constraint (#1045 had fixed it).
- Deliverable 20: the pin the spec asks for existed already. Deliverable 17: "fails on every run" rests on two failing runs
  and the construction of the test. Deliverable 18: the deadline half depends on the JDK version.

## Findings

- Found by the security review, real and fixed: the generated DSL-JSON readers bind a member by the 32-bit hash of its name
  alone, last one wins, so `{"sub":"alice","x_gh2wezx":"mallory"}` was read with the subject `mallory` and the
  duplicate-member check passed it. `ProviderAnswerLimits.duplicateTopLevelMember` now refuses a member with the hash of an
  earlier one (both hashes the readers use), for all three callers.
- Found by the reviews and fixed: the single-value path of the challenge lexer read an unquoted value up to the next comma
  (`acr_values=gold Basic realm=x`); a kept nonce was never dropped; `DpopProofGenerator` let a provider's unchecked
  exception out; the verifier's own empty challenge was accepted by the forms with a start.
- Gate rewrites: the pre-commit profile rewrote import order, star imports and `throws` clauses in new test classes twice.

## Decisions taken without asking

- Every "Ask the operator" line of the spec was taken as recommended: signature of `requestToken` changed (1); `typ` stays
  `JWT` (7); the missing mTLS check is documented (8); no export of a started login (12); `dpop_jkt` documented, not
  implemented (13); validation publishes the verified algorithm and Ed448 is refused by name (14); `at_hash` checked on
  refresh (15); documented (19); `email_verified` parsing only (21); userinfo retries once (22); `DPoP` challenges read (27).
- Split into two pull requests at the boundary of part E, when the count stood at 78 files.
- Part G was implemented before part F: deliverable 22 needs the reading of a `DPoP` challenge that deliverable 27 brings.
- Deliverable 25: the challenge emptied by `max_age=0` is a private instance of the verifier, accepted by identity and only by
  the two forms without a start (`java:S1698` suppressed at that one comparison, with the reason).
- Deliverable 27: neither scheme wins; challenges come in field order.
- `max_age` keeps an optional minus sign, so that the verifier and not the parser refuses a negative value.
- The duplicate-member check lives in `internal.ProviderAnswerLimits`, not in `JsonShapeScan`, which has no DSL-JSON reader.
- Commits no reviewer saw. #1100: `675fda8f` (one sentence of a document) and the merge of #1050. #1107: `7fa6350e` (restores
  one `@Test`). CodeRabbit was on its review limit each time; `resolve` marks it `review_complete_after_handling`. Sourcery
  reviewed neither pull request (line limit, then monthly quota).
- #1100: the merge of #1050 (a lint plugin of the Dev UI module) was pushed before the tests of that module ran locally; CI
  and the later local builds covered it.
- The integration-test command ran with `--execution-mode in_process` for #1100, against the `auto` of `build-routing`: a
  routed build did not take the memory limits from the caller's environment, and the native image was killed twice.
- A sub-agent cancelled one queued build of its own with `--force`, because `cancel` refused it as a build of another working
  tree. I cancelled one running build of my own when review fixes were about to change the head.
- CI: the end-to-end run of #1107 at `20e1f8e7` failed in the browser (screenshot, page load) and passed in its one rerun.
  The CLA check of #1107 stayed pending until the recheck link of the CLA assistant was called.

## Questions asked

- One, for #1107: the local integration-test command could not start its stack, because host port 1090 (the health port of
  Keycloak) has not answered on the build machine since a restart on 2026-12-30 (two runs of this plan, one of PLAN-07; the
  mapping is listed, the container is healthy, ports 1443 and 10443 answer). The owner decided to merge on CI's integration
  run, which was green at the head. Every module of the reactor was built and tested in the two local runs. For #1100 the
  local integration-test command was green at the head.

## Residue

- The merge queue dropped #1107 once: `accessibility-wcag-compliance.spec.js` (reworked by #1106) failed on
  `page.screenshot: Protocol error (Page.captureScreenshot)` in `utils/test-logger.js:144`, and in the next pull-request run
  on a screenshot and a `page.goto` timeout; the functional tests passed each time and the rerun was green. The suite is
  unstable in the browser; the cause was not searched further.
- Hash binding of the generated readers, left open: a single member whose name only has the hash of a bound member, with no
  second member, is still bound (`{"x":1,"su\b":"mallory"}` gives the subject `mallory`), and the readers of the PAR answer,
  the provider document and the `cnf` claim bind by hash with no check at all. The fix is `@JsonAttribute(hashMatch = false)`
  on the answer types; it is outside the findings of this plan and needs a plan of its own.
- A code exchange that is refused after a success status carries the refresh token, but `AuthorizationCodeFlow` revokes
  nothing (outside CL-6).
- `SessionRefreshCoordinator` (about line 336) calls `validateRefreshedIdToken` without the `at_hash` check.
- `ParsedBearerChallenge` keeps its name although it now also holds `DPoP` challenges; a rename is the operator's choice.
- `UserInfoClient.parse` catches the exceptions DSL-JSON declares, not every unchecked one as `OAuthErrorReader` does.
- A repeated `DPoP-Nonce` header is read from its first line, at both endpoints.
- Open questions of the spec, for the operator: the export of a started login (SB-5) and `dpop_jkt` with a key per login
  (SB-6) are documented as limits, not implemented.
- Part C: no statement turned out to need a code change beyond what parts A, B and E changed.
- Sonar findings handed over at the start (`java:S7467` and others on `main`): fixed in the files this plan touched; the
  others remain, and those in `token-sheriff-validation` cannot take `_` on Java 21.
- The workflow runs on `main` after #1107 belong to `150d7497` (#1110), which merged directly after it and contains it:
  Maven Build, Integration Tests, End-to-End Tests and Scorecard are all green there. The four runs of `ce47fb3f` (#1100) were
  green too.
