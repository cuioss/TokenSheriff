# Token Sheriff 0.9.11 for API Sheriff

> **Draft, not sent.** To: API Sheriff's epic `api-sheriff-tokensheriff-dedup` (its inbox). Send it when 0.9.11 is on Maven Central, and check
> the release number first. Written on 2026-12-27 from `epic.md`, "Consumer hand-off notes", which keeps the details and the sources.
> API Sheriff was read at `2e8d453c` (Token Sheriff 0.9.10, Java 25).

Your parked plans can start: PLAN-03, then PLAN-04 and PLAN-05. What they meet is below, by plan. The configuration surface is the last part;
read it before the version bump.

## PLAN-03: the version bump

What can stop the build or the start with 0.9.11, without a new setting:

- **`TokenStore.store` returns the bundle it replaced** (`Optional<StoredToken>`). An own `TokenStore` does not compile unchanged.
  `AuthenticationResult` (4th component) and `StoredToken` (7th) carry `resources`.
- **An unfit signing key is refused at construction** (`PrivateKeyJwtAuth`): a key that does not fit the algorithm, RSA below 2048 bits, an RSASSA-PSS key
  restricted to other parameters. `PublishableJwk` refuses `use=enc` with a signature `alg` and RSA below 2048 bits.
- **`IssuerConfig` refuses values that can never work** (`IllegalArgumentException` naming issuer and setting): see the table below.
- An ID token whose `iss`, `aud` or `azp` does not match the client is refused through the two-argument constructor of `IdTokenValidationBridge` only. The
  one-argument constructor checks no client. Use the first.
- One exchange with the provider ends after twice the read timeout. A refused PAR has exception types of its own.
- `StepUpHandler.initiatePushed` takes a `ParClient`.
- **`cui-http` 3.4 comes with it** (parent 2.3.1; its `doc/upgrade-notes.adoc` has all changes). The client now refuses a provider endpoint with a `;` in its URL path, which 3.3 admitted.
  Your own `cui-http` pipelines on `defaults()` or `strict()` refuse such paths too, unless `withPathParameters(true)` is set.

## PLAN-04: challenge, key material, sanitiser

- **Challenge lexer → `WwwAuthenticateParser`** and the `parseChallenge` entry points. The library refuses the whole field value when one challenge in it is
  malformed: a Bearer challenge after a malformed one is lost. Decide whether the gateway accepts that. An unreadable `max_age` or a blank
  `acr_values` is refused.
- **`sessionSatisfiesChallenge` → `StepUpChallengeParser`** and the step-up PAR sequence → the handler (PLAN-02 there). This unblocks what your PR #663 held back.
- **PEM → `PemKeyPairLoader.loadContent(byte[], KeyPairPolicy)`.** Your spec names it `load`; it is `loadContent`. The reason is typed
  (`PemKeyPairRefusedException.Reason`). The P-256 check is `JwkPublicMembers.requireP256Curve`, a published key is `PublishableJwk`.
- **`renderForMessage` → `ErrorTextSanitizer.escapePreservingUnicode` and `renderCauseChain`.** Three differences: every `Cf` character is escaped, joiners in Persian,
  Indic and emoji text included; the backslash becomes `\u005C`; the cause chain is one line joined by ` <- `.

## PLAN-05: the session layer

- **Session core → `token-sheriff-session`.** `end(handle)` reports a failed token clear with an `IllegalStateException` after the session is gone. `persist` and
  `reissue` are compare-and-set; `reissue` takes three arguments and answers `Optional<Reissued>`. A replacement with another `iss` or `sub` is refused.
- **Refresh → `SessionRefreshCoordinator` and the table of CLIENT-38.** It keeps the session and revokes nothing when a redemption did not burn the
  presented token; your ADR-0046 ends it and revokes.
- **Logout → CLIENT-39.** ADR-0033 revokes the refresh token and then the access token; your ADR-0080 the refresh token only. The WARN latch is one per step instance.
- **Pending logins → `PendingAuthorizationStore` (CLIENT-37).** You supply the source key (IPv6 as its /64) and the secret binding value in a cookie
  (`SameSite=None; Secure` for `form_post`).
- **`UserInfoEndpoint`, `ClaimAllowlistFilter` → SESSION-10.** `oidc.user_info.*` maps onto its configuration.
- **The sealed cookie stays yours,** behind the binding seam (ADR-0033, question 6). Such a binding cannot see that a session ended, so a logout does not win over
  a request in flight. Say so in the operator guide.
- **To verify in your code (not checked by us):** the step-up re-drive replaces the session without a subject check, and the widening path compares the subject with
  `String.equals` (`CallbackEndpoint`). CLIENT-34 has the constant-time comparison.
- A session authorized with resources per call is refreshed for the resources it was authorized for.

`LogoutTokenValidator` and `LogoutTokenReplayGuard` need no new release: 0.9.10 has them (your PLAN-01).

## The configuration surface

Your own BFF does not use the Quarkus extension, so it gets none of its checks. **The rule to rebuild:** a route that accepts bearer tokens of the issuer that also logs
users in must be able to tell an access token from an ID token. Otherwise the ID token of a login opens the route.

- A route that validates access tokens only needs no new setting: `expected-audience` with the identifier of the API, and **without the client id**.
- Where one issuer serves both, offer these settings per issuer:

| Property | Builder | Default | Effect |
|---|---|---|---|
| `expected-access-token-audience` | `expectedAccessTokenAudience` | empty: `expected-audience` applies | the audience of access tokens: your API |
| `expected-id-token-audience` | `expectedIdTokenAudience` | empty: `expected-audience` applies | the audience of ID tokens: the client id |
| `shared-token-audience-allowed` | `sharedTokenAudienceAllowed` | `false` | `true` accepts one value for both kinds; logged at every build |
| `access-token-required-claims` | `accessTokenRequiredClaims` | empty | claims an access token must carry; `scope` fits Keycloak |
| `expected-token-type` | `expectedTokenType` | not set | access tokens only; `at+jwt` where the provider types them so |

- Secure default for the gateway: refuse a start in which the client id is an audience of bearer tokens, or in which nothing separates the two kinds and a route requires
  no scope, unless the shared switch is set; log it when it is. `LoginIssuerAudience`, `LoginIssuerAudienceDefault` and `BearerTokenKindSeparation` in
  `token-sheriff-bff-quarkus` show the rule.
- `iss`, `sub`, `aud`, `exp`, `iat` as required claims and `JWT` as type separate nothing: ID tokens carry them too.

**Refused when an issuer is built.** Pass the message on, or check the value first:

| Setting | Refused |
|---|---|
| `expected-token-type` | `logout+jwt`, `dpop+jwt`, `secevent+jwt`, `token-introspection+jwt`; a media type parameter; whitespace or an unprinted character within the value |
| audience lists, `expected-client-id`, required claims | a `null` element (also of a disabled issuer); a blank value in the lists that are new |
| the two audience lists | a value in both without the switch; a list for one kind while the other has no audience at all |

**Tokens refused now, whatever is configured** (`TOKEN_TYPE_MISMATCH`, `TokenSheriff-143`):

- typed `logout+jwt`, `dpop+jwt`, `secevent+jwt` or `token-introspection+jwt`, or carrying the back-channel logout event, by `createAccessToken` and `createIdToken`;
- typed `at+jwt`, by `createIdToken`. Read logout tokens through `LogoutTokenValidator`, not `createIdToken`.

New event type for metrics and responses: `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING` (category `SEMANTIC_ISSUES`).

**References** for your documents: ADR-0035 and VALIDATION-8.6, 8.8 and 8.9 link RFC 8725, RFC 9068, RFC 9700, OpenID Connect Core and OWASP ASVS 5.0. BFF-12 has the rule of the extension.
