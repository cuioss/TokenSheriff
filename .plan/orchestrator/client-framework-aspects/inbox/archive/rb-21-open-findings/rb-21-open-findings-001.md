envelope_version=1
sender_type=plan
sender_id=rb-21-open-findings
epic=client-framework-aspects
kind=landing
created=2026-12-25T21:08:06Z

# Landing of PLAN-21: close the open findings of the epic, after a security audit

```landing-facts
schema=landing-facts/1
plan_id=rb-21-open-findings
epic=client-framework-aspects
pr=#1055
merge_state=merged
cleanup_owed=false
deliverables_total=10
deliverables_done=10
total_tokens=unknown
harness=claude
model=claude-opus-5-6
effort=high
plugin_version=0.1.2319
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=25
review_body_findings_handled=25
sonar_open_new_issues=0
```

## Deliverables

The plan has landed in three pull requests: #1045 (`9bcc10a4`, deliverables 1 to 4), #1053 (`b3d51a25`, 5 and 6) and
#1055 (`0ce73653`, 7 to 10). The split keeps each below the reviewer's limit of 100 files.

1. Audit first: done, report at the end of this message. 0 blockers, 1 new major, fixed.
2. BFF challenge: (a), (b), (c) fixed. Proved in booted applications for RESTEasy Classic and Quarkus REST.
3. BFF minors: (a) to (l) fixed.
4. Client step-up and refused requests: (a) to (f) fixed.
5. Client refresh and logout: (a) to (g) fixed. **(h) declined** (not a major): `CLIENT-38` stays as documented. A
   session stored again under a new id keeps no token, because the `TokenStore` SPI has no lookup by token.
6. Session module: (a) to (k) fixed.
7. Keys, error text, pending-login store: (a) to (f) fixed, and m3 of the audit (the ID token is tied to the client).
8. Guards and tests: (a) to (g) fixed.
9. Documents: (a) to (h) done.
10. Test stack: (a), (b), (c) fixed. The sink of the logout tokens is part of the test application and uses HTTPS.

### Done when

- Audit report included; no blocker or major open.
- `401` with the `login` member on both REST stacks: boot tests of part 1.
- An unreadable `max_age` is not satisfied by an old session: `StepUpChallengeParser` refuses the challenge.
- The guide's step-up example: `BffStepUpSpecIT.shouldNotLetTheRequestLowerTheLimit`, seen failing with the old one.
- Integration tests in CI against the native container: green in every part. Locally at the final heads: 209 of 209
  (parts 1 and 2), 212 of 212 (part 3).
- Sonar at the head of each part, confirmed: 0 issues, 0 hotspots, quality gate OK. Coverage of new code 92.0 %
  (part 1) and 95.1 % (part 3). No rule left open, no finding dismissed.

### Changes a consumer can notice (hand-off notes for API Sheriff and Audit Notary)

**BFF extension**

- Its own paths stay open under an `authenticated` permission on `/*`, for the methods they serve.
- Switched off, it leaves Basic authentication and the paths of its features to the application.
- The `401` of an endpoint protected by an annotation carries the problem document with `login`.
- A login start by another site keeps a live session. The default return address is the mount point; an overlong one is
  dropped. The pending-login cookie has a fifth field.
- A refused client authentication at the PAR endpoint is answered `400` and logged at ERROR (202).
- An augmentor that returns a null value fails the login. A token-store failure in a step-up is a `500`.
- The BFF revokes the replaced access token after a login or step-up, and the replaced refresh token only when the
  provider session differs (`BFF-11`, WARN `TokenSheriffBff-111`).
- After a back-channel logout, a login, step-up or refresh into the same provider session leaves no session for ten
  minutes; the login is answered `400` with the type `login-refused`.
- An ID token whose `iss`, `aud` or `azp` does not match the client is refused.
  `TokenSheriffClientProducer.idTokenValidationBridge` takes a second argument.
- **An application that also accepts bearer tokens has to list the client id and the API audience in
  `expected-audience`, and to require a scope on every such endpoint:** the ID token of a login passes the audience
  check too. Where a token has to name the API, the endpoint checks `getAudience()` itself.
- `expected-client-id` refuses a token without `azp`, also when `client_id` matches. This is not new; the documents said
  otherwise (DV-14).

**Client library**

- A challenge with an unreadable `max_age` or a blank `acr_values` is refused.
- A refused PAR has types of its own; `invalid_target` is a known error at the callback.
- `StepUpHandler.initiatePushed` and `SessionStepUp.Initiation.pushed` take a `ParClient`; `authorizePushed` has a
  variant with `beforePush`. `SessionStepUp.complete` raises `ClientProtocolException`.
- One exchange with the provider ends after twice the read timeout.
- A refresh names the resources the session was authorized for. `AuthenticationResult` (4th component) and
  `StoredToken` (7th) carry `resources`.
- **SPI break:** `TokenStore.store` returns the bundle it replaced. `TokenLifecycleManager.store` returns the replaced
  grant. New: `RefreshFlow.refreshForResources`, `refreshBearer` with an expected token, `JoinedRefreshException`.
- WARN `TokenSheriffClient-120` for a cleanup that failed; WARN 119 can fire again after a later outage.
- `PrivateKeyJwtAuth` refuses at construction a key that does not fit the algorithm, RSA below 2048 bits, and an
  RSASSA-PSS key restricted to other parameters: an application with such a key no longer starts.
- `PublishableJwk` refuses `use=enc` with a signature `alg` and RSA below 2048 bits. The PEM loader has the reason
  `PUBLIC_KEY_NOT_DECODABLE`.
- WARN 117 appears at most once a minute. `renderCauseChain` writes placeholders for a throwable that fails.

**Session module**

- `SessionBinding.reissue` takes three arguments and answers `Optional<Reissued>`; `BoundSession` and
  `StepUpCompletion` changed; `BySession` has the third component `subject`.
- `endAll` does not count a session whose token cleanup failed. The last five handles a step-up replaced are answered
  `HANDLE_RETIRED`, and a logout with one ends the session.
- The session-info view needs `iss` and `sub` in the ID token and shows nothing of another session's.

### Changes without a test that was seen failing first

- Part 1: `StepUpResultVerifierParityTest`, `BffHookReplacementBootTest`, `BffPrivateKeyJwtRefreshBootTest`, the boot
  test of the long logout token, `BffUntrustedProxyBootTest`, `BffHttpSecurityTest`,
  `shouldRegisterWhatThePermissionsOpen`, `shouldKeepCookieOfWaitingRequestWhenHandleRetired`,
  `shouldNotRefreshAgainAfterARefreshUnderAnotherHandle`. That the `login` member was missing was not seen on its own.
- Part 2: `shouldReplaceAnInstantFarAhead`, `shouldNotJudgeASessionWithoutSid`, `shouldHandBackTheReplacedGrant` (SPI),
  the cases "no sid", "JSON null" and "nothing recorded", `shouldKeepTheOverridableEntryPoint`,
  `shouldRefreshForResourcesWithoutScopes`, `shouldRefreshTheExpectedGrant`, `shouldHandBackNothingForAnEndedSession`,
  `shouldRefuseReplacedGrantForAnotherKind`, `JoinedRefreshExceptionMapperTest`, the `BySession` subject in
  `BackChannelLogoutHandlerTest`, `shouldForgetAfterTheStatedTime`, the first cases of `RecentLogoutsTest`.
- Part 3: `shouldEscapeAHostileClassName`, `shouldNameNoInputInTheWarning`, `shouldSignWithAKeyThatFits` (except the
  key with another digest name), `shouldAcceptATokenForThisClient`, `shouldNeedTheClientAmongTheExpectedAudiences`,
  `BffStepUpLevelSpecIT`, `shouldAskForCredentialsWithMaxAgeZero`, the drop-ids, empty-groups, endpoint-query and
  byte-exact-body cases, `CoverageIncludeTest` on the real poms, `QuotedRegionTest` on the real guide, the boot tests of
  the printed configuration, `shouldLoadBesideTheProvider`, the PSS key whose digest alone differs, the step-up ages of
  9 and 11 seconds, the read timeout of the logout-token receiver.

## Hypotheses

- Quarkus REST answers a bare `401` like RESTEasy Classic: confirmed and fixed for both, in booted applications.
- A login in flight can bind a session after a back-channel logout for its `sid`: confirmed, fixed (`RecentLogouts`).
- The replaced grant can be handed back without breaking a consumer's `TokenStore`: only partly. The refresh path needs
  no change of the SPI; a plain `store` does, so its return type changed (pre-1.0).
- Premise corrected: deliverable 9 (g) calls both gaps of the minimal configuration start failures. Only the missing
  audience decision fails the start. A missing issuer entry does not, and refuses the logins; the guide says so.

## Findings

- New major of the audit: with `private_key_jwt` no session was ever refreshed, and requests were still admitted. Fixed
  in part 1 with a booted test.
- Found during the work and fixed: `SessionGate` admitted a waiting request without checking its own grant.
- Four audits of the changed lines: the first (179,824 tokens), a second over parts 1 to 3 (0 blockers, 0 majors, 3
  minors), a third over the review fixes of part 2 (7 minors), a fourth over those of part 3 (4 minors). A separate code
  review found 1 major (the audience advice) and 6 minors. All are fixed.
- CodeRabbit, findings in review bodies: 17, 2 and 6, together 25 by my count; `review-gate` counts 0 of them. Each is
  answered in a comment. Declined with a reason: shared endpoint definitions (a parity test instead), the converter as
  lookup authority, `InboundErrorNormalizerTest` from the registry, revoking the access token of a bundle with the same
  refresh token (withdrawn by the reviewer), the order of entries in `RecentLogouts`, the test sink on the published
  port and its shared bound, the EC algorithms derived from the curves. Documented and not enforced: telling the kinds of
  tokens apart on the bearer path, and an audience of its own for that path (SA-1 below).
- Sourcery (optional) refused the size of all three pull requests (limit 2,500 lines).
- Quality report on `main`: TF-11 and BF-19 are fixed by part 1, SE-1 and SE-3 by part 2, DC-16 and DV-14 by part 3. The report
  still lists them as open.

## Decisions taken without asking

- The split into three pull requests. #1053 and #1055 were opened before their local gates on the new base; the gates
  ran at the final heads before each merge.
- **Commits no CodeRabbit review saw:** `a696f38e`, `86c28021` (part 1), `1a5cf31d..18c1f553` (part 2),
  `35ea37ef` (documents) and `8f765f07` (one test) of part 3; the reviewer had paused itself. An own audit agent
  checked the security lines of the review fixes of parts 2 and 3, and another one the text of `35ea37ef` before it was
  committed.
- BFF: each own `GET` path is opened by a policy that applies beside the application's permission. Other methods there
  need an identity the extension never gives.
- Refresh: a caller that joins shares the result whichever grant it presented. The session module hands the replaced
  grant back and revokes nothing itself. At Keycloak a revoked refresh token ends the whole provider session, therefore
  the restriction on revoking it.
- Logout memory: ten minutes, without a limit in number, never dropping a live entry (ADR-0034). `auth_time` is compared
  with this host's clock; a login without it is admitted. With an unmatched `sid`, the subject's sessions without a
  `sid` are ended. Five retired handles.
- Keys: `use=enc` contradicts every catalogued `alg`. The PEM loader asks the key factories of all registered
  providers, and refuses a block when one fails with an unchecked exception (added to the broad catches of `AGENTS.md`).
- 7 (f): settled by the text of the contract, not by an earlier check of `state`.
- Guards: shorthand items after a range have at most two digits; the coverage-include check is a test over the poms; the
  authentication-level flow is created in Keycloak at run time.
- The step-up example takes ten seconds, in whole seconds. ADR-0033 got a dated follow-up without a changed decision.
- The minimal configuration switches the issuer's audience check off, because the client's own check applies to logins.
- The start script refuses at the start of the stack, after the native build. The image tag stays shared.
- No dependency was added to a pom. The boot tests for the REST stacks name theirs with `setForcedDependencies`.
- `executor-skew` reported executor 0.1.2315 against lane 0.1.2316 at the start and 0.1.2319 against 0.1.2322 at the
  end; continued under the rule for the last number.
- CI: a run of part 1 was repeated for an outage of the JDK download (`build (27)` passed at its third run). #1046 took
  Java 27 out of the matrix, so later heads were built on 25 only.
- The integration tests of `18c1f553` were repeated without `clean` after the build server's time limit ended a run
  without a failed test.
- Gate 1 at `54dd879b` failed once in the compiler (Lombok builder methods "cannot find symbol") while OpenRewrite parsed
  another module in the same JVM; CI was green at that commit, and the one repetition passed. A race is suspected, not
  proven.
- #1058 changed the runbook on `main` and conflicted with 10 (c). Its text was taken, with `job_status` in the two
  places that still said `status`. I ended three of my own native runs
  early, for this conflict and for two review findings, and ran them again at the new heads.
- The integrator guide left out steps a reader needs, most of them in the recipe for the session module without the
  extension. The last two reviews found one gap each; an own agent then compared the guide with the endpoints of the
  extension and found 24 (17 major by its rating), and 7 points in the corrected text. All are worked in with
  `35ea37ef`. No code had to change for it.
- `main` moved during the last gates of part 3 with #1059 to #1062; #1059 and #1062 are outside the exempt paths, and
  each cost one more round of the gates.
- The native run at `35ea37ef` stopped at a unit test before the image: `TokenValidatorMetricsTest` compared the median
  of ten totals with the sum of the medians of the steps, which can be larger, and was on a loaded machine. The test is
  older than this plan. `8f765f07` measures one validation, for which the bound holds without a tolerance.
- `e2e-tests` failed once at `98cf3303` because Chromium could not take a screenshot; the one rerun was green.
- The last review replies include one correction: I had confirmed a statement on `client_id` that the default refutes.

## Questions asked

None.

## Residue

- **SA-1 of the quality report (major there):** the bearer path does not tell an ID token from an access token. The
  guide asks for a scope; the check itself changes the validation module's default and needs a plan. An audience setting
  of its own for the bearer path belongs to it: login and bearer tokens share one list today.
- The default `toString` of `BffRequest.Proof`, `AuthorizationRedirect` and `StepUpRequest` prints their content.
- No WARN `TokenSheriffClient-120` when the provider has no revocation endpoint.
- `SessionRefreshCoordinator` drops the oldest of 10,000 unwritten claim records.
- A step-up whose session ends right after the write is answered `COMPLETED`.
- The owner check of the integration stack sees running containers only.
- From the quality report, untouched: DC-13 (the status table of BFF-7 lacks `step-up-not-possible` and
  `logout-failed`), DC-19 (`quarkus.http.root-path` in the redirect URI), BF-5, DC-1, SE-16, CF-5.
- Test classes above 500 lines: `AuthorizationCodeFlowTest`, `RefreshFamilyReseedTest`, `ServerSessionBindingTest`,
  `SessionInfoViewTest`, `SessionRefreshCoordinatorTest`, `SessionRefreshInterleavingTest`, `InMemorySessionStoreTest`,
  `ResourceIndicatorWireFormatTest`, `DslJsonTruncatedEscapeGuardTest`. All were near or above it before.
- For the runbook: give both long builds an explicit `--timeout` on a loaded machine; audit review fixes before the
  native run; `java:S3077` and `java:S8786` belong to the rules no local build shows; `clean verify -Pcoverage` needs
  `-Djacoco.haltOnFailure=false`; native builds of several sessions need agreed turns.

## The audit's report

SECURITY AUDIT of worktree 21-open-findings (HEAD 337f6a15). By reading only: no build, test or edit was run. My own audit was finished before I opened the PLAN-21 list; overlaps were marked afterwards.

Verdict: 0 blockers. 1 major that is new as a defect (M1). The rest is minor or info. I found no way for an outsider to take over or forge a session, or to bypass authentication.

Path prefixes:
- BFF = token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/
- CLIENT = token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/
- SESSION = token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/
- VAL = token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/
- CQ = token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/

All are below /home/oliver/git/TokenSheriff/.plan/local/worktrees/21-open-findings/.

# 1. Files read

I read through a filter that drops block comments/Javadoc, imports and blank lines. "Complete" means every code line. Javadoc was read only where a finding depended on it, so I did not check Javadoc against code systematically.

**Complete**
- BFF: all classes including `config/`, except BffLogMessages (see "In part"); `quarkus-config-doc.adoc`, `quarkus-extension.yaml`.
- BFF deployment module: TokenSheriffBffProcessor.
- Session module: all classes, including `internal/`.
- CLIENT `flow/`:
  - StepUpResultVerifier, StepUpHandler, StepUpChallengeParser, StepUpSubjectMismatchException
  - AuthorizationCodeFlow, CallbackHandler, CallbackParameters, ParClient, ParResponse, IssValidator, FlowContext
  - AuthorizationRequestBuilder, AuthorizationRequestOptions, PkceChallenge
  - RefreshFlow, RefreshResultVerifier, RefreshRedemption, RefreshFailureClassification, RedeemedRefreshFailure
  - BearerChallengeParams, ParsedBearerChallenge, WwwAuthenticateParser, InsufficientScopeChallengeParser, TokenEndpointClient
- CLIENT `pending/*`, `logout/*`.
- CLIENT `lifecycle/`: TokenLifecycleManager, RefreshDisposition, StoredToken, RevocationClient, RefreshScheduler, InMemoryTokenStore, TokenStore, BindingRefusalException.
- CLIENT others: `token/`{IdTokenValidationBridge, SubBindingValidator, TokenValidationBridge, RefreshTokenFamily}, `internal/`{BackChannelHttp, LogSanitizer, EndpointQuery, FormEncoder}, `config/EndpointSchemePolicy`, `auth/`{PrivateKeyJwtAuth, ClientSecretBasicAuth}.
- VAL: `logout/`{LogoutTokenCheck, LogoutTokenValidator, LogoutTokenValidationResult, LogoutTokenReplayGuard}, `dpop/DpopReplayProtection`, `pipeline/IdTokenValidationPipeline`, `pipeline/validator/`{AudienceValidator, TokenClaimValidator, AuthorizedPartyValidator}.
- CQ: TokenSheriffClientProducer, `config/ClientConfigMapper`.
- Docs: `doc/bff/threat-model.adoc`, `doc/session/threat-model.adoc`.

**In part**
- BffLogMessages (templates only), package-info files (annotations only), CLIENT `token/RotationResult`, CLIENT `discovery/CachingDiscoveryResolver` (from `resolve()` on), CLIENT `discovery/ProviderMetadata` (`copy()`).
- VAL IssuerConfig (audience/azp lines), TokenValidator (`createIdToken`), HttpJwksLoader (grep only).
- `doc/bff/integrator-guide.adoc` (about 85-100 %), `doc/bff/requirements.adoc` (BFF-1 to BFF-5), `doc/session/requirements.adoc` (SESSION-6 and grep hits).
- `doc/adr/0033`, `doc/client/threat-model.adoc`, `doc/bff/architecture.adoc`, `doc/session/architecture.adoc`, AGENTS.md: grep hits or the first lines only.

# 2. Findings

## M1. MAJOR, new as a defect (3 (k) lists only a missing test): with `private_key_jwt` no session is ever refreshed, and every request is still admitted

**Where:** BFF/TokenSheriffBffProducer.java:331-335; CQ/TokenSheriffClientProducer.java:323-335 and 395-400; BFF/SessionGate.java:125-137 and 157-169.

**Trigger:** `sheriff.client.auth-method=private_key_jwt` with a valid `sheriff.bff.private-key-jwt.*` key, which is a documented supported method. Log in and wait until the access token is due for refresh.

**Trace**
1. The BFF builds its own `PrivateKeyJwtAuth`, but only for `ClientEngine.Flow` (producer:372). Login therefore works.
2. `sessionRefresher(..., RefreshFlow refreshFlow, ..., ClientEngine.Flow flow, ...)` injects the CDI `RefreshFlow` of the client extension. `flow.clientAuthentication()` goes to the coordinator, which passes it to the lifecycle manager for revocation only.
3. The CDI `RefreshFlow` is built with the CDI `ClientAuthentication` bean. Its producer has `case PRIVATE_KEY_JWT, TLS_CLIENT_AUTH -> throw new IllegalStateException(... "is not produced here"`. The bean is `@ApplicationScoped`, so its proxy fails at first use and not at start.
4. `RefreshFlow.redeem`:335 calls `clientAuthentication.decorate(form, headers)`, which throws before any request is sent.
5. `TokenLifecycleManager.doRefresh`:986 catches only `TokenSheriffException`, so the failure propagates with the tokens still stored.
6. `SessionRefreshCoordinator.refresh`:336-344 classifies it as KEPT, records a back-off and rethrows.
7. `SessionGate.refreshed`:162-167 catches `RuntimeException`, logs WARN and returns null. `admittedAfterRefresh`:133-136 then admits the session with its old groups. This repeats every 30 s per session.

**Effect**
- Until the absolute deadline (default PT1H, configurable higher), a user disabled at the provider, a revoked grant or a removed group has no effect.
- This contradicts T-BFF-STALE-ROLES ("A refresh the identity provider refuses for good ends the session") and the producer's own Javadoc ("on the client authentication the logins use").
- It is not among the documented residual risks, which name DPoP only.
- Back-channel logout still works, if it is switched on.

**Why tests miss it:** `ProducedBff.java:134` hands `sessionRefresher` a hand-built `RefreshFlow` with a shared secret. No test in the deployment module mentions `private_key_jwt`.

**Refutation tried:** no other `ClientAuthentication` producer exists in any Quarkus module's main sources, and nothing touches the bean at start. Not run in a booted application.

**Fix:** build the `RefreshFlow` inside the BFF producer from `ClientConfiguration`, `TokenEndpointClient`, `TokenValidationBridge` and `flow.clientAuthentication()`. Add a booted test that refreshes with `private_key_jwt`. Consider separating "refresh could not be attempted because of local misconfiguration" (ERROR) from a provider outage.

## m1. MINOR, known 3 (d), more severe than its wording: a stalled token response blocks sessions without any time limit

**Where:** BFF/SessionGate.java:113-117; CLIENT/internal/BackChannelHttp.java:573-578.

**Trigger:** the provider, or a dead connection, sends the response headers of a refresh and then stalls the body.

**Effect**
- `admit` holds one of the lock stripes (`synchronized`) during discovery and the token request.
- The wait is `pending.get()` with no timeout. The code says the read timeout covers only the headers ("observed: not on 21 and 25"), and the baseline is Java 21.
- The worker thread and the stripe can stay blocked until the connection fails. Every later request of any session on that stripe blocks another worker thread, so the pool can run dry. "One slow token request" understates this.
- `CachingDiscoveryResolver.join` (:408-411) also waits without a limit on a stalled discovery.

An outsider cannot trigger it without control of the network path or the provider.

**Fix:** a total deadline on the exchange (`pending.get(timeout)` plus cancel). In the gate, single-flight per session instead of a shared stripe; a waiting request should go on with the held tokens. Changing the lock alone does not fix it.

## m2. MINOR, known 6 (a), confirmed: a back-channel logout during a completing login leaves a live session

**Where:** BFF/BffEndpoints.java:429-447; SESSION/internal/InMemorySessionStore.java:516-530 and :195 (`createLocked`).

**Interleaving**
1. The callback redeems the code (429).
2. The provider ends that session and posts the logout token.
3. `endAll` finds no entry for `(iss, sid)`, returns 0, and the endpoint answers 200. The `jti` is consumed, so a repeat is refused as a replay.
4. The callback runs the augmentors (443) and binds (447).

**Effect:** a live session for a terminated provider session. The window is the token validation plus the application's `SessionAugmentor`, for example a directory lookup. With a bearer refresh token it ends at the next refresh; otherwise it lasts until the deadlines.

`doc/bff/threat-model.adoc` recommends back-channel logout as the way to "withdraw access at once", so the race belongs there until it is fixed. Not major: the window is short and an outsider cannot widen it.

**Fix:** keep a bounded, time-limited marker of logout selectors per `(iss, sid)` and per `(iss, sub)` with the logout token's `iat`. Check it under the store's lock in `create` and in the step-up re-issue. For `sub`, refuse only ID tokens issued at or before that `iat`, so a new login still works.

## m3. MINOR, new: the login does not tie the ID token's `iss` and `aud` to the configured client

**Where:** CLIENT/flow/AuthorizationCodeFlow.java:429; CLIENT/token/IdTokenValidationBridge.java:74-86; BFF/LoginRecords.java:57-60; VAL/pipeline/validator/AudienceValidator.java:88-91.

**Trigger:** `sheriff.token.issuers.<x>.audience-validation-disabled=true`, or an expected audience that also lists an API. One issuer entry validates both access and ID tokens, which pushes integrators towards this. The repository's own integration-test and boot-test configurations disable it.

**Effect**
- An ID token for another client, or from another issuer configured in the same `TokenValidator`, is accepted at login if signature and nonce fit.
- `LoginRecords` takes `iss` from the token without comparing it with `ClientConfiguration.issuer`.
- OIDC Core 3.1.3.7 requires both checks. The logout-token path and step-up do check `iss`.
- Exploiting it needs a faulty or hostile response of the configured token endpoint, because the nonce is still checked. It is missing defence in depth, not an open hole.

**Fix:** in the client's ID-token path, require `iss` to equal the configured issuer, `aud` to contain the client id, and `azp`, if present, to equal it, whatever the validator's audience setting. Do the same in `validateRefreshedIdToken`.

## m4. MINOR, new: the refresh coordinator is rebuilt on every call, so its memory never works

**Where:** BFF/SessionRefresher.java:117-125; CLIENT/discovery/CachingDiscoveryResolver.java:343-347, 471 and 488; CLIENT/discovery/ProviderMetadata.java:114.

**Evidence:** `coordinatorOf` keeps the coordinator while `current == resolved`, but the resolver returns `cached.copy()` on every hit. The identity test is therefore always false.

**Effect**
- The 5 s back-off (SESSION-5) and the "unwritten claims" memory are dropped on each request, not only "when the cache refreshed the metadata" as the Javadoc and `doc/bff` say.
- The back-off loss is hidden by the 30 s interval in `SessionSideTable`.
- The unwritten-claims path, meant to write refreshed groups later after a failed record write, never works in the BFF. With `InMemorySessionStore` I found no realistic way for that write to throw, hence minor.
- This interacts with 6 (f): a fix there that relies on this memory will have no effect in the BFF.

`SessionRefresherTest` supplies a fixed metadata instance, so it does not see this.

**Fix:** compare by content or by a cache generation, or keep both maps outside the coordinator.

## m5. MINOR, known 3 (l), confirmed: a login start pushes to the provider before the pending-login limit is checked

**Where:** BFF/BffEndpoints.java:178 (`engine().authorize()`) before :185 (`pendingLogins().put`).

**Effect:** with PAR, each unauthenticated `GET /auth/login` causes one authenticated back-channel request (plus a signature with `private_key_jwt`) and holds a worker thread, even when the store answers 503.

**Fix:** reserve the slot first, as SESSION/SessionStepUp.java:231 does.

## m6. MINOR, known 3 (b), confirmed: a clearing `Set-Cookie` on application responses without `no-store`

**Where:** BFF/BffAuthenticationMechanism.java:108-109, cookies from BFF/SessionGate.java:128. It violates BFF-2, a MUST. With proactive authentication it also reaches cacheable public resources.

## m7. MINOR, known 3 (c), confirmed: another site can start a login

**Where:** BFF/BffEndpoints.java:174-201.

**Effect:** a cross-site navigation to `/auth/login` overwrites the pending-login cookie. With provider SSO it replaces the live session, loses its step-up level and restarts its absolute lifetime. The user stays the same, so this is not login CSRF into the attacker's account.

## m8. MINOR, new: a logout token with both `sid` and `sub` ends nothing when the session holds no `sid`

**Where:** CLIENT/logout/BackChannelLogoutHandler.java:79-81; SESSION/internal/InMemorySessionStore.java:519-525.

**Trigger:** a provider that puts `sid` in logout tokens but not in ID tokens.

**Effect:** `BySession` is always chosen, finds nothing, and 200 is answered. The only trace is INFO "Back-channel logout ended 0 session(s)".

**Fix:** if `sid` matches nothing and `sub` is present, end that subject's sessions whose record has no `sid`; or log zero matches at WARN.

## m9. MINOR, known 4 (a), confirmed in the client library; the BFF endpoint is not affected

**Where:** CLIENT/flow/StepUpChallengeParser.java:125-134. An unreadable `max_age` becomes null and the constraint disappears when `acr_values` is present. I did not list this myself; I confirmed it after reading your list. "MAJOR" is fair for direct users of the parser. The BFF start parses with `Integer::valueOf` and answers 400 (BffEndpoints:335-342).

## Info

- **Known 9 (g):** the logout answer returns the end-session URL, with the raw ID token as `id_token_hint`, as JSON to page script (BffEndpoints:276-283; CLIENT/logout/EndSessionFlow.java:143-149). `doc/bff/threat-model.adoc:34` says the browser "never holds a token". It also bypasses the session-info allowlist for script of the same origin.
- **Partly known 7 (e):** pending-login saturation from IPv6. The source key is a /64 with 256 slots each, 10,000 in total, so about 40 /64 networks (one /56 has 256) block all logins with 503 for the record lifetime. At saturation each refused start purges over all records (CLIENT/pending/InMemoryPendingAuthorizationStore.java:125, 281). The IPv6 arithmetic is not in the documents.
- **New:** sessions without a refresh token also keep their login's groups until the deadline (SESSION/SessionRefreshCoordinator.java:272, 315-318). The residual risks name DPoP only.

## Known items I did not confirm or refute independently

2 (a)-(c), 3 (a), (e)-(j), 5 (a)-(h), 6 (b)-(k), 7 (a)-(d) and (f), 4 (b)-(f). I have no evidence that any of these is a blocker.

## Not verified by reading

- M1 and m1 in a booted application.
- Whether the Quarkus management interface authenticates with the session cookie outside the CSRF handler.

# 3. Guards checked and found sound

- **Login CSRF:** pending login bound to a cookie, state digest compared in constant time, record taken once. BFF/BffEndpoints.java:224-243, 420-425; BFF/PendingLoginCookie.java:160; CLIENT/pending/InMemoryPendingAuthorizationStore.java:132-149; CLIENT/flow/CallbackHandler.java:70-81.
- **Session fixation and handles:** 256-bit, always server-minted, looked up by digest, replaced at login, generation check on re-issue. SESSION/SessionHandle.java:76-106; SESSION/ServerSessionBinding.java:236-338; SESSION/internal/InMemorySessionStore.java:358-385.
- **Cookie attributes:** `__Host-`, Secure, HttpOnly, Path=/, Lax or Strict only; duplicate cookies name no session. SESSION/ServerSessionCookieBinding.java:114, 268-292, 323; BFF/config/BffConfigMapper.java:313-329.
- **CSRF decision:** unknown and lower-case methods count as unsafe; `null` and same-site origins refused; exact origin comparison. BFF/CsrfDefence.java:80, 106-113.
- **CSRF path handling:** check and routing use the same normalised path; matrix parameters, encoded slashes and case changes are not exempt; exempt paths carry no identity. BFF/BffRoutes.java:146-200; BFF/config/BffSettings.java:127-130; BFF/BffAuthenticationMechanism.java:98.
- **CSRF token:** HMAC, compared in constant time. BFF/CsrfTokens.java:91-110.
- **Open redirect:** `//`, backslash, control and non-ASCII characters refused, checked at start and again at the end. BFF/ReturnAddresses.java:55-71; BFF/BffEndpoints.java:444, 483. The post-logout address comes from configuration only.
- **Authentication mechanism:** a failure becomes anonymous or an error, never an identity. BFF/BffAuthenticationMechanism.java:106-115; BFF/BffIdentityProvider.java:98-105.
- **Augmentation:** a session without its augmented values is not admitted, and augmented values cannot replace identity attributes. BFF/SessionGate.java:147; BFF/BffIdentityProvider.java:131-135.
- **Logout token:** signature, typ, iss, aud, iat window, exp, events, no nonce, `jti` replay; a full replay guard refuses. VAL/logout/LogoutTokenValidator.java:184-260; VAL/logout/LogoutTokenReplayGuard.java:105-121.
- **Back-channel body limit:** 64 KiB. BFF/BffRoutes.java:222-249.
- **Forged `kid` flood:** no fetch by default; opt-in is limited to one background fetch per window (Javadoc only, implementation not traced). VAL/jwks/http/HttpJwksLoader.java:855-857.
- **Step-up:** bound to issuer, subject, nonce and session; single use; `max_age=0` compared with the start; reserves before pushing. SESSION/SessionStepUp.java:204-316; CLIENT/flow/StepUpResultVerifier.java:267-415.
- **Step-up start:** same-origin only. BFF/BffEndpoints.java:328.
- **Refresh:** same `iss` and `sub` required; a token goes only to the issuer of the session; logout wins over a refresh in flight. SESSION/SessionRefreshCoordinator.java:257, 638-646; CLIENT/lifecycle/StoredToken.java:166-185.
- **Session-info:** closed allowlist, 403 for other claims, no claims from an ID token that no longer validates. SESSION/SessionInfoView.java:201-257.
- **Injection:** JSON and HTML escaped, page with a restrictive CSP. BFF/JsonWriter.java:91-114; BFF/BffEndpoints.java:554-580.
- **Logs:** the BFF logs exception types, not messages; problem bodies are constant; token-carrying `toString` methods redact. BFF/BffEndpoints.java:525-547; BFF/SessionGate.java:166; CLIENT/token/RotationResult.java:180.
- **Configuration:** unknown keys and keys of a feature that is off fail the start. BFF/config/BffConfigMapper.java:145-229.
- **Source key:** taken from the connection address; the extension itself never reads a forwarding header as the key. BFF/SourceKeys.java.
- **PAR:** TLS and S256 required, response type and size checked. CLIENT/flow/ParClient.java.
- **Challenge parsers:** linear and bounded in size and count. CLIENT/flow/WwwAuthenticateParser.java.

The worktree is unchanged (`git status --short` empty at the end).
