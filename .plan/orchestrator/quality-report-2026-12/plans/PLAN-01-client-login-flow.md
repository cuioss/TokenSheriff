# PLAN-01: Client login flow: provider binding, refusals, answer limits and step-up

epic: quality-report-2026-12
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 22 deliverables in 6 parts, one part per topic. Each part names the findings of the quality
> report of December 2026 that it closes and those it leaves out.
> The finding texts are in
> `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/source-report/` (path from the main
> checkout; report file and id per deliverable). They describe `ea244474` and their line numbers are stale.
>
> **Size.** One pull request of at most 100 changed files, the review limit of CodeRabbit; see Standing Constraints
> for what to do at the limit.
>
> **Grounding.** Every OBSERVED claim below was read at `04ecda64` (2026-12-25). `main` has moved since. Check each
> claim at the start; if one is gone, say so.

## Objective

The part of `token-sheriff-client` that starts and completes a login accepts tokens, provider documents and answers it
should refuse, and some of its tests pass with these defects in place. This plan closes the findings of the
authorization code flow, discovery, pushed authorization requests, step-up and the client configuration, with the tests
that pin the values of a login.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 4: Bind a login and its credentials to the configured provider (CF-1, SB-1).** A login
  accepts tokens of any issuer the validator trusts, a started login does not name its provider, and every operation
  sends its credentials to whatever provider document it is handed. This part compares issuer, login and document with
  the configuration before anything is accepted or sent, and makes the mix-up documents say what the engine does. Scope:
  This part closes CF-1, SB-1, SB-3, CF-8, CF-15, TF-3, TF-9, DC-6 and CF-24 of the quality report of December 2026.
  SB-4 is left out: #1055 closed it in the two-argument `IdTokenValidationBridge`. SB-2 (session logout) is not part of
  it.
- **Part B, deliverables 5 to 7: Pin the values of a login in the client tests and clean their fixtures.** Client tests
  stay green with a `state` of four random bytes and with a callback parser that no longer decodes names, and their
  fixtures repeat themselves or are never called. This part adds the missing assertions and cleans the fixtures. Scope:
  This part closes TF-4, TF-8, TF-15 and TF-16 of the quality report of December 2026. It changes tests only. TF-10,
  CF-18, TF-13 and TF-14 belong to PLAN-09 (part D), which edits other test classes. TF-2 is left out: #1055 added the
  comparison of the whole token request.
- **Part C, deliverables 8 to 11: Refuse and record a wrong login as what it is.** A login without `openid` fails only
  after the user has logged in, a missing ID token is an `IllegalStateException`, two records print `state` and `nonce`,
  and a blocked address or a forged callback leaves no record. This part refuses early, types the failure and writes the
  records an operator needs. Scope: This part closes CF-14, CF-13, CF-16 and SD-7 of the quality report of December
  2026. Checks of the configuration belong to part E of this plan.
- **Part D, deliverables 12 to 16: Read larger token responses and read provider answers safely (CF-2, TF-1).** The
  client refuses a token of 4096 characters after the code was used, puts parts of an unreadable answer into exceptions,
  lets a deeply nested document past its discovery cache, and resends refused token requests too widely. This part gives
  the token answers their own limits and makes the reading of every provider answer fail closed without quoting it.
  Scope: This part closes CF-2, CF-5, SD-3, TF-1, CF-7, CF-25, TF-5 and TF-12 of the quality report of December 2026. It
  does not change what the validation module accepts, and it does not change the `ParserConfig` defaults of that module.
- **Part E, deliverables 17 to 18: Refuse a wrong issuer, redirect URI or secret when the client is configured.**
  `ClientConfiguration` promises that a malformed client is never built, yet it accepts an issuer with a query, any
  redirect URI and a secret-based method without a secret. These mistakes are found late or never. This part refuses
  them when the configuration is built. Scope: This part closes CF-9, TF-7 and CF-10 of the quality report of December
  2026. Refusals inside a running login belong to part C of this plan.
- **Part F, deliverables 19 to 22: Read step-up and scope challenges strictly and completely (CF-12, SB-8, CF-11).** An
  empty step-up challenge passes every check of the verifier, the step-up parser accepts a value followed by another
  scheme, and a challenge of the `DPoP` scheme is not seen although the engine uses DPoP. This part closes the three and
  completes the Javadoc of the parsers. Scope: This part closes CF-12, SB-8, TF-11, CF-11 and CF-26 of the quality
  report of December 2026. CF-4 and CF-23 are left out: #1045 fixed them. The attack sweeps over these parsers (TF-13)
  belong to PLAN-09 (part D).

## Deliverables

1. **Compare the issuer of the tokens with the configured issuer** (`code-review-client.adoc` § CF-1). `exchange` compares the
   `iss` of the callback only, and the tokens go to a multi-issuer validator. The ID token is compared only when the bridge was
   built with the client configuration; the access token never is. In all three grants (code exchange, refresh, client
   credentials) refuse an access token, and in the exchange also an ID token, whose `iss` is not exactly
   `configuration.getIssuer()`, whichever bridge constructor was used. Raise `TokenValidationException` with `ISSUER_MISMATCH`;
   on refresh wrap it as `RedeemedValidationRefusalException`, so that it is classified `REDEEMED`. Let the test fixtures use
   one issuer and add tests with a validator that trusts two.
   Done-when: at `04ecda64` an exchange with the one-argument bridge returns a result whose tokens name another trusted issuer;
   after the change each of the three grants refuses it.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: implementer
2. **Bind the login to its provider and order the callback checks** (`security-review.adoc` § SB-1, `test-review-client.adoc`
   § TF-3, § TF-9, `code-review-client.adoc` § CF-15). `FlowContext` holds no issuer, so a login started at provider A can be
   completed by the flow of provider B, which receives code, verifier and client credential. Record the issuer when the flow and
   `StepUpHandler` mint a context, make it readable, and refuse in `exchange`, before any request, when it differs. A context
   from the public `FlowContext.create` has none and is accepted. Add a `ClientConfiguration` setting, off by default, that
   refuses a callback without `iss` even when the metadata does not announce it, with a requirement id. `CallbackHandler.handle`
   also throws for `error` before `IssValidator` runs, against RFC 9207 section 2.4: order the checks `state`, `iss`, `error`,
   and say in the PR what changes for a caller of `handle` alone. Tests: two flows and one store; a matching `iss` with the
   metadata flag; a document with `authorization_response_iss_parameter_supported` as `true`, `false` and absent; a refused
   `iss` with a line feed and U+2028, asserting the escaped log line.
   Done-when: at `04ecda64` a context of flow A completes with flow B, and an error callback with a foreign `iss` is reported as
   `access_denied`; after the change both are refused, the second with `TokenSheriffClient-105`, and a callback without `iss` is
   refused with the setting on. The flag is read from JSON and the hostile `iss` logged escaped already; only the tests are new.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java-cui:cui-logging
   - Persona: implementer
3. **Refuse a provider document of another issuer, by one rule** (`security-review.adoc` § SB-3, `code-review-client.adoc`
   § CF-8). Code exchange, pushed requests (flow and `StepUpHandler.initiatePushed`), refresh, client credentials and
   `RevocationClient` take a `ProviderMetadata` beside the configuration and never compare the two. Compare in one shared place
   before the first request, and refuse with `ClientProtocolException`. A hand-built document without an issuer is accepted.
   Say in the PR what a refusal does to a refresh (`PRE_REDEMPTION`) and to a logout that revokes. Discovery strips a trailing
   slash before it compares while the callback check is exact, so such a configuration starts and then refuses every callback
   with `iss`. CLIENT-16 demands exact comparison: compare exactly everywhere and name the slash in the message.
   Done-when: at `04ecda64` a flow configured for A, handed the document of B, sends its credentials to B, and discovery accepts
   a configuration that differs by a slash; after the change no request reaches the server and discovery refuses.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
4. **Describe the mix-up defence as it works** (`documentation-review.adoc` § DC-6, `code-review-client.adoc` § CF-24).
   CLIENT-8, the threat row T-MIXUP and the callback steps of `retrieval-flow.adoc` speak of `iss` "when more than one AS is
   configured". The engine checks every `iss` that is present and demands one when the metadata or the new setting asks. Say
   that, name the remaining risk, and state in CLIENT-8 and `best-practices.adoc` the duty of an integrator with several
   providers: a distinct redirect URI per provider and a comparison of the arrival address with `FlowContext.redirectUri()`. In
   the sender-constrained section of `retrieval-flow.adoc`, describe the one resend of a token request with a `DPoP-Nonce`.
   Done-when: a read shows no document that limits the `iss` check to several servers; the integrator duty stands in both places.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
5. **Pin the length of `state`, `nonce` and verifier** (`test-review-client.adoc` § TF-4). The tests check that two values
   differ and match a pattern without a length. Demand exactly 43 characters of the URL-safe alphabet for the three, and add
   the `nonce` to the per-flow case of `CodeInjectionTest`.
   Done-when: the assertions hold at the base; with the random length reduced to 4 bytes they fail.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
6. **Test the callback parser against encoded and broken input** (`test-review-client.adoc` § TF-8). No test sends an encoded
   name. Add `state=a&st%61te=b` as a duplicate, `%zz` in a name and in a value, and a blank `error`. Assert that a valueless
   `iss` is an empty string, because an empty `iss` is refused and an absent one may not be.
   Done-when: with the decoding of names removed from `CallbackParameters.parse`, the duplicate case fails.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
7. **Correct the TLS comment and clean the fixtures** (`test-review-client.adoc` § TF-15, § TF-16). `WiredFlowHttpsTest` says
   no `SSLContext` can be injected; `ClientConfiguration.sslContext` exists. Correct it and say the system-property case covers
   the default trust store. Remove the three `WiredFlowTestSupport` methods nobody calls. Use `awaitJoined` where a test means
   a caller waiting for the running refresh, not `awaitParked`. Add one configuration factory to `WiredFlowTestSupport` or
   beside it and write the expected default authorization URL once. Do not rewrite test classes this part does not otherwise
   touch.
   Done-when: the comment names the setting; no unused method stays in `WiredFlowTestSupport`; the factory is used by the
   classes this part changes, and the default URL is written once.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
8. **Refuse an interactive login without `openid`** (`code-review-client.adoc` § CF-14). Nothing checks the scope, the user
   logs in, the code is used, and `exchange` then fails for a missing ID token. Refuse in `authorize`, `authorizePushed` and
   the step-up forms, before a redirect or a pushed request, also for a per-call scope override.
   Done-when: at `04ecda64` `authorize` returns a redirect without `openid` in the scopes; after the change it is refused, and
   no pushed request is sent.
   - Skills: pm-dev-java:java-core
   - Persona: implementer
9. **Type the missing ID token** (`code-review-client.adoc` § CF-13). `exchange` throws `IllegalStateException` when the token
   answer has no ID token; CLIENT-25 asks for the typed exceptions of commons. Throw `ClientProtocolException`. Keep the
   `IllegalStateException` for a missing token endpoint and document it on `exchange`, `obtainToken` and the refresh methods.
   Done-when: at `04ecda64` the missing ID token is an `IllegalStateException`; after the change a `ClientProtocolException`.
   The three Javadocs name the missing endpoint.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc
   - Persona: implementer
10. **Keep `state` and `nonce` out of `toString()`** (`code-review-client.adoc` § CF-16). `AuthorizationCodeFlow.
    AuthorizationRedirect` and `StepUpHandler.StepUpRequest` use the generated `toString()`, which prints the whole
    authorization URL. Print the endpoint without its query, as `CallbackParameters` hides such values, and add tests.
    Done-when: at `04ecda64` both strings hold `state` and `nonce`; after the change neither does.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-testing
    - Persona: implementer
11. **Record a blocked address and a forged login** (`security-review.adoc` § SD-7). A refused internal address, a refused
    endpoint path and a wrong `state` are logged at DEBUG; a wrong `nonce` and a wrong `at_hash` not at all. Only `iss` has a
    WARN. Add WARN records with the next free numbers: for the refused address the issuer and the kind of endpoint, never the
    URL; for `state`, `nonce` and `at_hash` no value. An attacker can cause the `state` record at will: bound its rate as the
    pending-login store does. Count no events: correct COMMONS-15 to say which side uses `SecurityEventCounter`; ask the
    operator whether to count them instead. The BFF warning stays as it is; the client record beside it names the reason.
    Done-when: at `04ecda64` none of these refusals writes a record above DEBUG; after the change each writes one WARN that holds
    no URL, token or `state`, and `doc/LogMessages.adoc` lists them.
    - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc
    - Persona: implementer
12. **Own size limits for token, PAR and userinfo answers** (`code-review-client.adoc` § CF-2). The three clients build a
    default `ParserConfig`: 8 KiB per body and 4 KiB per JSON string. `ClientConfiguration` has no setting for either, so a user
    whose access token passes 4096 characters can never log in, and a refresh ends the session. Add two settings, for the body
    and for one string, with a requirement id and the Quarkus properties beside `sheriff.client.discovery-document-max-size`.
    Proposed defaults, for the operator to confirm: 32 KiB per string (the largest token the validator takes, the encrypted
    one) and 128 KiB per body. Change the tests that pin the old bounds. Name both limits in `retrieval-flow.adoc`.
    Done-when: at `04ecda64` a token answer with an access token of 5000 characters is refused as redeemed; after the change it
    is read, and an answer above a configured limit is refused with that limit in the message.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:javadoc
    - Persona: implementer
13. **Never quote the provider's answer** (`code-review-client.adoc` § CF-5, § CF-25). The JSON library's message can hold up to
    20 characters before and after the error position. `TokenEndpointClient.parse`, `ParClient.parse`, `DiscoveryResolver.parse`,
    `UserInfoClient` and the DEBUG lines of `OAuthErrorReader` and of the `cnf` check carry that message, escaped but whole, and
    attach the parser's exception as the cause. Use a fixed text such as "not valid JSON" and attach no parser exception. Add
    tests that search message, cause chain and log for a marker placed inside a token. In the same classes correct the comment
    that they add "no transport hardening of its own" (also in `RevocationClient` and in the discovery package comment, which
    calls `ProviderMetadata` immutable although its fields are public): all use `BackChannelHttp`.
    Done-when: at `04ecda64` the parser's message and its exception are part of the thrown exception; after the change the marker
    appears in no message, cause or record of these paths, and the comment sentence is gone from the client main sources.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
    - Persona: implementer
14. **Bound the nesting of a remote document and test the discovery refusals** (`security-review.adoc` § SD-3,
    `test-review-client.adoc` § TF-1). `DiscoveryResolver.parse` limits the size only. About 15000 nested arrays end in a
    `StackOverflowError`, which passes the discovery cache: no last good document, no back-off, no record. Check the depth
    against `ParserConfig.getMaxNestingDepth()` before the parser runs, also for the other documents the client reads. Put the
    scan inside the client; ask the operator before moving `NonValidatingJwtParser` code. Refuse with `TransportException`, so
    the BFF logout handles it. In `DiscoveryAdversarialTest` add three refusals with their fixed messages: no `issuer`, the right
    issuer plus a suffix, no `token_endpoint`. Add a nested document to `CachingDiscoveryResolverAdversarialTest`.
    Done-when: at `04ecda64` no depth bound exists in the client; after the change the nested document is refused with
    `TransportException` and the cached one is served. The three issuer and endpoint refusals hold at `04ecda64`.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
    - Persona: implementer
15. **Resend only for `use_dpop_nonce`** (`code-review-client.adoc` § CF-7). `TokenEndpointClient.requestToken` resends every
    refused request whose answer has a `DPoP-Nonce` header, except `invalid_scope` and `invalid_target`: also after `503`,
    `invalid_grant` or `invalid_client`. A server that rotated the refresh token and failed with `503` gets the old token again.
    Resend only for a `4xx` whose error code is `use_dpop_nonce`. Correct the code comment, ADR-0010 and the places that
    describe the rule (`retrieval-flow.adoc`, `token-handling.adoc`, CLIENT requirements, threat model).
    Done-when: at `04ecda64` a `503` and an `invalid_grant` with the header reach the server twice; after the change once. A
    `400 use_dpop_nonce` is still sent twice (holds at `04ecda64`).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-documents:ref-asciidoc
    - Persona: implementer
16. **Make the PAR tests able to fail** (`test-review-client.adoc` § TF-5, § TF-12). #1045 added tests by status and error code,
    so removing the status check now fails them. Left: add a refused status whose body holds a valid `request_uri`, and assert
    the message of the size refusal. The four "no leak" assertions of `ParClientTest` compare the mock's own constant with the
    values pushed and cannot fail: remove them or assert the exact `request_uri` the server sent.
    Done-when: with the status check of `ParClient` removed the new case fails, and no assertion compares constant and values.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
17. **Refuse an issuer with a query, a fragment or user information** (`code-review-client.adoc` § CF-9,
    `test-review-client.adoc` § TF-7). `ClientConfiguration.validateIssuerUrl` asks only for an absolute `http(s)` URL with a
    host, so `?tenant=1` ends up in front of the well-known suffix. The refusal repeats the raw value, a password included.
    Refuse the three parts and do not repeat the value. Change `shouldRejectIssuerWithoutHost` to `https:///realms/x` and
    `https:foo`: today's `urn:` value is refused by the scheme check.
    Done-when: at `04ecda64` the three forms build; after the change they are refused with a message without the value. With the
    host check removed, the changed test fails.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
18. **Check the redirect URI and the secret** (`code-review-client.adoc` § CF-10). The configuration accepts a blank, relative,
    fragmented, `javascript:` or line-broken `redirectUri`, and `CLIENT_SECRET_BASIC` without a secret. When a redirect URI is
    given, require it absolute, without fragment and control characters, and `https` unless `allowInsecureHttp` is set. Require
    a secret for a secret-based method. A client without a redirect URI stays valid. Change the tests and fixtures that build a
    configuration the rules refuse. Check first which callers build a secret-based configuration and inject another strategy.
    Ask the operator whether to narrow the Javadoc instead if the secret rule breaks them.
    Done-when: at `04ecda64` each of these configurations builds; after the change each is refused.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
    - Persona: implementer
19. **Refuse an empty challenge** (`code-review-client.adoc` § CF-12). `new StepUpChallenge(null, null)` is allowed, and
    `verify` and `verifyStoredSession` then check nothing and return. Refuse it on entry of every public `verify` form and of
    `verifyStoredSession` with `ClientProtocolException`. Do not refuse it in the record's constructor without care: the forms
    with a step-up start build a challenge without `max_age` internally, which is empty when `max_age=0` came alone, and pass it
    to the overridable two-argument `verify`. That path must keep working. Change CLIENT-34, the step-up specification and the
    test that pins the pass.
    Done-when: at `04ecda64` `verify` returns for an empty challenge; after the change each public form refuses it. A challenge
    with `max_age=0` alone and a step-up start is still verified (holds at `04ecda64`).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java:javadoc
    - Persona: implementer
20. **Read the step-up challenge strictly and assert outcomes** (`security-review.adoc` § SB-8,
    `test-review-client.adoc` § TF-11). `StepUpChallengeParser.parse` uses the lenient mode, so
    `acr_values="gold" Basic realm="x"` gives the `acr` `gold" Basic realm="x`, and a quoted value without its end is accepted.
    CLIENT-31 says a value followed by another scheme is refused. Use the strict mode, as the scope parser does. In
    `ParsedChallengeParserMethodsTest` assert the expected outcome in each row, not only that two methods agree.
    Done-when: at `04ecda64` both values give a challenge; after the change both give none, and every row of the test states its
    outcome.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: implementer
21. **Read challenges of the `DPoP` scheme** (`code-review-client.adoc` § CF-11). Only `Bearer` challenges are read, so
    `DPoP error="insufficient_user_authentication", acr_values="mfa"` gives nothing and the client sees a plain `401`. RFC 9470
    section 3 defines the error for other schemes too. Read `DPoP` challenges with the rules of `Bearer` in the step-up parser,
    the scope parser and the list parser; state at outline which challenge wins when both schemes are present. Change the test
    that pins the empty result, CLIENT-12, CLIENT-17 and CLIENT-31. The operator may instead decide to state the limit.
    Done-when: at `04ecda64` the example gives no challenge; after the change it gives `acr_values` `mfa`.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
    - Persona: implementer
22. **Complete the parser Javadoc** (`code-review-client.adoc` § CF-26). The list of refused inputs on `WwwAuthenticateParser`
    and in CLIENT-31 lacks two refusals that `BearerChallengeParams` applies: an `auth-param` after a scheme directly followed by
    a comma, and a scheme not followed by a space. `CallbackParameters.parse` also throws `IllegalArgumentException` for a
    malformed percent encoding; its `@throws` names only the repeated parameter. Add the cases.
    Done-when: a read shows the two refusals in the Javadoc and in CLIENT-31, and the encoding case in the `@throws`.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter

Done-when for part A (deliverables 1 to 4): the Maven build of `token-sheriff-client` and its dependents passes,
including the integration tests (a refusal of a real Keycloak token is a blocker and is reported, not worked around);
the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is
answered and resolved; the PR names every finding id.

Done-when for part B (deliverables 5 to 7): the Maven build of `token-sheriff-client` passes and its coverage does not
fall; new-code Sonar findings are read at the head (`unknown` if unread, never `0`); every review comment is answered
and resolved; the PR names every finding id.

Done-when for part C (deliverables 8 to 11): the Maven build of `token-sheriff-client` and its dependents passes,
including the integration tests (a refused real login is reported, not worked around); new-code Sonar findings are read
at the head (`unknown` if unread, never `0`); every review comment is answered and resolved; the PR names every finding
id.

Done-when for part D (deliverables 12 to 16): the Maven build of `token-sheriff-client` and its dependents passes with
the integration tests; new-code Sonar findings are read at the head (`unknown` if unread, never `0`); every review
comment is resolved; the PR names every id.

Done-when for part E (deliverables 17 to 18): the Maven build of `token-sheriff-client` and its dependents passes,
including the integration tests (a refusal of a configuration the tests set up is reported, not worked around); new-code
Sonar findings are read at the head (`unknown` if unread, never `0`); every review comment is answered and resolved; the
PR names every finding id.

Done-when for part F (deliverables 19 to 22): the Maven build of `token-sheriff-client` and of the modules that depend
on it passes, including the integration tests of the step-up; the pull request's open new-code Sonar findings are read
at the head (`unknown` for a failed read, never `0`); every review comment is answered and resolved; the pull request
names every finding id it closes.

Done-when for the plan: every part above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the pull request changes at most 100 files; the Sonar read at the head
shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered and resolved;
the pull request names every finding id.

## Standing Constraints

- Name every finding id this plan closes in the pull request and in the inbox message.
- Behaviour a consumer can notice (a new refusal, a changed default, a changed public signature, a new log record) is
  named in the pull request and in the inbox message, so the orchestrator can write the hand-off notes for API Sheriff,
  Audit Notary and the NiFi extensions.
- No new dependency, no new public API and no new setting unless a deliverable cannot be met without it; then name it in
  the pull request, give it a requirement id, and ask the operator first for a dependency.
- Pre-1.0: no deprecation; change or remove.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. One integration stack per
  machine.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.
- A security-expert review of the changed lines runs before the merge.
- A finding of this plan that turns out fixed or wrong at the start is dropped and named in the inbox message.
- Size: the pull request changes at most 100 files, the review limit of CodeRabbit. Count the changed files against
  `main` before each push. When the next deliverable would pass the limit, stop at a deliverable boundary, land what is
  complete, and name every deliverable left out in the pull request and in the inbox message; the orchestrator stages
  them as a follow-up plan. Do not cut a deliverable short to save files.
- Work the parts in the order of the deliverables and commit per part, so that a part left out for the size limit takes
  no other part with it.
- Part B: Tests only. A test that shows a defect in the code is reported in the inbox message, not fixed in silence; a
  fix that is needed to keep the build green is named in the pull request.
- Parts B and F: A test class that is new or grows stays at or below 500 lines where possible.
- Part C: The client refresh path has its own coverage gates; keep them green.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main`. Since `04ecda64` the client module changed only in `PrivateKeyJwtAuth`, its
  key-fit test and the flood test of #1086.
- Refuted, deliverable 1: only the test fixtures of the client use a second issuer (`AuthorizationCodeFlowTest`, lines
  83 to 100). The fixtures of the session module and of the BFF extension already use one (`CookieSeamFixture` line
  53, `BffFixture` line 81, `SessionRefreshDispositionTest` line 448); confirm it with their builds. The two test
  directories stay in Expected Surface for deliverable 8 (session, `SessionStepUpGuardsTest`) and deliverable 18 (BFF
  tests).
- Refuted, deliverable 12: the BFF extension needs no properties of its own for the two limits. `BffConfigMapper`
  (line 309) builds its client with `ClientConfigMapper.map` over `sheriff.client.*`, so a property added to
  `ClientConfigMapper` reaches a BFF application. Nothing is handed to PLAN-10 for it; say so in the landing message.
- Deliverable 8 changes `SessionStepUpGuardsTest` (no `openid` scope, a real `StepUpHandler` at line 272).
- Deliverable 18: the secret rule fires inside `ClientConfigMapper.map` (called at `BffConfigMapper` line 309) before
  the check of the BFF extension itself (lines 335 to 338), which then cannot be reached. `BffConfigMapperTest` (lines
  473 to 475) expects the property name in the message. This plan changes no main code of the BFF extension: keep the
  property name in the message a BFF application gets, or change the expectation of that test, and name the
  unreachable check in the landing message so that PLAN-10 removes it. The rule also changes
  `TokenSheriffClientProducerTest.shouldApplyDefaults` (lines 117 to 131: a secret-based method with no secret) and
  makes `requireSecret` of the producer unreachable.
- Deliverable 19: the five-argument `verify` passes the challenge emptied by `max_age=0` through the public
  four-argument `verify` (`StepUpResultVerifier` line 278), not only through the two-argument one, and `SessionStepUp`
  (line 297) uses that path. A refusal on entry of every public form would break it. Refuse the empty challenge where
  a caller hands it in, and let the internal hand-over of the forms with a step-up start pass.
- Deliverable 14: code of `token-sheriff-validation` stays Java 21 (#1083): no unnamed variable `_`, no newer API.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

## Claim Labels

- OBSERVED: `exchange` calls the callback handler before the `iss` check and compares no token issuer — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java` § `exchange` (lines 435-492)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AuthorizationCodeFlow.java:435-492: callbackHandler.handle (442) runs before issValidator.validate (449); no token issuer compare (476, 485)
- OBSERVED: only the two-argument bridge compares the ID token with the client — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java` § `requireIssuedTo` (line 101)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IdTokenValidationBridge.java:93-117: requireIssuedTo runs only when client != null; the one-argument constructor sets null (71-74)
- OBSERVED: refresh and client credentials compare no issuer of the access token — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java` § `redeem` (line 394) and `ClientCredentialsFlow.java` § `obtainToken` (line 125)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshFlow.java:394 and ClientCredentialsFlow.java:147 only validate; no compare with the configured issuer (RefreshResultVerifier.java:152 compares access with ID token iss)
- OBSERVED: `FlowContext` has no issuer field and three public `create` methods — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/FlowContext.java` § `create` (lines 90-121)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: FlowContext.java:63-70 has no issuer field; public create methods at lines 90, 101, 114
- OBSERVED: step-up mints its context with `FlowContext.create` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java` (line 222)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpHandler.java:222 calls FlowContext.create
- OBSERVED: an absent `iss` passes without a record unless the metadata announces it, and a present one is escaped before the log — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/IssValidator.java` § `validate` (lines 59-79)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssValidator.java:59-79: absent iss returns silently unless required (65-70); mismatched value is sanitised before the log (75)
- OBSERVED: the metadata flag for `iss` is bound to its JSON name — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/ProviderMetadata.java` (lines 110-111)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ProviderMetadata.java:110 binds authorization_response_iss_parameter_supported with @JsonAttribute
- OBSERVED: discovery strips a trailing slash on both sides — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java` § `validateIssuer` (line 245)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DiscoveryResolver.java:245 strips the trailing slash on both sides
- OBSERVED: the callback handler checks `state` and throws for `error` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackHandler.java` § `handle` (lines 64-90)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CallbackHandler.java:64-90: state check 78-81, error refusal 82-86
- HYPOTHESIS: no other code compares the document issuer with the configured one for these operations — confirm/refute with a content search for `getIssuer()` at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: getIssuer() search: only DiscoveryResolver.java:244-245 compares the document issuer; CachingDiscoveryResolver and AuthorizationRequestBuilder only log it
- HYPOTHESIS: many tests of the client, the session module and the BFF extension use a second issuer and need a fixture change — confirm/refute at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlowTest.java` § `config` and with their builds (verify-at-outline)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 1). Read: Client flow tests use a second issuer (AuthorizationCodeFlowTest.java:83-100); session and BFF tests use one (CookieSeamFixture.java:53, BffFixture.java:81, SessionRefreshDispositionTest.java:448)
- HYPOTHESIS: the probe results of the report for SB-1, SB-3, CF-8 and CF-15 hold; the probes were not repeated — confirm/refute with the tests written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Probes need tests run; reading agrees: FlowContext holds no issuer and no operation compares the handed document's issuer with the configuration
- Verify-first clause (part A): write the failing test of deliverables 1 to 3 first and run it at the base; if one already passes, drop that part and say so.
- OBSERVED: the PKCE and code-injection tests assert difference and alphabet, no length — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/PkceChallengeTest.java` (lines 57-82) and `CodeInjectionTest.java` (lines 58-69)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PkceChallengeTest.java:57-82 asserts alphabet and difference, CodeInjectionTest.java:58-69 difference only; no length assertion
- OBSERVED: the duplicate cases use plain names only — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/CallbackParametersTest.java` (lines 72-100)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CallbackParametersTest.java:90-100 duplicates plain state and code; no encoded name in the client tests
- OBSERVED: the comment on the missing `SSLContext` seam stands — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WiredFlowHttpsTest.java` (lines 64-65)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WiredFlowHttpsTest.java:64-65 still says there is no client-side SSLContext injection seam
- OBSERVED: `awaitParked` accepts any waiting thread and `awaitJoined` checks the frame — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/CachingDiscoveryResolverSupport.java` (lines 90-126)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CachingDiscoveryResolverSupport.java:91-99 awaitParked accepts any WAITING thread; awaitJoined (105-126) checks the join frame
- OBSERVED: the three support methods have no caller outside their definition — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WiredFlowTestSupport.java` (lines 170-197) by search
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WiredFlowTestSupport.java:170, 190, 197 (dpopAuthorizationCodeFlow, refreshFlow, stepUpHandler) have no caller
- HYPOTHESIS: the report's counts of 31 private `config()` methods and 13 key pair places still hold, and three test classes write the default URL; not recounted — confirm/refute with a content search at `token-sheriff-client/src/test/java/` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Search counts 31 no-arg private config() and 13 RSA key pair sites; default URL written in three classes (FlowOptions:175, BuilderParameters:164, BuilderTest:394)
- HYPOTHESIS: the mutants of TF-4 and TF-8 leave the suite green; they were not rerun — confirm/refute by applying each locally and never committing it (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Mutation run needed; by reading the client tests assert no length and send no encoded name
- Verify-first clause (part B): for each new assertion, show once that it fails with the defect it names; drop an assertion that cannot.
- OBSERVED: the request builder checks no `openid` scope — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilder.java` § `assemble` (lines 270-294)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AuthorizationRequestBuilder.java:270-294 assemble has no openid check
- OBSERVED: a missing token endpoint and a missing ID token are `IllegalStateException` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java` § `exchange` (lines 451, 478), `ClientCredentialsFlow.java` (line 127), `RefreshFlow.java` (line 361)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IllegalStateException at AuthorizationCodeFlow.java:451-452 and 478-479, ClientCredentialsFlow.java:127-128, RefreshFlow.java:360-361
- OBSERVED: both redirect records keep the generated `toString()` — read at `AuthorizationCodeFlow.java` § `AuthorizationRedirect` (line 501) and `StepUpHandler.java` § `StepUpRequest` (line 279)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AuthorizationRedirect (AuthorizationCodeFlow.java:501) and StepUpRequest (StepUpHandler.java:279) override no toString
- OBSERVED: the refused address and the `state` mismatch log at DEBUG — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java` § `applyHostEgressPolicy` (lines 368-376) and `flow/CallbackHandler.java` (lines 78-81)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BackChannelHttp.java:373 and CallbackHandler.java:78-81 log at DEBUG
- OBSERVED: the nonce and `at_hash` refusals throw without a record — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java` (lines 138-139, 184)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IdTokenValidationBridge.java:138-139 and 184 throw without a log record
- OBSERVED: the pending-login store writes its saturation warning at most once a minute — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/InMemoryPendingAuthorizationStore.java` § `refuse` (lines 266-278)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemoryPendingAuthorizationStore.java:266-279 refuse; WARN_INTERVAL is one minute (line 98)
- OBSERVED: the highest used WARN number of the client is 120 — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java` § `WARN`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientLogMessages.java:312 has identifier 120, the highest WARN; doc/LogMessages.adoc:221 says 100-120
- OBSERVED: the BFF catches `TokenSheriffException` and `IllegalStateException` together on the callback — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java` (line 475)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffEndpoints.java:475 catches TokenSheriffException, IllegalStateException and IllegalArgumentException together
- HYPOTHESIS: tests and examples start logins without `openid` — confirm/refute with the build of the client, session, Quarkus and integration-test modules (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionStepUpGuardsTest.java:57-63 sets no scope and line 272 starts a real step-up request; client, BFF and IT login starts seen use openid
- Verify-first clause (part C): write the failing test of each deliverable first; if one already passes, drop that part and say so.
- OBSERVED: the token and PAR clients take their size bound from a default `ParserConfig` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java` § constructor (lines 120-124) and `ParClient.java` § constructor (lines 75-83)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenEndpointClient.java:120 and ParClient.java:75-83 build a default ParserConfig
- OBSERVED: the defaults are 8 KiB per payload and 4 KiB per string — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/ParserConfig.java` (lines 92, 103, 252)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ParserConfig.java:92 payload 8 KiB, line 103 string 4 KiB, line 252 limitStringBuffer
- OBSERVED: the token, PAR and userinfo parse paths put the sanitised parser message into the exception and attach the cause — read at `TokenEndpointClient.java` § `parse` (lines 655-660), `ParClient.java` § `parse` (lines 201-210), `token/UserInfoClient.java` (lines 276-278)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenEndpointClient.java:655-661, ParClient.java:201-210, UserInfoClient.java:276-278 quote the sanitised message and attach the cause
- OBSERVED: only an unchecked parser failure is wrapped in a fixed text — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/OAuthErrorReader.java` § `deserialize` (lines 283-297)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: OAuthErrorReader.java:283-297 wraps only a RuntimeException in the fixed text
- OBSERVED: the discovery parse has a size bound and no depth bound — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java` § `parse` (lines 207-237)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DiscoveryResolver.java:207-237 checks size (212) and no nesting depth
- OBSERVED: discovery refuses a missing or different issuer and a missing token endpoint — read at the same file § `validateIssuer` (lines 239-253) and § `validateTokenEndpoint` (lines 306-311)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DiscoveryResolver.java:239-253 validateIssuer and 306-311 validateTokenEndpoint refuse as stated
- OBSERVED: the depth scan of the token parser is a private method — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/NonValidatingJwtParser.java` § `enforceStructuralBounds` (lines 688-754)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParser.java:703 enforceStructuralBounds is private
- OBSERVED: the nonce retry does not look at status or error code beyond two exclusions — read at `TokenEndpointClient.java` § `requestToken` (lines 278-293)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenEndpointClient.java:278-293 excludes only scope and target refusals; dpopNonceChallenge (533-541) reads the header only
- OBSERVED: the discovery tests cover a wrong issuer and neither a missing issuer nor a missing token endpoint — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/DiscoveryAdversarialTest.java` (lines 87-113) and a search of the client tests
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DiscoveryAdversarialTest.java:105-113 covers a wrong issuer; no client discovery test covers a missing issuer or token_endpoint
- OBSERVED: the four no-leak assertions compare the returned `request_uri` with pushed values — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ParClientTest.java` (lines 117-155)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ParClientTest.java:130-135 compares request_uri with pushed state, nonce, code_challenge; the fourth (154-155) with the literal state=
- HYPOTHESIS: a parser message shows parts of a token, a token of 4096 characters is the first refused, and a nested document of 60 KB overflows the stack (report's probes, not repeated) — confirm/refute with the tests written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Probe results (parser message content, 4096 boundary, stack overflow) need a test run
- HYPOTHESIS: the BFF extension needs its own properties for the two new settings — confirm/refute by reading the configuration mapping of `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` (verify-at-outline); if it does, say so in the inbox message and change nothing there, because PLAN-10 (part L) adds them
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 12). Read: BffConfigMapper.java:309 builds the BFF client with ClientConfigMapper.map over sheriff.client.*
- Verify-first clause (part D): write the failing test of deliverables 12 to 15 first; if one already passes, drop that part and say so.
- OBSERVED: the constructor assigns `redirectUri` unchecked and asks no secret of a secret-based method — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/ClientConfiguration.java` § constructor (lines 419-461)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfiguration.java:419-461: redirectUri assigned unchecked (433), no secret requirement
- OBSERVED: the issuer check looks at scheme and host only and repeats the value — read at the same file § `validateIssuerUrl` (lines 544-557)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfiguration.java:544-557 checks scheme and host and repeats the raw value
- OBSERVED: a provided secret is refused only when blank — read at the same file § `validateClientSecret` (lines 522-527)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfiguration.java:522-527 refuses only a blank secret
- OBSERVED: the test of a hostless issuer uses a `urn:` value — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/config/ClientConfigurationTest.java` § `shouldRejectIssuerWithoutHost` (lines 408-409)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfigurationTest.java:408-409 uses urn:example:issuer
- OBSERVED: an existing test builds `CLIENT_SECRET_POST` without a secret — read at the same test file § `shouldHonourValueEquality` (lines 303-306)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfigurationTest.java:303-306 builds CLIENT_SECRET_POST without a secret
- HYPOTHESIS: other tests and examples build configurations that the new rules refuse (a `http` redirect URI, no secret) — confirm/refute with the build of the client, session, Quarkus and integration-test modules (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No secret: FetchPathAttackDatabaseTest.java:101-107, BackChannelHttpTlsTrustTest.java:221-225, TokenSheriffClientProducerTest.java:119-127; no refused http redirect URI or example found
- HYPOTHESIS: the Quarkus producer of the client already requires the secret — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/TokenSheriffClientProducer.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffClientProducer.java:330-333 and 405-412 require the secret for the ClientAuthentication bean only; clientConfiguration builds without one
- Verify-first clause (part E): write the failing test of each deliverable first; if one already passes, drop that part and say so.
- OBSERVED: the two basic verify methods check only the constraints that are present — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java` § `verify` (line 160) and § `verifyStoredSession` (line 296)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpResultVerifier.java:160-167 and 296-303 check only present constraints
- OBSERVED: the forms with a step-up start call `verify` with `withoutMaxAge(challenge)` — read at the same file (lines 237, 278, 370)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpResultVerifier.java:237 and 278 call verify with withoutMaxAge(challenge), defined at 370-372
- OBSERVED: the public record accepts two nulls — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java` § `StepUpChallenge` (lines 144-161)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpChallengeParser.java:144-147: record has no constructor check, two nulls are accepted
- OBSERVED: the step-up parser parses in lenient mode — read at the same file § `parse` (lines 80-87)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpChallengeParser.java:81-82 parses with Mode.LENIENT
- OBSERVED: only the `Bearer` scheme is read — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java` § `BEARER_SCHEME` (lines 75, 128, 490)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerChallengeParams.java:75, 128, 290, 323 read only Bearer; no DPoP handling in the challenge parsers
- OBSERVED: one test row with `max_age="abc"` asserts only that two methods agree — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ParsedChallengeParserMethodsTest.java` (lines 64-80)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ParsedChallengeParserMethodsTest.java:70 and 78-80: the max_age=abc row only asserts both methods agree
- OBSERVED: the Javadoc list and CLIENT-31 do not name the two refusals — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParser.java` (lines 38-51) and `doc/client/requirements.adoc` § `CLIENT-31`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WwwAuthenticateParser.java:38-51 and requirements.adoc:889-896 (CLIENT-31) omit both refusals named at BearerChallengeParams.java:155-158
- HYPOTHESIS: the session and BFF code never pass an empty challenge to the verifier — confirm/refute at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionStepUp.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionStepUp.java:211 and 328-340 refuse an empty challenge; BffEndpoints.java:361-363 passes only into begin
- HYPOTHESIS: the strict mode refuses no header a supported provider or the validation module's builder sends — confirm/refute with `StepUpChallengeRoundTripTest` and the step-up integration tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs StepUpChallengeRoundTripTest and the step-up integration tests run against real provider headers
- HYPOTHESIS: the lenient results of SB-8 occur as the report's probe says; the probe was not repeated — confirm/refute with the test written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Probe needs a test run; BearerChallengeParams.java:56 and 630-631 show lenient mode keeps an unterminated quoted value verbatim
- Verify-first clause (part F): write the failing test of deliverables 19 to 21 first; if one already passes, drop that part and say so.

## Expected Surface

- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/FlowContext.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/IssValidator.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackHandler.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/ClientConfiguration.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RevocationClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/` (fixtures with a second issuer)
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/` (fixtures with a second issuer)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/` (fixtures)
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- OBSERVED: `doc/client/best-practices.adoc`
- OBSERVED: `doc/client/specification/retrieval-flow.adoc`
- OBSERVED: `doc/client/specification/test-strategy.adoc` [append]
- OBSERVED: `doc/LogMessages.adoc` (only if a record is added) [append]
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/PkceChallengeTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/CodeInjectionTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/CallbackParametersTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WiredFlowHttpsTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WiredFlowTestSupport.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilderTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilderParametersTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlowOptionsTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/CachingDiscoveryResolverSupport.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/CachingDiscoveryResolverFailureHandlingTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/CachingDiscoveryResolverRefreshPathTest.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilder.java` (only if the scope check lands there)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/internal/`
- OBSERVED: `doc/commons/requirements.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/OAuthErrorReader.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/hardening/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/`
- OBSERVED: `doc/client/specification/token-handling.adoc`
- OBSERVED: `doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParsedBearerChallenge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackParameters.java`
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part B follows part A; part C follows part A; part D follows part A; part E follows part D. The
  order of the deliverables keeps this.
- Overlaps with (part A): part D of this plan, part E of this plan and part C of this plan change some of the same files
  and land after this part; the document plans edit other sections. The client lifecycle work (PLAN-05, PLAN-09,
  PLAN-10) is expected to change `RefreshFlow` and `RevocationClient` too.
- Adjacent to (part A):
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`, not changed
  here (the client lifecycle work (PLAN-05, PLAN-09, PLAN-10), CL-3). PLAN-22 of `client-framework-aspects` (SA-1)
  changes the `typ` check in `TokenHeaderValidator`; this part does not touch it.
- Order (part B): after part A of this plan.
- Sequencing (part B): that plan changes the fixtures of the flow tests (issuer), which this part then collects in one
  place.
- Overlaps with (part B): part C of this plan and part E of this plan may change fixtures in the same files.
- Adjacent to (part B): `token-sheriff-client/src/main/java/` (read, not changed). PLAN-22 of `client-framework-aspects`
  (SA-1) is not near.
- Order (part C): after part A of this plan.
- Sequencing (part C): both change the same methods of `AuthorizationCodeFlow`, `StepUpHandler`, `CallbackHandler` and
  `RefreshFlow`.
- Overlaps with (part C): PLAN-09 (part B) changes the Javadoc of `RefreshFlow` afterwards. The client lifecycle work
  (PLAN-05, PLAN-09, PLAN-10) is expected to change `IdTokenValidationBridge` (CL-3) and `RefreshFlow`.
- Adjacent to (part C): `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` (its warnings are not changed).
  PLAN-22 of `client-framework-aspects` (SA-1) changes `TokenHeaderValidator`; this part does not touch it.
- Order (part D): after part A of this plan.
- Sequencing (part D): both add to the constructor of `ClientConfiguration` and change `DiscoveryResolver`.
- Overlaps with (part D): part E of this plan (`ClientConfiguration`), PLAN-09 (part D) (two test classes), PLAN-09
  (part B) (documents). The client lifecycle work (PLAN-05, PLAN-09, PLAN-10) is expected to change
  `TokenEndpointClient`, `UserInfoClient` and `RevocationClient`: sequence with its plans.
- Adjacent to (part D): `token-sheriff-validation/` (the parser bounds live there and are read, not changed). PLAN-22 of
  `client-framework-aspects` (SA-1) changes `TokenHeaderValidator`; this part does not touch it.
- Order (part E): after part D of this plan.
- Sequencing (part E): both change the constructor of `ClientConfiguration`; this part is written on the new settings.
- Overlaps with (part E): part C of this plan and part B of this plan may change test fixtures in the same directory;
  PLAN-09 (part D) adds messages to `ClientConfigurationTest` afterwards.
- Adjacent to (part E): `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/` (its producer is not changed).
  PLAN-22 of `client-framework-aspects` (SA-1) is not near.
- Overlaps with (part F): the other parts of this topic area edit `doc/client/requirements.adoc` and `threat-model.adoc`
  in other requirements and rows; PLAN-09 (part D) follows this part.
- Adjacent to (part F): `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java` (not
  changed here) and the server-side challenge builder in `token-sheriff-validation/`. SA-1 (PLAN-22 of
  `client-framework-aspects`) is not near.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-01-client-login-flow.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
