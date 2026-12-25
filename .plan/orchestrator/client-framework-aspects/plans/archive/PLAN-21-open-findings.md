# PLAN-21: Close the open findings of the epic, after a security audit

epic: client-framework-aspects
workstream: WS-08

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-24 on the operator's word: one follow-up plan that collects all open issues.
>
> **Size.** Ten deliverables, the cap of the epic's standing rule (operator, 2026-11-24). It ships unsplit because the operator
> asked for one plan. If the outline finds it too large for one review, propose a split along the deliverable groups 1 to 3
> (audit, BFF), 4 to 7 (client, session, validation) and 8 to 10 (guards, documents, tooling) and ask the operator.
>
> **Grounding.** The majors and most other findings were read in the code at `58afe5cc` (2026-12-24); PLAN-10 (`d4856a4e`) changed no
> production Java, so they stand. Its own findings were read at `d4856a4e`. Not read again, and taken from the landing records: 3 (d) to (h),
> 5 (e) and (h), 7 (c), 8 (d) to (f), and the ADR-0033 points in 9 (a). Check every finding at the start; drop one that is gone and say so.
> The ids in brackets name the landing record under `landings/` that holds the evidence.
>
> The integration-test stack is one per machine: do not run this plan beside another one that starts the stack.

## Objective

Close every finding the landings of this epic left open in this repository, before a release carries the session module and the
BFF extension. A security audit of that code comes first, because browser-facing login code has shipped without one; its serious
findings are fixed here too. Then the known defects are fixed module by module, and the documents are made to say what the code does.

## Deliverables

1. **Security audit first.** Audit the merged code of `token-sheriff-session`, `token-sheriff-bff-quarkus` with its deployment
   module, and the client classes this epic added or changed (`lifecycle/`, `logout/`, `pending/`, step-up and PAR in `flow/`).
   PLAN-06, PLAN-08 and PLAN-09 were never audited; PLAN-07 was audited before five rounds of fixes. A fresh security-expert agent
   does it. Fix blockers and majors in this plan; list minors with `file:line` in the inbox message and fix those that sit in code
   this plan changes anyway.
   - Skills: plan-marshall:persona-security-expert, pm-dev-java:java-security
   - Persona: security-expert
2. **BFF: the challenge works for every kind of endpoint** (PLAN-09 L3-1 to L3-3).
   (a) MAJOR: a request without a session to an endpoint protected by `@Authenticated` or `@RolesAllowed` gets a `401` without a
   body, because the REST layer asks `BffAuthenticationMechanism.getChallenge` and not `sendChallenge`. It must get the same answer
   as a path protected by an HTTP permission: the problem body with the `login` member, or for a navigation the `302` with
   `Referrer-Policy` and `no-store`. Prove it for RESTEasy Classic and for Quarkus REST, which the first consumer uses.
   (b) With the extension on the class path, on or off, Quarkus's implicit Basic authentication stops working, because any other
   mechanism bean displaces it. Switched off, the extension must leave it alone.
   (c) An `authenticated` permission on `/*` also locks the extension's own paths: the login start redirects to itself. Exempt the
   flow endpoints, or refuse that configuration at boot with a message that names the fix.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-core
   - Persona: implementer
3. **BFF: the remaining minors** (PLAN-09 L3-4 to L3-12, L2-1 to L2-3; PLAN-08 L3-9, L3-15, L3-16).
   (a) Back-channel logout reads the body also when an application-wide body handler consumed it first. (b) Every answer that clears
   the session cookie carries `Cache-Control: no-store`. (c) A page of another site must not replace a live session by navigating to
   the login start while the provider has a single-sign-on session; where a `SameSite` setting makes that impossible to detect,
   the requirement and the threat model say so. (d) One slow token request must not hold up other sessions that share a lock.
   (e) A wrong client secret at the PAR endpoint is reported as refused client authentication at ERROR, not as a provider outage
   (needs deliverable 4 (c)). (f) A return-address policy that throws at the end of a step-up, or an augmentor that returns a null
   value, leaves no session without its cookie. (g) The forwarding-header warning also fires when forwarding is on but the proxy
   is not trusted. (h) A path of a switched-off extension feature is treated as the application's own. (i) With
   `quarkus.http.root-path` set, a login without a return address ends inside the application, not at `/`. (j) A token-store
   failure during a step-up is a server error, not `400`. (k) Tests: the long logout token is shown to be read, refresh with
   `private_key_jwt`, and an application bean replacing `ReturnAddressPolicy` and `StepUpRequirement` in a booted application.
   (l) With PAR, a login start that the pending-login store refuses sends no authenticated request to the provider.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
4. **Client: step-up and refused requests** (PLAN-02 L3-1, L2-1, L3-3; PLAN-11 L3-4; PLAN-09 L3-8; PLAN-18 L3-2).
   (a) MAJOR: `StepUpChallengeParser` drops a non-numeric or overflowing `max_age`, so a session of any age satisfies the
   challenge. An unreadable constraint must never count as no constraint; the same holds for a blank `acr_values` beside a valid
   `max_age`. (b) A test that runs the ID-token path and the stored-session path on the same inputs, so they cannot drift apart.
   (c) A refused PAR carries what the provider said: refused client authentication and `invalid_target` as their own types, not a
   plain `TransportException`. (d) `invalid_target` is a known error at the callback. (e) `StepUpHandler.initiatePushed` does not
   build a new HTTP client per call. (f) One malformed challenge of another scheme does not hide a valid Bearer challenge in the
   same header, without weakening the rule that a parameter is never read into the wrong challenge.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-http
   - Persona: implementer
5. **Client: refresh and logout** (PLAN-11 L3-1 to L3-3, L3-5, L3-6; PLAN-04 L3-1 to L3-5; the PLAN-07 grant residue; PLAN-09 answer g).
   (a) MAJOR: `TokenLifecycleManager` refreshes with the configured `resource` list, not the one the session was authorized with.
   Record the list with the session and use it. (b) A refresh can name the grant it expects, and a newer one is then left alone;
   storing a new grant hands back the one it replaces, so the caller can revoke it. The session module uses both, which closes the
   residual risks of `doc/session/threat-model.adoc` that rest on them: a step-up between the two reads, and the replaced grant
   nobody revokes. (c) A failed cleanup after a session was removed during its refresh is logged above DEBUG: a live refresh token
   can stay at the provider. (d) The logout warning can fire again after a later outage. (e) The three cases that keep the session
   are distinguishable in the log. (f) A caller that joins a refresh gets an exception of its own with the leader's as its cause,
   and a test pins the case of a leader `Error`. (g) A refresh with a `resource` list only does not need invented scopes, and the
   documentation says what a per-resource refresh does to the session's token, that a caller of `ParClient`
   pushes the resources itself, and that `SCOPE_REFUSED` also stands for `invalid_target`. (h) Decide whether a session stored again under a
   new id during a refresh keeps its token (`CLIENT-38` documents the opposite today); ask the operator if both are defensible.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
6. **Session module** (PLAN-05 L3-4 to L3-6; PLAN-06 L3-1, L3-2, L3-7; PLAN-07 L3-4, L3-5; PLAN-08 residue; PLAN-20 L2-1).
   (a) A login that completes while a back-channel logout for its `sid` arrives must not leave a live session. (b) `endAll` does not
   count a session as ended cleanly when clearing its tokens failed. (c) A request under a handle retired two re-issues ago is
   answered `HANDLE_RETIRED`, not `GONE`, within a stated bound. (d) A refused login at a full store does not scan every session
   under the store's lock each time. (e) `TokenSheriffSession-100` counts live bindings only. (f) The refreshed groups are not lost
   when three record writes in a row were superseded: a group removed at the provider must not stay. (g) The step-up store recovers
   after a forward clock jump. (h) The session-info view discloses no claims of an ID token whose `iss` or `sub` is not the session's.
   (i) `NonValidatingJwtParser` is internal to validation by its Javadoc: use a published way, or publish one. (j) The slice rule
   that cannot fail is replaced by one that can, or removed with the sentence in `doc/session/architecture.adoc` that cites it.
   (k) `SessionRefreshCoordinator` (865 lines) hands its claim parsing to a class of its own.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-maintenance, pm-dev-java:junit-core
   - Persona: implementer
7. **Keys, error text and the pending-login store** (PLAN-08 residue; PLAN-18 L3-1, L3-3, L3-4, L3-6; PLAN-19 L3-1, L2-10; PLAN-03 L3-1
   to L3-5). (a) `PrivateKeyJwtAuth` refuses at construction a key that does not fit the algorithm. (b) `PublishableJwk` refuses
   `use` and `alg` that contradict each other and an RSA key below the library's minimum, and the check that can never fire goes.
   (c) A corrupt public key is not reported as a key type the policy forbids. (d) `ErrorTextSanitizer.renderCauseChain` survives a
   throwable whose `getMessage` or `getCause` throws, and a hostile class name has a test. (e) The pending-login store does not
   scan all entries on each refused start, warns at a bounded rate, bounds the source key, and gives a slot back when storing
   fails. (f) Its contract says that `take` consumes the login before `state` is checked, or the caller can have `state` checked first.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
8. **Guards and missing tests** (PLAN-16 L3-1 to L3-5; PLAN-17; PLAN-11 L2-1; PLAN-02 L2-2, L2-3; PLAN-10 L2-5, L2-7).
   (a) The requirement-id guard sees `ID-25, and -26`, `;`, `to`, en-dash ranges and shorthand wrapped inside a comment, checks
   anchors of every linked document, and does not read a number in prose as an id. (b) The endpoint drift guard covers URL fields
   without an explicit JSON name or of another type. (c) A JWKS fetch that drops key ids has a test. (d) The "byte-identical by
   default" promise for `resource` is tested for code exchange and PAR. (e) An empty `groups` array and an authorization endpoint
   that already has a query have a case. (f) A coverage include that matches no class fails the build.
   (g) PLAN-10 residue: a test compares the integrator's guide with the tagged regions it quotes; the step-up test asserts that Keycloak
   asked for credentials; an integration test asks for `acr_values`, if the realm can be made to honour them.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
9. **Documents say what the code does.** (a) ADR-0033, by a dated follow-up: absent, `null` and same-site origins in the CSRF check;
   the limits and the host of the back-channel receiver; the cookie attributes; what counts as activity; how the anti-CSRF token is
   delivered; that a shared `TokenStore` alone gives no shared session; the log prefix per module instead of a number range; the
   wider reading of the single-consumer test (PLAN-01 L3-2 to L3-8, L2-2, L2-4, L2-5). Record what was built; ask the operator only where
   code and ADR contradict each other. (b) `doc/client/best-practices.adoc` covers the requirements from `CLIENT-26` on that ask
   something of an integrator; RFC 8707 joins the bibliography; text that leaves receivers, cookies and CSRF to "the BFF application"
   names the extension. (c) ADR-0022, `token-decryption.adoc`, and the commons README and architecture describe the wider set of
   escaped characters and all four forms. (d) The JWKS sentence on invented key ids in `doc/validation/threat-model.adoc` (PLAN-17 L3-2) is
   corrected; the client traceability matrix is in id order; the `JwkPublicMembers` Javadoc line is wrapped; the open wording points of
   the PLAN-16 and PLAN-17 records (second sentence of ADR-0017, `DiscoveryResolver` Javadoc, the test-mapping row) are settled. (e) The
   integrator's guide says that a sealed-cookie binding cannot see that a session ended.
   (f) Every document follows the changes of deliverables 2 to 7, `doc/bff/` and `doc/session/` included.
   (g) **The integrator's guide is safe to copy** (PLAN-10 L3-1 to L3-3, L2-1 to L2-4, L2-6). MAJOR: the step-up example, in the guide and in
   `BffApplicationResource`, takes its freshness threshold from the request, so a call without the parameter passes; the server sets it, and
   an integration test shows that a request cannot lower it. MAJOR: the minimal configuration, in guide and reference, holds the issuer
   entry with its audience decision and starts an application as printed; the table of start failures names both messages. MAJOR: the
   recipe without the extension covers token refresh, the headers `recordAccess` returns, the client's own pending-login store, back-channel
   logout and the session-info view. MAJOR: guide, components diagram and `doc/bff/threat-model.adoc` say that the logout address carries the
   ID token through the browser. Then: CORS and the step-up limit for a front end on another origin; affinity that is the load balancer's own,
   not a hash of the session cookie; all logout answers. (h) No document calls the extension unfinished: `doc/README.adoc`,
   `doc/client/threat-model.adoc`, `doc/session/architecture.adoc`, `doc/session/threat-model.adoc`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
10. **Test stack and run instructions.** (a) The start script refuses, with a message that names the owner, when another worktree's
   integration stack is running, and one run's `clean` does not remove another's containers. (b) The back-channel sink of the
   integration tests uses HTTPS, as `AGENTS.md` demands for all integration tests, or `AGENTS.md` names the exception on the
   operator's word (PLAN-02 L3-2). (c) `.claude/skills/land-spec/SKILL.md` says that the build's state is `job_status`, not `status`.
   - Skills: pm-dev-java:junit-integration, pm-dev-oci:oci-standards
   - Persona: integration-tester

**Done when:**

- The audit's report is in the inbox message with the files it read; no blocker or major of it is open.
- Each lettered item of deliverables 2 to 8 and 10 is fixed, or named in the inbox message as declined with the reason and, for a
  major, the operator's word.
- Each behaviour change has a test that was seen failing before the change; the inbox message lists any that was not.
- A booted application with a protected REST endpoint answers the `401` with the `login` member, on RESTEasy Classic and Quarkus REST.
- A step-up challenge with an unreadable `max_age` is not satisfied by an old session.
- The guide's step-up example refuses an old session whatever parameters the request carries.
- The integration tests pass in CI against the native container.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review, with the rules left
  open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Do the audit before the fixes, and audit the changed lines again before the merge if deliverables 2 to 7 changed security code.
- No new feature. New public API only where a deliverable asks for it, with a requirement id for the behaviour it adds; take the
  next free id from the document, not from this spec.
- Changed defaults or refusals that a consumer can notice are named in the pull request and in the inbox message, so the
  orchestrator can update the hand-off notes for API Sheriff and Audit Notary.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the mechanism's `getChallenge` returns a bare status, and RESTEasy Classic's exception mappers call it — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffAuthenticationMechanism.java` § `getChallenge` and in the class files of `quarkus-resteasy` 4.0.2.1 § `UnauthorizedExceptionMapper`
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: getChallenge returns ChallengeData(401) without a body; unchanged since 58afe5cc: PLAN-10 changed no production Java
- HYPOTHESIS: Quarkus REST behaves the same — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/` § a booted test with `quarkus-rest` (verify-at-outline)
  - verdict: unverifiable | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: no quarkus-rest artifact read; the run proves it with a booted test
- OBSERVED: a non-numeric `max_age` is ignored with a DEBUG line — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java` § `parseMaxAge`
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: StepUpChallengeParser:132 logs DEBUG and returns null; unchanged since 58afe5cc: PLAN-10 changed no production Java
- OBSERVED: the lifecycle refresh calls the two-argument `refresh`, which sends the configured resources — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java` § `doRefresh` and `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java` § `refresh`
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenLifecycleManager:985 and RefreshFlow:212; unchanged since 58afe5cc: PLAN-10 changed no production Java
- OBSERVED: the best-practices checklist names no requirement above `CLIENT-25` — read at `doc/client/best-practices.adoc` § whole file
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: no CLIENT-26 or higher in doc/client/best-practices.adoc; file untouched by d4856a4e
- HYPOTHESIS: a login in flight can bind a session after a back-channel logout for its `sid` — reported by PLAN-08's run, not reproduced; confirm/refute at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/internal/InMemorySessionStore.java` § `create` and `endAll` (verify-at-outline)
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: InMemorySessionStore.createLocked does not check for a logout already received; unchanged since 58afe5cc: PLAN-10 changed no production Java
- HYPOTHESIS: the replaced grant can be handed back without breaking a `TokenStore` a consumer wrote — confirm/refute at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/` § `TokenStore` (verify-at-outline)
  - verdict: contradicted | checked_at: 0ce73653 | by: client-framework-aspects/analyze | rescoped: yes | evidence: TokenStore.store now returns Optional<StoredToken> (TokenStore.java:49 at 0ce73653), so a consumer's TokenStore no longer compiles unchanged; the refresh path alone needed no SPI change. Absorbed by the run: the break is named in the landing and the hand-off notes

- OBSERVED: the guide's step-up example compares the session's `auth_time` with a request parameter that defaults to 0 — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/bff/BffApplicationResource.java` § `sensitive`
  - verdict: corroborated | checked_at: d4856a4e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: BffApplicationResource.sensitive: @QueryParam long defaults to 0, authTime >= confirmedAfter

## Expected Surface

- OBSERVED: `token-sheriff-client/`
- OBSERVED: `token-sheriff-session/`
- OBSERVED: `token-sheriff-validation/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`
- OBSERVED: `doc/`
- OBSERVED: `pom.xml`
- OBSERVED: `AGENTS.md`
- OBSERVED: `.claude/skills/land-spec/SKILL.md`

## Dependencies and Sequencing

- Depends on: PLAN-10
- Overlaps with: none; PLAN-10 has landed (`d4856a4e`) and no other plan is staged or running.
- Adjacent to: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/`, untouched unless a changed client signature reaches it.
- Not in this plan: the external citations of "Token Sheriff's ADR-0032" (other repositories), the ADR-0031 scope check on default
  methods (limit accepted by the operator), the native public client (parked), and the Java baseline.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-21-open-findings.md effort=high
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
