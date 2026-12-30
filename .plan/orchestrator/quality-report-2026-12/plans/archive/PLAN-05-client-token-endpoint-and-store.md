# PLAN-05: Client: token endpoint, client keys, ID token checks, token store and userinfo

epic: quality-report-2026-12
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 28 deliverables in 7 parts, one part per topic. Each part names the findings of the quality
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

The part of `token-sheriff-client` that talks to the token and userinfo endpoints and keeps tokens hides exchange
failures, accepts client keys and assertions it should check, and leaves rules of the token store unstated. This plan
closes the findings of the token endpoint client, client authentication, the `at_hash` checks, the token store and
userinfo.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 5: The token endpoint exchange: fresh assertion on retry, nonces, and failures after a
  success (CL-1).** A token request that is sent again must be one the server can accept. A failure after a success
  status counts as a redeemed grant, and a successor token the client has read is not lost. Text of the remote peer
  reaches logs and messages sanitised only. Scope: CL-1, CL-26, CL-5, CL-6 and CL-15 of the quality report of December
  2026. It leaves out the userinfo DPoP nonce (CL-13, part F of this plan) and the retry conditions of CF-7, which
  another workstream owns.
- **Part B, deliverables 6 to 10: Client keys and the assertion audience are checked, and credentials are tested by
  value.** A proof key that gives no protection is refused when it is configured. The documents name the right assertion
  audience and say what mTLS does not check. The credential tests compare values, not only presence. Scope: CL-10,
  CL-11, CL-24, TL-9, TL-10 and TL-15 of the quality report of December 2026. It leaves out the repeated assertion of a
  nonce retry (CL-1, part A of this plan) and the pending-login bounds (BF-27, PLAN-10 (part D)).
- **Part C, deliverables 11 to 13: Say what the client stores, shares and binds, and what it leaves to the
  application.** The documents promise storage "protected at rest" that nobody provides, ask for a shared pending-login
  store that cannot be written, and do not say that the code is not bound to the DPoP key. This part makes these texts
  true and names the duties of the application. Scope: This part closes DC-11, SB-5 and SB-6 of the quality report of
  December 2026. It changes documents and Javadoc only. The test claims, the leftovers and the refresh texts belong to
  PLAN-09 (part B).
- **Part D, deliverables 14 to 15: The ID token `at_hash` check, at login and at refresh (CL-3).** A correct ID token
  passes the `at_hash` check whatever algorithm signed it, and a wrong one does not. A refreshed ID token is held to the
  same check as the ID token of a login. Scope: CL-3, TL-13 and CL-20 of the quality report of December 2026. It leaves
  out the userinfo call (part F of this plan) and the client binding of the ID token, which another workstream owns.
- **Part E, deliverables 16 to 20: Token store and lifecycle manager: binding, rotation, logout and their documents
  (CL-2, TL-1).** The stored session keeps a good refresh token and its binding, a logout stays final, and the documents
  say what the default store does and does not do. The rules that are already right get tests that fail when the rule is
  removed. Scope: CL-2 (the rest of it), TL-1, CL-8, CL-22, TL-3, CL-7 and CL-17 of the quality report of December 2026.
  It leaves out the other test gaps of the refresh path (PLAN-09 (part A)) and the Javadoc labels (PLAN-09 (part C)).
- **Part F, deliverables 21 to 24: The userinfo request and response.** The userinfo call works with DPoP nonces and
  loose claim types, refuses an ambiguous document and a broken access token, and has tests that can fail. Scope: CL-12,
  CL-14, CL-13, TL-2, CL-23, CL-25 and TL-5 of the quality report of December 2026. It leaves out the raw transport text
  of `UserInfoClient` (CL-15, part A of this plan) and the ID token checks (part D of this plan).
- **Part G, deliverables 25 to 28: Read step-up and scope challenges strictly and completely (CF-12, SB-8, CF-11).** An
  empty step-up challenge passes every check of the verifier, the step-up parser accepts a value followed by another
  scheme, and a challenge of the `DPoP` scheme is not seen although the engine uses DPoP. This part closes the three and
  completes the Javadoc of the parsers. Scope: This part closes CF-12, SB-8, TF-11, CF-11 and CF-26 of the quality
  report of December 2026. CF-4 and CF-23 are left out: #1045 fixed them. The attack sweeps over these parsers (TF-13)
  belong to PLAN-09 (part D).
  Moved here from PLAN-01 on 2026-12-29, which stopped before this part at the limit of 100 files.

## Deliverables

1. **A DPoP nonce retry carries a fresh client assertion.** CL-1, `code-review-client.adoc` § CL-1. `RefreshFlow`,
   `ClientCredentialsFlow` and `AuthorizationCodeFlow` call `clientAuthentication.decorate` once. `TokenEndpointClient.requestToken`
   encodes the form once and sends the same `body` again after `use_dpop_nonce`. With `private_key_jwt` both requests carry one
   `jti`, and a server that records it refuses the retry. Run the client authentication again for the retry, in all three flows,
   and correct the `requestToken` Javadoc that says the body is reused unchanged. `requestToken` is public and overridable:
   do not add an overload that production prefers over an overridable method (ADR-0006). Change the signature, or find a shape
   that keeps the overridden method on the path.
   Ask the operator: may the signature of `requestToken` change (recommended), or must another shape keep it?
   Done-when: a test token endpoint that records every `jti`, refuses a repeat and asks once for a nonce accepts the exchange of
   all three flows with `private_key_jwt`; it fails at `04ecda64`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
2. **The server's last DPoP nonce is used on the next request.** CL-26, `code-review-client.adoc` § CL-26. The client sends the
   first proof without a nonce every time and reads `DPoP-Nonce` only from a refused request. RFC 9449 section 8.2 asks the client
   to use a new nonce for all following token requests. Keep the last nonce for each token endpoint, from success and error
   answers, and send it on the first attempt. The store must be thread safe, bounded and must refuse the characters that
   `SenderConstraint` refuses today.
   Done-when: against an endpoint that answers `200` with a `DPoP-Nonce`, the second request carries that nonce and is not refused
   first; a later nonce replaces it. At `04ecda64` the second request carries none.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
3. **An interrupt after a success status counts as redeemed.** CL-5, `code-review-client.adoc` § CL-5. In
   `TokenEndpointClient.send` the `IOException` branch looks at the observed status and raises `RedeemedResponseException` for a
   `2xx`. The `InterruptedException` branch does not. An interrupt while the body of a `200` is read is then treated as "not
   redeemed", and the session keeps a refresh token the server may have rotated. Apply the same status check, keep the interrupt
   flag set, and correct the interrupt text in `token-handling.adoc`.
   Done-when: a test that interrupts the thread while the body of a `200` is read gets `RedeemedResponseException` with the
   interrupt flag set; at `04ecda64` it gets a plain `TransportException`. An interrupt before any status still is one.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
4. **A refused success response hands its refresh token to the disposition.** CL-6, `code-review-client.adoc` § CL-6. A parsed
   response with `Bearer` in answer to DPoP, without or with an unknown `token_type`, or without the needed `cnf.jkt`, raises
   `RedeemedResponseException`. `RefreshFlow.classify` maps it to `rotationUnknown()`, so the new refresh token is never revoked.
   Let the failure carry the parsed refresh token, never in a message, cause or `toString`, so the "rotated" row applies. Keep
   `rotationUnknown()` for a body that cannot be read. Check the text of `TokenSheriffClient-112` and `-113`.
   Done-when: a refresh answered with each of these forms and a new refresh token revokes that token and clears the session; at
   `04ecda64` no revocation is sent. An unparseable body still revokes nothing, which holds at `04ecda64`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
   - Persona: implementer
5. **Transport failure text is sanitised.** CL-15, `code-review-client.adoc` § CL-15. `TokenEndpointClient`, `ParClient`,
   `RevocationClient`, `DiscoveryResolver` and `UserInfoClient` log `e.getMessage()` of a failed exchange and copy it into the new
   exception. A broken status line with control characters then reaches the application log. Pass it through `LogSanitizer`, or map
   the failure once in `BackChannelHttp`. The attached cause prints the raw text too: drop it or replace it. Keep one sanitiser
   (ADR-0022) and keep the post-`2xx` distinction of the token endpoint.
   Done-when: for each of the five clients, a test with a broken status line that holds an escape character finds no escape
   character in the message, the cause chain or a log record; the same test fails before the change.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
   - Persona: security-expert
6. **The DPoP proof key is checked at construction.** CL-10, `code-review-client.adoc` § CL-10. `DpopProofGenerator` checks the
   key type only. It accepts RSA with 1024 bits and a public and private key of two different pairs. Refuse an RSA key below
   `JwkKeyHandler.MIN_RSA_KEY_SIZE_BITS`, and prove the pair by one signature that is verified with the public key, as
   `PemKeyPairLoader` does. `dpop` must not import `auth` (the client slices are free of cycles).
   Done-when: a 1024-bit RSA pair and a mixed pair are refused with a fixed text; both are accepted at `04ecda64`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
7. **The assertion audience is the issuer identifier.** CL-11, `code-review-client.adoc` § CL-11. The `PrivateKeyJwtAuth`
   Javadoc names the token endpoint URL (or issuer) as `aud`. The report says RFC 10070 allows only the issuer identifier. Change
   the Javadoc and the field comment, add the RFC to `references.adoc`, and let `RefreshClientAuthSpecIT` use the issuer. The BFF
   producer passes the issuer already.
   Ask the operator: keep the assertion header `typ` as `JWT` (recommended), or change it to `client-authentication+jwt`?
   Done-when: no text of the client names the token endpoint as audience; the integration test passes with the issuer against
   Keycloak.
   - Skills: pm-dev-java:javadoc, pm-dev-java:junit-integration, pm-documents:ref-asciidoc
   - Persona: implementer
8. **The mTLS constraint says what it does not check.** CL-24, `code-review-client.adoc` § CL-24. `SenderConstraint.mtls` says it
   "records the resulting binding". No code compares the `cnf.x5t#S256` of the issued token with the thumbprint. Say so in the
   public Javadoc and check the sentences about mTLS in `retrieval-flow.adoc`.
   Ask the operator: document the missing check (recommended; mTLS is alpha, ADR-0012), or compare the value?
   Done-when: the Javadoc of `mtls` states that the engine does not verify the binding of the issued token.
   - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
   - Persona: documenter
9. **Claims of the assertion and the proof are compared by value.** TL-9, `test-review-client.adoc` § TL-9. Parse the payload.
   Check `iat` against a clock, the assertion lifetime, two distinct `jti`, a client id, key id and nonce with quote and
   backslash, the nonce of a resource proof, and that `EdDSA` is refused where `HS256` is.
   Done-when: the new cases pass; each fails when the claim or the escaping it checks is removed locally.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
10. **The Basic encoding and two PEM refusals have real cases.** TL-10 and TL-15, `test-review-client.adoc` § TL-10, § TL-15.
    The Basic test uses letters only: add an id `a:b` and a secret `p%+ä` with the expected header written as a literal, and
    correct the unencoded expectation in `RefreshFlowScopeOverrideTest`. Add rows for a blank line and an empty body to
    `PemKeyPairLoaderContentTest`, both expecting `INVALID_BASE64`.
    Done-when: the cases pass; with the URL encoding or either PEM check removed locally, a case fails.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester
11. **Hand on the duty to protect tokens at rest** (`documentation-review.adoc` § DC-11). CLIENT-4 and CLIENT-22 say MUST
    protect at rest; the specifications state it as fact. The one store shipped keeps plain strings in memory, and the
    `TokenStore` Javadoc proposes Redis or a database without asking for encryption. Say in the requirements, the threat model
    and the specifications what the engine does and what an implementer of `TokenStore` and the application must do, and put the
    duty to encrypt into the Javadoc.
    Done-when: the `TokenStore` Javadoc names encryption as a duty of a persistent store, and no document states that the engine
    protects anything at rest.
    - Skills: pm-documents:ref-documentation, pm-dev-java:javadoc
    - Persona: documenter
12. **Say that started logins live in one process** (`security-review.adoc` § SB-5). `retrieval-flow.adoc` and the Javadoc of
    `InMemoryPendingAuthorizationStore` tell an application with several instances to supply its own store. That cannot be built:
    `FlowContext` is final, its constructor private, and `create` always makes new values. Say instead that several instances
    need sticky routing for the callback and that a restart ends started logins. Offer no export of a started login; ask the
    operator whether one is wanted.
    Done-when: no text of the client tells a reader to write a shared pending-login store.
    - Skills: pm-documents:ref-documentation, pm-dev-java:javadoc
    - Persona: documenter
13. **State that the code is not bound to the DPoP key** (`security-review.adoc` § SB-6). The client uses DPoP at the token
    endpoint and never sends `dpop_jkt` (RFC 9449 section 10). Say in CLIENT-11 and the threat model that it is not sent and why:
    PKCE, client authentication and `nonce` protect the code, and the parameter adds something only with a key per login, which
    the engine does not use. Ask the operator whether to implement it instead.
    Done-when: a search for `dpop_jkt` in `doc/client/` finds the statement.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
14. **`at_hash` uses the signature algorithm of the verified token.** CL-3 and TL-13, `code-review-client.adoc` § CL-3,
    `test-review-client.adoc` § TL-13. `IdTokenValidationBridge` reads `alg` from the first header segment with a regular
    expression and picks the digest from the end of the name. `EdDSA` gets SHA-256, so an Ed25519 login with a right `at_hash`
    fails. For an encrypted ID token the first segment names the key encryption, not the signature. Take the algorithm from the
    validated token. Ed25519 uses SHA-512. Ed448 needs SHAKE256 with 114 bytes: compute it, or refuse with a message that names
    the algorithm. Replace the test helper that copies the production rule with fixed pairs computed outside this code.
    Ask the operator: may `token-sheriff-validation` publish the verified algorithm (recommended: yes), and is an Ed448 `at_hash`
    refused by name (recommended) or computed, which may need a dependency?
    Done-when: fixed pairs for SHA-256, SHA-384, SHA-512 and Ed25519 pass, and an Ed25519 token with a SHA-256 `at_hash` is
    refused; an RS512 token inside RSA-OAEP with a right `at_hash` passes. The Ed25519 and the encrypted case fail at `04ecda64`.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: security-expert
15. **A refreshed ID token is checked against its `at_hash`.** CL-20, `code-review-client.adoc` § CL-20.
    `validateRefreshedIdToken` checks no `at_hash` and does not say so. `CLIENT-21` asks for it "where present". After deliverable
    14, check it on the refresh path when the claim is present, against the refreshed access token. `validateRefreshedIdToken` is
    overridable (`SessionRefreshDispositionTest` overrides it), so add the check as a step of `RefreshResultVerifier`, not as a
    preferred overload.
    Ask the operator: check it (recommended), or record the exception in `CLIENT-21` and in the Javadoc?
    Done-when: a refresh whose ID token carries a wrong `at_hash` is refused and one without the claim passes; at `04ecda64` the
    wrong one is accepted.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
    - Persona: implementer
16. **A blank refresh token does not replace a good one, and the binding rules have tests.** CL-8 and TL-1,
    `code-review-client.adoc` § CL-8, `test-review-client.adoc` § TL-1. `StoredToken.refreshed` keeps the old refresh token only
    when the new one is `null`, so `""` or blanks are stored through `applyRefresh`, and the session can no longer refresh. Treat
    blank as `null`, as `advanceFamily` already does. Add to `StoredTokenTest`: a bound session refuses a refresh without a
    subject; an unbound one takes the first subject; an unbound one stays unbound without one. Add a wired refresh whose token
    has no `sub`. Check the `T-REFRESH-IDENTITY` row of the threat model against the tests.
    Done-when: at `04ecda64` `applyRefresh` with a blank refresh token stores the blank value; after the change the stored
    refresh token is the earlier one. The three binding cases pass before and after the change, and each fails when its rule is
    removed.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
17. **Logout takes the grant lock, and the logout race test is certain.** CL-22 and TL-3, `code-review-client.adoc` § CL-22,
    `test-review-client.adoc` § TL-3. `revokeAndClear` removes the bundle and then the family without the lock that `store` takes,
    so a login in between keeps its bundle and loses its family. Take the lock; no HTTP call runs inside. Name the path in the
    `grantLocks` Javadoc. The test of `InMemoryTokenStore.update` against `remove` finds a broken `update` by chance only: let the
    update function start the `remove` in another thread and wait until it is blocked or done. Keep the loop.
    Done-when: a test in which `store` runs while `revokeAndClear` is between its two removals ends with bundle and family
    together; it fails at `04ecda64`. The race test fails on every run when `update` reads first and writes later.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: implementer
18. **A stalled token response is bounded for joined callers, and the Javadoc says so.** CL-2,
    `code-review-client.adoc` § CL-2. `BackChannelHttp.exchange` now has a deadline, so the block is gone. Left: no test at the
    lifecycle level, and the `refresh` Javadoc does not say that a joined caller waits as long as the leader. Add the test: the
    endpoint sends headers and stalls the body, a second caller joins, both end, and a later refresh of the session runs.
    Done-when: the test passes within the deadline and fails when the deadline is removed locally; the Javadoc states the wait.
    - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-dev-java-cui:cui-http-testing
    - Persona: module-tester
19. **The documents say who removes ended sessions.** CL-7, `code-review-client.adoc` § CL-7. `InMemoryTokenStore` has no bound
    and no expiry. An application that only calls `store` keeps every token until the process ends. State in the class Javadoc,
    in the Quarkus guide and in ADR-0034 that the caller must remove the entries of ended sessions, and correct the
    `MAX_TRACKED_FAMILIES` Javadoc that explains the limit with a store eviction the default store does not have.
    Ask the operator: document this (recommended), or give the default store a bound and a maximum age?
    Done-when: the four texts say the same thing and none speaks of an eviction or timeout of the default store.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter
20. **The `needsRefresh` Javadoc states what the code does.** CL-17, `code-review-client.adoc` § CL-17. It says `false` when the
    expiry is unknown. `RefreshScheduler.needsRefresh` returns `true` then. Correct the Javadoc and pin the case at the manager.
    Done-when: the Javadoc says `false` only when no token is held; a test of the manager with an unknown expiry expects `true`
    and passes, which holds at `04ecda64`.
    - Skills: pm-dev-java:javadoc, pm-dev-java:junit-core
    - Persona: documenter
21. **The userinfo document is read strictly where identity is concerned and loosely where it is not.** CL-12 and CL-14,
    `code-review-client.adoc` § CL-12, § CL-14. `UserInfoResponse.emailVerified` is a primitive `boolean`; `"true"` as a string or
    `null` refuses the whole answer. Read a boolean or the strings `true` and `false`, and treat anything else as absent.
    `UserInfoClient.parse` makes no duplicate-member check, so a repeated `sub` uses the last one. Refuse a repeated member with
    the reader `OAuthErrorReader` already has; move it to `internal` if it is shared (`flow` already depends on `token`).
    Ask the operator: fix the parsing only (recommended), or also publish an optional `email_verified` value, which is new API?
    Done-when: a document with `email_verified` as `"true"`, `"false"`, `null` or a number is read with its subject; a document
    that repeats a top-level member is refused.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety
    - Persona: implementer
22. **The userinfo call answers a DPoP nonce challenge, and its DPoP form is tested.** CL-13 and TL-2,
    `code-review-client.adoc` § CL-13, `test-review-client.adoc` § TL-2. `UserInfoClient.authorize` builds the proof with a `null`
    nonce, and every non-success status becomes a `TransportException`. Retry once when a `401` asks for a nonce and carries
    `DPoP-Nonce`, with a new proof. Add the test that the header starts with `DPoP ` and that `ath` equals a hash computed in the
    test. Correct the `CLIENT-11` row of `test-strategy.adoc`.
    Ask the operator: retry once (recommended), or state the limit in the Javadoc and in `CLIENT-21`?
    Done-when: an endpoint that asks once for a nonce is called twice and the call succeeds; it fails at `04ecda64`. An endpoint
    that keeps asking gets two requests, not more. A test fails when the DPoP scheme or the `ath` claim is removed.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
    - Persona: implementer
23. **An access token with a line break is refused with a fixed text.** CL-23 and CL-25, `code-review-client.adoc` § CL-23,
    § CL-25. `authorize` puts the token into the header unchecked, and the JDK's `IllegalArgumentException` shows the whole
    header value. Refuse it first, with an exception the method documents and a text without the token, using
    `HeaderValues.containsLineBreakOrNul`. Let `JsonResponseMediaType` use the same method and delete its own copy.
    Done-when: a token with CR, LF or NUL is refused with no part of it in message or cause and no request sent; one line-break
    check remains in the client module.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security
    - Persona: implementer
24. **The 401 test fails when the status check is gone.** TL-5, `test-review-client.adoc` § TL-5. The test answers `401` with no
    body, so the parser fails anyway. Answer `401` and `500` with a complete userinfo document and compare the status text.
    Done-when: both cases pass; with the status check removed locally, both fail.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
    - Persona: module-tester

25. **Refuse an empty challenge** (`code-review-client.adoc` § CF-12). `new StepUpChallenge(null, null)` is allowed, and
    `verify` and `verifyStoredSession` then check nothing and return. Refuse it on entry of every public `verify` form and of
    `verifyStoredSession` with `ClientProtocolException`. Do not refuse it in the record's constructor without care: the forms
    with a step-up start build a challenge without `max_age` internally, which is empty when `max_age=0` came alone, and pass it
    to the overridable two-argument `verify`. That path must keep working. Change CLIENT-34, the step-up specification and the
    test that pins the pass.
    Done-when: at `04ecda64` `verify` returns for an empty challenge; after the change each public form refuses it. A challenge
    with `max_age=0` alone and a step-up start is still verified (holds at `04ecda64`).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java:javadoc
    - Persona: implementer
26. **Read the step-up challenge strictly and assert outcomes** (`security-review.adoc` § SB-8,
    `test-review-client.adoc` § TF-11). `StepUpChallengeParser.parse` uses the lenient mode, so
    `acr_values="gold" Basic realm="x"` gives the `acr` `gold" Basic realm="x`, and a quoted value without its end is accepted.
    CLIENT-31 says a value followed by another scheme is refused. Use the strict mode, as the scope parser does. In
    `ParsedChallengeParserMethodsTest` assert the expected outcome in each row, not only that two methods agree.
    Done-when: at `04ecda64` both values give a challenge; after the change both give none, and every row of the test states its
    outcome.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: implementer
27. **Read challenges of the `DPoP` scheme** (`code-review-client.adoc` § CF-11). Only `Bearer` challenges are read, so
    `DPoP error="insufficient_user_authentication", acr_values="mfa"` gives nothing and the client sees a plain `401`. RFC 9470
    section 3 defines the error for other schemes too. Read `DPoP` challenges with the rules of `Bearer` in the step-up parser,
    the scope parser and the list parser; state at outline which challenge wins when both schemes are present. Change the test
    that pins the empty result, CLIENT-12, CLIENT-17 and CLIENT-31. The operator may instead decide to state the limit.
    Done-when: at `04ecda64` the example gives no challenge; after the change it gives `acr_values` `mfa`.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
    - Persona: implementer
28. **Complete the parser Javadoc** (`code-review-client.adoc` § CF-26). The list of refused inputs on `WwwAuthenticateParser`
    and in CLIENT-31 lacks two refusals that `BearerChallengeParams` applies: an `auth-param` after a scheme directly followed by
    a comma, and a scheme not followed by a space. `CallbackParameters.parse` also throws `IllegalArgumentException` for a
    malformed percent encoding; its `@throws` names only the repeated parameter. Add the cases.
    Done-when: a read shows the two refusals in the Javadoc and in CLIENT-31, and the encoding case in the `@throws`.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter

Done-when for part A (deliverables 1 to 5): the build of `token-sheriff-client` and of the modules that depend on it
passes; the integration tests pass where the change can reach them; Sonar open new-code findings are read at head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the PR.

Done-when for part B (deliverables 6 to 10): the build of `token-sheriff-client` and of the modules that depend on it
passes; the integration tests pass where the change can reach them; Sonar open new-code findings are read at head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the PR.

Done-when for part C (deliverables 11 to 13): the Maven build of `token-sheriff-client` passes with Javadoc generation,
the changed documents render and their cross-references resolve; new-code Sonar findings are read at the head (`unknown`
if unread, never `0`); every review comment is answered and resolved; the PR names every finding id.

Done-when for part D (deliverables 14 to 15): the build of `token-sheriff-client`, of `token-sheriff-validation` if
changed, and of the modules that depend on them passes; the integration tests pass where the change can reach them;
Sonar open new-code findings are read at head (`unknown` for a failed read, never `0`); every review comment is answered
and resolved; the finding ids are named in the PR.

Done-when for part E (deliverables 16 to 20): the build of `token-sheriff-client` and of the modules that depend on it
passes; the integration tests pass where the change can reach them; Sonar open new-code findings are read at head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the PR.

Done-when for part F (deliverables 21 to 24): the build of `token-sheriff-client` and of the modules that depend on it
passes; the integration tests pass where the change can reach them; Sonar open new-code findings are read at head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the PR.

Done-when for part G (deliverables 25 to 28): the Maven build of `token-sheriff-client` and of the modules that depend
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
- Part C: Documents and Javadoc only. A statement that turns out to need a code change is reported in the inbox message.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main`. Since `04ecda64` the client module changed only in `PrivateKeyJwtAuth` (the naming
  of EC keys) and two tests.
- Refuted, deliverables 11 to 13: tests do read these documents. `RequirementIdIntegrityTest` (lines 78 to 130) and
  `DocumentedPackagePatternTest` in `token-sheriff-validation` read every `.adoc` and `.java` file for requirement
  ids, links, list shorthand and package patterns. None asserts the wording, but run the tests of that module for part
  C; a build of the client alone does not.
- cui-http 3.4 is on `main` since #1088 (parent 2.3.1); the cui-http epic sent a notice of it. Deliverable 18 needs
  nothing from it: `HttpAdapter.withDeadline` bounds `HttpResult` futures only, the client sends through raw
  `sendAsync`, and `BackChannelHttp.exchange` has its own deadline (#1045). Whether to replace that deadline by the
  library's is the operator's choice and no part of this plan.
- Deliverable 5: cui-http 3.4 has `HttpHandler.sanitizeForMessage` (control, line separator and bidirectional
  characters become `?`, cut at 256). It does not cover every format character and does not touch the exceptions of
  the client's own exchange. ADR-0022 asks for one sanitiser, so `LogSanitizer` stays the one to use.
- Deliverable 14: `token-sheriff-validation` is Java 21 again (`pom.xml` line 25): a new accessor or digest code there
  uses no unnamed variable `_` and no newer API. The `at_hash` rule of production is copied in two test helpers,
  `IdTokenValidationBridgeTest` (`atHash`, line 270) and `AuthorizationCodeFlowTest` (`atHash`, line 552).
- Deliverable 21: `OAuthErrorReader` as a whole cannot move to `internal`: it returns exceptions of `flow` and imports
  `token.TokenErrorResponse`, which would close a cycle between the slices. Only the check for duplicate members can
  move.
- Deliverable 7: the class Javadoc of `RefreshClientAuthSpecIT` (lines 83 to 88) says that the audience is the token
  endpoint and changes with the deliverable. Whether Keycloak accepts the issuer is open until the integration test
  runs.
- A claim names the method of `ParClient` as `push`; it is `pushAuthorizationRequest`.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done. The note above that says the client module changed only in `PrivateKeyJwtAuth` and two tests is
  no longer true: #1095 reworked it.
- Part G (deliverables 25 to 28) came from PLAN-01. Deliverable 25: the five-argument `verify` hands the challenge emptied
  by `max_age=0` to the public four-argument form (`StepUpResultVerifier` line 278), the three-argument form uses the
  two-argument one (line 237), and `SessionStepUp` (line 297) uses that path. Refuse the empty challenge only where a
  caller hands it in; its Done-when is read that way.
- Deliverables 22 and 27 both read a `DPoP` challenge. The lexer is in `flow`, and `token` must not import `flow`
  (`ClientArchitectureTest`). Decide first whether the shared part moves to `internal` or `token` gets a narrow check of
  its own.
- Numbers taken: WARN 121 to 125 (next 126), CLIENT-40 and CLIENT-41 (next CLIENT-42).
- Deliverable 1: the retry now needs a 4xx answer with `use_dpop_nonce`; the test endpoint must answer that.
  `MixUpSpecIT` (line 227) and `ResourceIndicatorWireFormatTest` (line 257) override the four-argument `requestToken`.
- Deliverable 4: #1095 added refusals after a success (a token payload that nests too deep or is no JSON). The carrier of
  the refresh token should cover them.
- Deliverable 5: the parser's text is gone since #1095. Left is the raw transport text: `ParClient` 157, `RevocationClient`
  120, `DiscoveryResolver` 194, `UserInfoClient` 195, `TokenEndpointClient` 625 to 633.
- Deliverables 14 and 15: WARN 125 records the `at_hash` refusal (`IdTokenValidationBridge` line 189). Keep it on every new
  refusal, and check its wording for the refresh.
- Deliverables 16 to 20: revocation now compares the issuer of the provider document first (`RevocationClient` line 166);
  new tests need a matching one (`ClientFixtures.ISSUER`).
- Deliverable 21: `UserInfoClient.parse` already runs `JsonShapeScan.requireWellFormed`, which does not look for duplicate
  members. `JsonShapeScan` in `internal` is a possible home for that check.
- Lines moved: CLIENT-22 is at `requirements.adoc` 649, CLIENT-11 at 292, CLIENT-21 at 632; the sentence on protection at rest
  is at `retrieval-flow.adoc` 437.

## Claim Labels

- OBSERVED: the form is encoded once and the nonce retry sends the same `body` — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java` § `requestToken` (lines 273-292)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenEndpointClient.java:274 encodes once, 290-291 resends the same body with a fresh proof; the retry needs a 4xx with use_dpop_nonce
- OBSERVED: the refresh decorates once before the call — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java` § `redeem` (line 371)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshFlow.java:388 decorates once before requestToken at 395-398
- OBSERVED: client credentials does the same — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlow.java` (line 137)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientCredentialsFlow.java:144 decorates once; call at 149-151
- OBSERVED: the code flow does the same — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java` (line 461)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AuthorizationCodeFlow.java:524 decorates once; call at 536-538
- OBSERVED: the interrupt branch ignores the observed status — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java` § `send` (lines 583-595)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenEndpointClient.java:634-636 throws a plain TransportException on interrupt; only 624-633 reads observedStatus
- OBSERVED: `RedeemedResponseException` is classified as `rotationUnknown()` — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java` § `classify` (lines 481-482)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshFlow.java:500-501 maps RedeemedResponseException to rotationUnknown; classify at 492
- OBSERVED: raw `e.getMessage()` is used — read at, under `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/`,
  `flow/ParClient.java` (159-160), `lifecycle/RevocationClient.java` (118-119), `discovery/DiscoveryResolver.java` (189-190),
  `token/UserInfoClient.java` (196-197) and `flow/TokenEndpointClient.java` (584-592)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Raw getMessage: ParClient.java:157, RevocationClient.java:120, DiscoveryResolver.java:194, UserInfoClient.java:195, TokenEndpointClient.java:625-633
- HYPOTHESIS: a server refuses a repeated `jti` in practice; the report's probe saw it with a test server — confirm/refute at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests` § Keycloak client policy (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No jti or client-policy setting in the integration-tests Keycloak realms (client-engine-realm.json:105 is client-jwt); replay refusal needs a run.
- HYPOTHESIS: `ParClient` has no nonce retry, so it needs no change for CL-1 — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParClient.java` § `push` (verify-at-outline)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ParClient.pushAuthorizationRequest (100, 127) decorates at 139 and sends once; no DPoP or nonce handling
- HYPOTHESIS: the JDK puts the broken status line into the exception message — confirm/refute with the new test (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Depends on the JDK message for a broken status line; reading the client code cannot settle it, it needs the new test.
- Verify-first clause (part A): reproduce CL-1 with the `jti`-recording test server before choosing the shape of the fix.
- OBSERVED: the constructor checks the key type only — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/DpopProofGenerator.java` § constructor (lines 174-192)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofGenerator.java:174-192 checks JWK admission and alg against kty only; no RSA size or key-pair check there or in JwkPublicMembers.
- OBSERVED: the audience Javadoc names the token endpoint URL — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PrivateKeyJwtAuth.java` (lines 103, 139)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PrivateKeyJwtAuth.java:109 says aud is the token endpoint (or issuer) URL; comment at 146 says token endpoint URL (lines moved).
- OBSERVED: the integration test audiences the assertion at the token endpoint — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/RefreshClientAuthSpecIT.java`
  § `privateKeyJwtAuth` (line 251)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshClientAuthSpecIT.java:251 passes discoveredTokenEndpoint() as audience; class Javadoc 83-88 says the same.
- OBSERVED: the `mtls` Javadoc speaks of the resulting binding — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/SenderConstraint.java` § `mtls` (lines 69-79)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SenderConstraint.java:71 says the constraint only records the resulting binding (mtls at 77-79).
- OBSERVED: the header values are URL-encoded before Base64 — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/ClientSecretBasicAuth.java` § `decorate` (lines 56-61)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientSecretBasicAuth.java:57-59 URL-encodes id and secret, then Base64-encodes id:secret.
- HYPOTHESIS: RFC 10070 forbids every audience but the issuer identifier — confirm/refute at the published RFC (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the published RFC; the repository names no RFC 10070.
- HYPOTHESIS: Keycloak accepts the issuer as assertion audience — confirm/refute at `RefreshClientAuthSpecIT` (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a Keycloak run; the IT uses the token endpoint (line 251), only TokenSheriffBffProducer.java:555 passes the issuer.
- HYPOTHESIS: the assertion lifetime is 60 seconds (TL-9) — confirm/refute at `PrivateKeyJwtAuth` (verify-at-outline)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PrivateKeyJwtAuth.java:74 ASSERTION_LIFETIME_SECONDS = 60L, used for exp at line 151.
- Verify-first clause (part B): run the integration test with the issuer as audience before any document changes.
- OBSERVED: the store and grant texts state "protected at rest" — read at `doc/client/specification/token-handling.adoc` (line 79) and `retrieval-flow.adoc` (line 419)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-handling.adoc:79 and retrieval-flow.adoc:437 still say protected at rest
- OBSERVED: the requirements demand protection at rest — read at `doc/client/requirements.adoc` § `CLIENT-4` (lines 131-132) and § `CLIENT-22` (lines 582-590)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: requirements.adoc:131-132 (CLIENT-4); CLIENT-22 at 649, 655-656
- OBSERVED: the `TokenStore` Javadoc asks for thread safety and atomicity only — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenStore.java` (lines 21-38)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenStore.java:30-34 asks for thread safety and atomic remove; no word of encryption in the class Javadoc.
- OBSERVED: the store Javadoc asks several instances for a shared implementation — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/InMemoryPendingAuthorizationStore.java` (lines 83-84)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemoryPendingAuthorizationStore.java:83-84; retrieval-flow.adoc:398-399
- OBSERVED: a `FlowContext` comes only from its `create` methods — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/FlowContext.java` § `create` (lines 90-121)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: FlowContext.java:61 final, constructors private; withResources and boundTo only copy a context
- OBSERVED: no code or client document names `dpop_jkt` — read by search of `token-sheriff-client/src` and `doc/client/`
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: A search for dpop_jkt in the client module and doc/client finds nothing
- HYPOTHESIS: no test or script reads the text of these documents — confirm/refute with a content search for the file names (verify-at-outline)
  - verdict: contradicted | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 11, 12, 13). Read: RequirementIdIntegrityTest.java:78-130 and DocumentedPackagePatternTest (token-sheriff-validation) read every adoc and java file of the repository.
- Verify-first clause (part C): read each statement again at the start; if the code has since gained what it promises, drop that part.
- OBSERVED: the digest comes from the end of the `alg` name, SHA-256 by default, read from the first segment — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java` § `accessTokenHashDigest`
  (lines 195-221)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IdTokenValidationBridge.java:61, 201-216, 218
- OBSERVED: a decrypted token keeps the JWE as its raw token — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/NonValidatingJwtParser.java` (lines 418-422)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParser.java:418-422 returns the inner JWS parts with the original JWE as rawToken.
- OBSERVED: the refresh validation makes no `at_hash` check — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`
  § `validateRefreshedIdToken` (lines 239-242)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IdTokenValidationBridge.java:245-248 has no at_hash step
- HYPOTHESIS: the validated token does not expose the verified algorithm, so the validation module needs a new accessor —
  confirm/refute at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/` (verify-at-outline)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git grep for algorithm or alg in validation/domain/token finds only a Javadoc line in SignatureVerifiedToken.java:34; no accessor.
- HYPOTHESIS: the JDK has no SHAKE256 with 114 bytes of output — confirm/refute at the JDK in use (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Depends on the JDK in use; nothing in the repository settles whether 114 bytes of SHAKE256 output are available.
- Verify-first clause (part D): settle how the bridge learns the verified algorithm, for plain and for encrypted tokens, before any code.
- OBSERVED: only `null` keeps the old refresh token — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/StoredToken.java` § `refreshed` (line 210)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StoredToken.java:210 keeps the old refresh token only when newRefreshToken is null; the compact constructor (88-94) does not treat blank.
- OBSERVED: the subject rules exist — read at the same file § `refreshed`, `subjectsMatch` (lines 204-225)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StoredToken.java:204-208 refuses a mismatch on a bound session, 212 adopts the first subject, 221-225 subjectsMatch.
- OBSERVED: `revokeAndClear` takes no lock, `store` does — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java`
  § `revokeAndClear` (lines 1672-1679), § `store` (lines 409-424)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenLifecycleManager.java:1672-1679 revokeAndClear removes bundle and family without a lock; store (409-424) holds the grant lock.
- OBSERVED: the exchange has a deadline of two request timeouts — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java` § `exchange` (lines 582-611)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BackChannelHttp.java:186 DEADLINE_REQUEST_TIMEOUTS=2; exchange at 590-616
- OBSERVED: the default store is a plain concurrent map — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/InMemoryTokenStore.java`
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemoryTokenStore.java:39 is a ConcurrentHashMap; no bound and no expiry anywhere in the class.
- OBSERVED: the Javadoc contradicts the scheduler — read at the manager § `needsRefresh` (lines 469-477) and
  `lifecycle/RefreshScheduler.java` § `needsRefresh` (lines 69-79)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenLifecycleManager.java:472-473 says false for unknown expiry; RefreshScheduler.java:73-76 returns true.
- HYPOTHESIS: the lifecycle stall test can use short configured timeouts — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/ClientConfiguration.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfiguration.java:496-497, 598-601 only require a positive timeout
- HYPOTHESIS: a broken `update` passes the present race test on some runs (the report's probe) — confirm with the new test
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The race test (TokenStoreTest.java:234-275, 500 barrier rounds) exists; whether a broken update passes it needs a mutation run.
- Verify-first clause (part E): run the two mutants of TL-1 first and see that the present tests pass with them.
- OBSERVED: `email_verified` is a primitive `boolean` — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoResponse.java` § `emailVerified` (line 62)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: UserInfoResponse.java:62 declares public boolean emailVerified.
- OBSERVED: the proof gets a `null` nonce, the header is set unchecked, and `parse` has no duplicate check — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoClient.java` § `authorize`, `parse`
  (lines 239-280)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: UserInfoClient.java:241 sets the header unchecked, 244 null nonce; parse (253) finds no duplicate members
- OBSERVED: a second line-break check exists — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/JsonResponseMediaType.java` (line 77)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JsonResponseMediaType.java:77-79 has its own containsLineBreakOrNul beside HeaderValues.java:41-42.
- OBSERVED: the 401 case answers without a userinfo document — read at
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/UserInfoClientTest.java` (lines 117-126)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: UserInfoClientTest.java:116-126 with UserInfoDispatcher.java:123-124 answers 401 without a document
- HYPOTHESIS: a `"true"` string is refused and a repeated `sub` wins last (the report's probes) — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoClient.java` § `parse` (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a run; by reading: boolean emailVerified, no duplicate check in parse or requireWellFormed
- Verify-first clause (part F): write the string, `null` and repeated-member cases first and see them fail or pass as the report says.
- OBSERVED: the two basic verify methods check only the constraints that are present — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java` § `verify` (line 160) and § `verifyStoredSession` (line 296)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpResultVerifier.java:160-167 and 296-303
- OBSERVED: the forms with a step-up start call `verify` with `withoutMaxAge(challenge)` — read at the same file (lines 237, 278, 370)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpResultVerifier.java:237 and 278, defined at 370-372
- OBSERVED: the public record accepts two nulls — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java` § `StepUpChallenge` (lines 144-161)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpChallengeParser.java:145-161, no compact constructor
- OBSERVED: the step-up parser parses in lenient mode — read at the same file § `parse` (lines 80-87)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpChallengeParser.java:81-82 Mode.LENIENT
- OBSERVED: only the `Bearer` scheme is read — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java` § `BEARER_SCHEME` (lines 75, 128, 490)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerChallengeParams.java:75-76, 128, 290, 323
- OBSERVED: one test row with `max_age="abc"` asserts only that two methods agree — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ParsedChallengeParserMethodsTest.java` (lines 64-80)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ParsedChallengeParserMethodsTest.java:64-81
- OBSERVED: the Javadoc list and CLIENT-31 do not name the two refusals — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParser.java` (lines 38-51) and `doc/client/requirements.adoc` § `CLIENT-31`
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WwwAuthenticateParser.java:38-53; CLIENT-31 at requirements.adoc:940; refusals at BearerChallengeParams.java:155-158
- HYPOTHESIS: the session and BFF code never pass an empty challenge to the verifier — confirm/refute at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionStepUp.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionStepUp checks the challenge in begin and passes the stored one at 297; BffEndpoints.java:363 only into begin
- HYPOTHESIS: the strict mode refuses no header a supported provider or the validation module's builder sends — confirm/refute with `StepUpChallengeRoundTripTest` and the step-up integration tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the round-trip test and the step-up integration tests
- HYPOTHESIS: the lenient results of SB-8 occur as the report's probe says; the probe was not repeated — confirm/refute with the test written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 3d3ae043 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a test run; by reading, unquote in BearerChallengeParams.java keeps an unterminated quote
- Verify-first clause (part G): write the failing test of deliverables 25 to 27 first; if one already passes, drop that part and say so.

## Expected Surface

- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RedeemedResponseException.java` (carrier for CL-6)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RevocationClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoClient.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/` (shared mapping or nonce store)
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/` (discovery case)
- OBSERVED: `doc/client/specification/token-handling.adoc`
- HYPOTHESIS: `doc/LogMessages.adoc` (cause list of TokenSheriffClient-112)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/MixUpSpecIT.java` (overrides `requestToken`)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/DpopProofGenerator.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/SenderConstraint.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/PrivateKeyJwtAuth.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/dpop/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/auth/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshFlowScopeOverrideTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/RefreshClientAuthSpecIT.java`
- OBSERVED: `doc/client/references.adoc`
- OBSERVED: `doc/client/specification/retrieval-flow.adoc`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- HYPOTHESIS: `doc/client/best-practices.adoc` (only if its advice on storage must change)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenStore.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/InMemoryPendingAuthorizationStore.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshResultVerifier.java`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/` (verified algorithm)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/` (hands the algorithm on)
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/` (accessor tests)
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridgeTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshResultVerifierTest.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/StoredToken.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/InMemoryTokenStore.java`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc`
- OBSERVED: `doc/adr/0034-A_bounded_store_of_security_state_never_evicts_another_owners_live_entry.adoc`
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new test rows) [append]
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoResponse.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/JsonResponseMediaType.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/OAuthErrorReader.java` (shared reader moves)
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/UserInfoClientTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/UserInfoClientMalformedResponseTest.java`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/internal/` (reader tests)
- OBSERVED: `doc/client/specification/test-strategy.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/endpoint/ClientEngineNativeEndpoint.java` (deliverable 1: calls `requestToken` with four arguments, line 224)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/BearerChallengeParams.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackParameters.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParsedBearerChallenge.java` (its Javadoc says Bearer only)
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java` (Javadoc of deliverables 25 and 27)
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part F follows part A. The order of the deliverables keeps this.
- Overlaps with (part A): part F of this plan (`UserInfoClient`, `internal/`), PLAN-09 (part A) (test classes), PLAN-09
  (part C) (classes with labels), part D of this plan (`token-handling.adoc`)
- Adjacent to (part A): the plans of the client flow work (PLAN-01, PLAN-05, PLAN-09) that change `TokenEndpointClient`
  (CF-2, CF-5, CF-7), `AuthorizationCodeFlow`, `ParClient` and `DiscoveryResolver`; do not change their refusal rules
  here
- Overlaps with (part B): PLAN-09 (part A) (`DpopProofGeneratorTest`), PLAN-09 (part C) (`DpopProofGenerator`)
- Adjacent to (part B): part A of this plan (calls the client authentication again)
- Overlaps with (part C): the code parts of this topic area edit other sections of the same documents; PLAN-09 (part B)
  lands after this part. The client lifecycle work (PLAN-05, PLAN-09, PLAN-10) is expected to change `TokenStore` and
  `token-handling.adoc`.
- Adjacent to (part C): `doc/validation/` and `doc/commons/` (not changed). PLAN-22 of `client-framework-aspects` (SA-1)
  changes validation documents, not these.
- Overlaps with (part D): PLAN-09 (part A) (the two test classes), PLAN-09 (part C) (`IdTokenValidationBridge`), part A
  of this plan and part F of this plan (other passages of the two documents)
- Adjacent to (part D): the client flow work (PLAN-01, PLAN-05, PLAN-09) on the ID token checks of a login (CF-1, SB-4)
  in `IdTokenValidationBridge`; PLAN-22 of `client-framework-aspects` (SA-1) changes the `typ` check in
  `TokenHeaderValidator`: keep off that method
- Overlaps with (part E): PLAN-09 (part A) (lifecycle and token tests), PLAN-09 (part C) (`TokenLifecycleManager`,
  `StoredToken`)
- Adjacent to (part E): part A of this plan (the refresh disposition the manager applies)
- Order (part F): after part A of this plan.
- Overlaps with (part F): part A of this plan (`UserInfoClient`, `internal/`), PLAN-09 (part C) (`UserInfoClient`), part
  D of this plan (`requirements.adoc`, other sentences)
- Adjacent to (part F): the client flow work (PLAN-01, PLAN-05, PLAN-09) that changes `OAuthErrorReader` or the text of
  malformed responses (CF-5)
- Order (part G): deliverable 27 before or together with deliverable 22, because both read a `DPoP` challenge.
- Overlaps with (part G): PLAN-09 (parts C and D) (labels, attack sweeps and `StepUpResultVerifierStoredSessionTest`),
  after this plan; parts C, D and F of this plan edit other sections of `doc/client/requirements.adoc`.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-05-client-token-endpoint-and-store.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
