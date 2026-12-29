envelope_version=1
sender_type=plan
sender_id=rb-01-client-login-flow
epic=quality-report-2026-12
kind=landing
created=2026-12-29T02:42:49Z

```landing-facts
schema=landing-facts/1
plan_id=rb-01-client-login-flow
epic=quality-report-2026-12
pr=#1095
merge_state=merged
cleanup_owed=false
deliverables_total=22
deliverables_done=18
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2351
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=4
review_body_findings_handled=4
sonar_open_new_issues=0
```

# Landing: PLAN-01 client login flow

Pull request #1095 (https://github.com/cuioss/TokenSheriff/pull/1095) is merged through the merge queue as `b3afb108`.
It holds parts A to E (deliverables 1 to 18). **Part F (deliverables 19 to 22) is not done** and needs a plan of its
own.

## Deliverables

Done, in #1095 (98 changed files):

- Part A, D1 to D4: CF-1, SB-1, SB-3, CF-8, CF-15, TF-3, TF-9, DC-6, CF-24
- Part B, D5 to D7: TF-4, TF-8, TF-15, TF-16
- Part C, D8 to D11: CF-14, CF-13, CF-16, SD-7
- Part D, D12 to D16: CF-2, CF-5, SD-3, TF-1, CF-7, CF-25, TF-5, TF-12
- Part E, D17 and D18: CF-9, TF-7, CF-10

Not done:

- Part F, D19 to D22 (step-up and scope challenges): CF-12, SB-8, TF-11, CF-11, CF-26. After part E the change stood
  at 94 files and part F adds at least 11. The spec says to stop at a deliverable boundary when the limit of 100 files
  is reached.

Consumer-visible behaviour (also in the pull request body):

- A configuration with `client_secret_basic` or `client_secret_post` and no secret is refused when it is built. A
  Quarkus application that sets only `sheriff.client.issuer` and `sheriff.client.client-id` no longer starts, since the
  default method is `client_secret_basic`.
- An issuer with a query, a fragment or user information is refused. A redirect URI that is blank, relative, not
  `https` (or `http` without `allowInsecureHttp`), or that holds a fragment or user information is refused.
- Tokens, the `iss` of the callback and a discovery document of another issuer are refused. Discovery no longer
  tolerates a trailing slash on the issuer.
- New setting `requireIssuerInCallback` (CLIENT-40), property `sheriff.client.require-issuer-in-callback`, default
  `false`.
- New settings `backChannelResponseMaxSize` (128 KiB) and `backChannelStringMaxLength` (32 KiB) (CLIENT-41), properties
  `sheriff.client.back-channel-response-max-size` and `sheriff.client.back-channel-string-max-length`. The BFF
  extension needs no properties of its own for them.
- A provider answer that is not well-formed JSON (RFC 8259, UTF-8 as in RFC 3629), or that nests too deep, is refused
  before the parser reads it. That includes a number such as `01`. The string limit of a token, PAR or userinfo answer
  holds for every string, member names and unread members included.
- Under DPoP, a JWT access token whose payload opens with a brace but is not well-formed JSON is refused. About 1 % of
  random opaque three-part tokens could be hit.
- A parse failure carries a fixed text and no longer the parser's message.
- An interactive login without the scope `openid` is refused. A code exchange without an ID token throws
  `ClientProtocolException`, no longer `IllegalStateException`.
- A DPoP nonce is resent only for a 4xx answer with `use_dpop_nonce`.
- New public method `ClientAuthMethod.isSecretBased()`. No new dependency.

## Hypotheses

- Probe results of SB-1, SB-3, CF-8, CF-15: confirmed. `ProviderBindingTest` failed in 13 of 15 tests at the base.
- Mutants of TF-4 and TF-8 leave the suite green: confirmed at the base; the new tests fail with each mutant.
- Tests and examples start logins without `openid`, and build configurations the new rules refuse: confirmed. The
  fixtures of the client, session and Quarkus modules were changed (`ClientFixtures`).
- A parser message shows parts of a token, and a nested document overflows the stack: confirmed
  (`ProviderAnswerHandlingTest` 12 of 13 failed at the base; `StackOverflowError` with the nesting check off). The
  first refused token length was measured differently from the report: the parser applies its limit only when its
  buffer doubles from 64 characters, so a limit of 32 let 63 characters pass and a limit of 100 refused 64.
- The BFF extension needs its own properties for the new settings: refuted.
- The Quarkus producer already requires the secret: confirmed, and its check (`TokenSheriffClientProducer.requireSecret`)
  and the one in `BffConfigMapper` can no longer be reached.
- The hypotheses of part F were not examined.

## Findings

- A check that counts brackets in front of a lenient parser can be passed. The first version of the nesting check
  (D14) was bypassed in the code review and again in the second security read. It is now `JsonShapeScan`, a strict scan
  of the RFC 8259 grammar without recursion. A test in the build compares it with the parser over 402 233 texts.
- dsl-json 2.1.0: `JsonReader.skip()` is lenient and recursive, and `limitStringBuffer` applies only when the buffer
  grows, never to a skipped value.
- CodeRabbit raised 6 threads and 4 findings in a review body; all fixed. `review-gate` counted the 4 body findings.
- Sonar: 0 open at the head, quality gate passed, coverage of new code 96.2 %.

## Decisions taken without asking

- Part F left out (above).
- The defaults of CLIENT-41, 128 KiB and 32 KiB. The operator should confirm them.
- The string limit counts every string of a token, PAR or userinfo answer. Discovery keeps the parser limit of 4096 for
  the members the client reads only, since a document may hold a long member the client does not read.
- D11 writes WARN records and counts no security events. Whether SD-7 should count in `SecurityEventCounter` is open.
- The push of `caba1626` started no workflow run, with GitHub reporting no incident. The empty commit `9951449e`
  started them.
- No reviewer saw `e432b9aa`, the merge of `main` (`e0f5e886`, no conflict). CodeRabbit read up to `6f1b672f`. The
  security agent read up to `483f631a` in five reads; it did not read the UTF-8 fix `6f1b672f`, which was compared with
  the strict decoder of the JDK over ten million byte sequences instead.
- Executor 0.1.2351 against lane 0.1.2357 at the start and 0.1.2358 at the end; within the allowed distance.

## Questions asked

None.

## Residue

- Part F: D19 to D22.
- No mutation run proved that the tests of the last two review rounds fail without their fix (string limit at the
  limit, broken JWT payload, strict UTF-8). The evidence is a probe of the library and a comparison with the JDK
  decoder outside the repository.
- No test pins the WARN identifiers 100 to 125 of the client against `doc/LogMessages.adoc`;
  `ClientLogMessagesIdentifierTest` pins INFO 1 to 3 only.
- `LogoutStep`: the end-session redirect is not bound to the provider, and a binding refusal during revocation reads
  like a failed revocation (the plan leaves SB-2 out).
- The overloads of `UserInfoClient`, `RevocationClient`, `ParClient` and `TokenEndpointClient` that take an endpoint as
  a string have no provider binding; `TokenLifecycleManager` revokes through one.
- A discovery document without `issuer` passes `ProviderBinding`, as D3 asks.
- The WARN record of a refused `iss` is not rate-limited; the WARN limiter of a state mismatch keeps no count of what
  it suppressed.
- `ParClient` accepts any 2xx answer with a `request_uri`; RFC 9126 names 201.
- With `allowInsecureHttp`, an `http` redirect URI to any host is accepted. A host with an underscore is refused.
- A string limit above 2^30 − 8 would let the parser's buffer arithmetic overflow; it needs an answer above 1 GiB.
- `java:S5738` (`DefaultBean`) in `TokenSheriffClientProducerTest` was left; Sonar did not report it on the pull
  request.
- Sourcery refused the size of the pull request (4096 lines above its 2500); it is optional.
- The last box of the test plan in the pull request body stayed unticked, although CI, Sonar and the review were green.
- Runbook: the kernel killed two `verify -Ppre-commit` builds and three native-image builds for memory, with no test
  failed, while other sessions built; `--no-parallel` for the gate avoided it. Builds waited 15 to 70 minutes in the
  queue.
