# PLAN-09: `token-sheriff-bff-quarkus` — CSRF, SecurityIdentity, application hooks, limits, token refresh (BFF-4 to BFF-7, BFF-10)

epic: client-framework-aspects
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). ADR-0033 Q1 accepted the extension. Wherever the
> ADR decides differently from this spec, the ADR wins.
>
> **Re-grounded on the merged PLAN-08 (`b58a0ba8`, 2026-12-23).** What the code there means for this plan:
> - The endpoints are Vert.x routes over `BffEndpoints`, free of any HTTP framework. No request calls `recordAccess` yet.
> - `BffEndpoints.logout` answers the clearing cookies even when it found no session. A request the BFF-4 check refuses
>   must answer none, or a foreign page could still drop the cookie.
> - The step-up start already refuses anything but `Sec-Fetch-Site: same-origin` (`BffRequest.isSameOrigin`).
> - `ReturnAddresses` holds the default return-address rule; it becomes the default of `ReturnAddressPolicy`.
> - Refresh: `SessionRefreshCoordinator` holds back-off state and unwritten claims, so there is one per provider
>   metadata, never one per request. It needs the extension's own client authentication (`ClientEngine.Flow`), because
>   the client extension's refuses `private_key_jwt`. It answers `NOT_REFRESHABLE` for sender-constrained tokens, so with
>   the DPoP opt-in no session is refreshed: document that.
> - The sweep exists (`BffRouteRegistrar`). Tokens of a redeemed code are not revoked when the login then fails: name it
>   in the threat model.

## Objective

Complete the extension's request-side behaviour.

- **BFF-4, CSRF.** It applies to unsafe methods on the browser-facing paths and cannot be turned off.
  `Origin` must match the trusted origins, or `Sec-Fetch-Site: same-origin` must be present. The
  anti-CSRF token is optional; it comes with the session view and is carried in a header. Logout is
  `POST` only, passes the same check and carries the token when enabled; a failing request leaves the
  session. Two exceptions (ADR-0033 Q8): the authorization callback, protected by `state` (CLIENT-5) and
  the browser-bound pending login (finding L3-1), and the back-channel receiver, protected by the signed
  logout token.
- **BFF-5, Security identity.** A filter resolves the session and sets the Quarkus `SecurityIdentity`:
  the principal, the groups as roles, and the identity values as attributes. It calls `recordAccess`
  ONLY for requests it lets through. A request without a session gets `401` with the login address in
  the body, or a redirect for a navigation. The BFF-9 session-info path is excluded: no `recordAccess`
  and never a redirect.
- **BFF-6, hooks the application supplies.**
  - `ReturnAddressPolicy`: by default same-origin paths that start with `/`, contain no `//` and no `\`,
    and are bounded in length.
  - `SessionAugmentor`: values added at login.
  - `StepUpRequirement`: maps a pending action to a step-up address.
  - `SessionViewContributor`: adds the application's domain members to the BFF-9 session-info view
    (PLAN-08), for example Audit Notary's rights, pseudonym and first-login flag. The optional anti-CSRF
    token is delivered through that view too (ADR-0033 Q8, Q11).
- **BFF-7, limits and answers.** The pending-login store's bounds (PLAN-03), `503` with `Retry-After`,
  `502`, and COMMONS-11 problem bodies.
- **BFF-10, token refresh** (operator, 2026-12-23). An admitted request refreshes its session's tokens when they are
  due, through the session module's coordinator (deliverable 6).

The CSRF logic follows API Sheriff's `bff/csrf/CsrfDefence` (the generic Origin / Sec-Fetch-Site half,
without its cookie-forwarding variant) and Audit Notary's `web/RequestGate` (the token). The identity
filter has no example in either consumer: neither uses `SecurityIdentity`.

## Deliverables

1. **BFF-4 CSRF check** for every unsafe method on browser-facing paths, logout included, with no
   configuration knob that disables it, and the two exceptions above.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security
   - Persona: security-expert
2. **BFF-5 `SecurityIdentity` augmentation.** An `HttpAuthenticationMechanism` / `IdentityProvider` pair
   or an equivalent chosen at outline. `recordAccess` is called only after the request is admitted, and never
   on a refused, challenged or redirected request. It answers `401` with the login address for an API
   call and a redirect for a navigation.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security
   - Persona: implementer
3. **BFF-6 hook SPIs** as CDI beans with the documented defaults. `SessionViewContributor` is the CDI
   adapter of SESSION-10's framework-neutral contributor SPI (PLAN-07). The allowlist cap, and the rule
   that a contributor can never widen it, are SESSION-10's and are not re-implemented here. An exception
   in a contributor answers `500` without leaking the session.
   Also the **BFF-7 answers**, with COMMONS-11 problem bodies.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests**, covering:
   - CSRF: a foreign `Origin`, a missing `Origin` with and without `Sec-Fetch-Site`, a missing or wrong
     token when one is enabled, both exceptions, the session-info path not renewing the session, and
     each safe method passing;
   - identity: roles from groups, attributes, `401` versus redirect, and no `recordAccess` on a refused
     request;
   - hooks: the default return-address policy's edge cases (`//`, `\`, an absolute URL, the length
     bound) and an overridden policy.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-quarkus, pm-dev-java-cui:cui-testing
   - Persona: module-tester
5. **The `doc/bff/` requirements, architecture and threat model** for BFF-1 to BFF-10, cross-linked to
   the client threat model. It takes over API Sheriff's threats BFF-20 and BFF-21 (ADR-0033 Q10), citing
   their API Sheriff ids, and covers login CSRF against the browser-bound pending login. Register the
   `BFF` prefix in `RequirementIdSources` (ids sequential from 1), and write the API Sheriff threat ids
   so the id sweep does not read them as `BFF-*` requirements. Plus test-mapping rows, the module's
   log-message range and the `doc/README.adoc` link.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. BFF-10 token refresh. The identity filter calls the session module's SessionRefreshCoordinator.refreshIfDue for an admitted request before it builds the SecurityIdentity, off the event loop, so that new groups take effect on that request. REFRESHED, NOT_DUE, BACKING_OFF and NOT_REFRESHABLE continue with the session as it now is; GONE is answered as a request without a session; HANDLE_RETIRED is answered the same way but never clears the session cookie. A refused refresh reaches the caller as an exception: the request continues while its session still resolves, and is answered as one without a session when the refusal ended it. The session-info path and refused or redirected requests never start a refresh. A provider that sends no expires_in makes every call due (RefreshScheduler.needsRefresh), so the extension bounds how often one session is refreshed. The sweep of expired sessions ships with PLAN-08; do not add a second one
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
7. Close the minor defects of the PLAN-08 landing (operator decision 2026-12-23). (a) A login or step-up callback whose code or client authentication the provider refuses answers the documented 400 and not 502; only a provider that cannot be reached or used answers 502. CredentialRejectedException and ClientAuthenticationFailedException extend TransportException, so BffEndpoints catches them as an unusable provider today; a refused client authentication is a configuration fault and is logged so that an operator sees it. (b) With SameSite=Strict a new login replaces the session the browser already holds, although the cross-site callback carries no session cookie; a foreign page must not be able to end a session through the login start. (c) The sweep timer is cancelled when the application stops, and a test fails when the registrar no longer schedules it. (d) The back-channel endpoint accepts a logout token up to its own body limit under Quarkus's default form limits, whose form-attribute limit is 2048 characters; confirm the refusal first in a booted application. (e) The start is refused when the client's scopes lack openid. (f) An application behind a reverse proxy that Quarkus is not configured to trust is told about it: a WARN when a login start carries a forwarding header that is not honoured, logged once and without the header's value, and an entry in the threat model; the header never becomes the source key
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer

**Done when:**

- `verify` is green across the reactor, run through the build skill.
- BFF-4 to BFF-7 and BFF-10 are covered by tests that fail at the PLAN-08 merge commit.
- A refused request provably does not move the idle deadline (a test).
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.
- Tests show for BFF-10: a due session is refreshed once and the request sees the new groups; each SessionRefreshOutcome and a refusal that keeps and one that ends the session get the answer above; HANDLE_RETIRED sends no clearing Set-Cookie; the session-info path and a refused request send no token request; with no expires_in, several requests in a row send one token request, not one each; no refresh runs on the event loop
- Each of (a) to (f) has a test that fails at the PLAN-08 merge commit b58a0ba8, except where that commit already behaves as asked, which the landing then names; the tests for (a) use the exceptions the token endpoint really throws, for login and for step-up; the test for (d) sends a token over 2048 characters to a booted application

## Standing Constraints

- CSRF can never be disabled by configuration.
- Domain authorization (mapping groups to rights), canonical addresses, the domain members of the
  session view and the first-login gate stay in the application (addendum §7; the view itself lives in
  the session module, ADR-0033 Q11). Provide hooks, not implementations.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: API Sheriff's CSRF check is `Origin` in the trusted set, else `Sec-Fetch-Site: same-origin`, with no disable knob; it has no anti-CSRF token — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/csrf/CsrfDefence.java` § lines 41-58 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: CsrfDefence Origin else Sec-Fetch-Site, no knob, no token
- OBSERVED: Audit Notary's CSRF check is an `X-CSRF-Token` compared with `MessageDigest.isEqual`, plus `Origin`, with no `Sec-Fetch-Site` — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/web/RequestGate.java` § `csrfValid` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: RequestGate.csrfValid X-CSRF-Token, no Sec-Fetch-Site
- OBSERVED: neither consumer sets a Quarkus `SecurityIdentity`; Audit Notary stores the session in the Vert.x `RoutingContext` — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/web/RequestGate.java` § `SESSION_KEY` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: no SecurityIdentity in either consumer
- OBSERVED: Audit Notary's generic return-address rule is: starts with `/`, no `//`, no `\`, at most 512 characters — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/security/ReturnAddresses.java` § validation method (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: ReturnAddresses.check rules
- Verify-first clause: re-ground against the merged ADR-0033 (questions 8 and 10) and the landed PLAN-08.
  - verdict: corroborated | checked_at: e8553529 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: ADR-0033 Q8 and Q10 and the merged PLAN-08 read; consequences in the header note

## Expected Surface

- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` — runtime module source and tests (verify-at-outline)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/` — deployment tests (verify-at-outline)
- HYPOTHESIS: `doc/bff/` — documentation set (verify-at-outline)
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/RequirementIdSources.java`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/README.adoc`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-08, PLAN-06
- Sequencing note: PLAN-14 is the documentation baseline and runs first.
- Overlaps with: PLAN-08 and PLAN-10 inside the extension; strictly sequential.
- Adjacent to: `token-sheriff-session/` (consumed, unchanged).

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-09-bff-csrf-identity-and-hooks.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
