# PLAN-16: BFF extension: the seams a standalone BFF application still lacks, and documentation by usage

epic: quality-report-2026-12
workstream: WS-03

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Six deliverables: five seams, and the documentation from the start page on. They come from no finding of the report: the operator asked on 2027-01-02 whether a project such as
> Audit Notary can be a standalone BFF server with one Quarkus module on this extension, and then for a spec of the gaps; on the
> same day the operator added the documentation to this task.
>
> **Size.** One pull request, estimated at 65 files. Six deliverables in one plan are the operator's word. If it grows past the
> limit, deliverable 6 is the second one: it shares few files with the others.
>
> **Grounding.** Every OBSERVED claim was read at `46ed5913` (2027-01-02). Nothing was reproduced by a run. The needs of Audit Notary
> were read at its `origin/main`, `1444c1d8`.

## Objective

An application with `token-sheriff-bff-quarkus` gets login, session, CSRF check, step-up and logout from one dependency. Four things
it cannot do without working around the extension: read the claims of the ID token at login, show a person a page when a login fails,
find its own open connections when a session ends, and open a session in a test without an identity provider. This plan adds a
supported way for each, and lets a test move the time of the extension. Defaults stay as they are for an application that uses none
of it, except for the signature of `SessionAugmentor`.

A reader of the start page does not learn that such an application is possible: it presents a validation library. The documentation is
rewritten from that page on, by the four ways to use Token-Sheriff.

## Deliverables

1. **A `SessionAugmentor` receives the claims of the validated ID token.** Today it gets the `SessionRecord`: `iss`, `sub`, `sid`,
   `acr`, `amr`, `auth_time` and the groups. A name, an e-mail address or a claim of the organisation is lost to the application,
   although `ClientEngine.loginRecord` holds them at that moment. Audit Notary has to prefill its first-login form with the name from
   the token (its AUN-DIR-2).
   Change the one method to `augment(SessionRecord sessionRecord, Map<String, Object> idTokenClaims)`; no second method, no default
   method, no old signature (pre-1.0). The map holds the claims in their JSON types, as `TokenValidator.getRawClaims` hands them out,
   cannot be modified at any level, and never holds the token itself. `BffEngine.loginRecord` has to return the claims beside the
   record. The values stay those of the login: they are not computed again at a refresh, and the Javadoc says so. The Javadoc and the
   guide also say that the claims are personal data: the application keeps what it needs and logs none.
   Update BFF-6, the guide, the sample `BffTenantAugmentor` and the quoted region.
   Done-when: a test logs in with an ID token that carries `name`, an array and a nested object, and an augmentor sees each in its
   JSON type; a change of the map or of a nested value throws; an augmentor that throws still leaves no session (holds at `46ed5913`);
   no log record of a login holds a claim value; an integration test reads a value derived from a claim of Keycloak's ID token
   from the `SecurityIdentity`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
2. **The application may send a person to its own page when a login or a step-up fails.** Every refusal of the login start, the
   callback and the returns is `application/problem+json`, also for a browser navigation, so a person sees raw JSON. Add one optional
   hook, a CDI bean like the others, that is given the reason of the failure and answers the address of a page, or nothing.
   With an address, and only for a navigation, the answer is `303` to it. In every other case the answer is the problem document of
   today, with the same status and headers.
   - *Reasons.* A public enum with constants only, and nothing of the request or the provider. At least: the provider cannot be used
     (`502`), a store is full (`503`), the login or step-up is not known here (expired, taken, replaced, or no cookie), it was refused
     (by the provider or by a check), and the session of a step-up is gone or was changed meanwhile. Today `LOGIN_REFUSED` covers
     "not known" and "refused" together; the hook has to tell them apart, the problem document stays one.
   - *With the step-up on*, a callback that belongs to no pending login is taken as the return of a step-up and answered `401` or
     as a refused step-up. Audit Notary runs with the step-up on and needs this case as "not known" as well: a person whose login
     expired must reach the page there too.
   - *What counts as a navigation* is decided by one rule, the one of `BffAuthenticationMechanism.isNavigation` (`Sec-Fetch-Mode:
     navigate`, or without that header an `Accept` with `text/html`). Move it to where both callers use it; do not write it twice.
     `BffEndpoints` stays free of Vert.x types, so `BffRequest` carries the result.
   - *Cookies.* The `303` carries every `Set-Cookie` header the problem document would have carried, `Referrer-Policy: no-referrer`
     and `Cache-Control: no-store`.
   - *Failing hook.* A hook that throws or returns an address with a control character is logged at ERROR by the type of the failure
     only, and the problem document is sent. It never turns a refusal into a success.
   - *Not asked* for the refusal of a cross-site step-up start (`403`), a feature that is off (`404`), the logout, the back-channel
     logout and the session-info endpoint.
   - *Documents.* BFF-6, BFF-7, the guide with a sample from the integration-test application, `architecture.adoc`, the diagram
     `bff-hooks.svg`, and the threat model: the address is the application's and comes from no request, and the page must be public,
     because a protected one starts the login again and loops.
   Done-when: for each reason one test shows the `303` with its cookies for a navigation and the unchanged problem document for a
   request without the navigation mark; without a bean every existing test of the answers passes with no assertion changed (holds at
   `46ed5913`); the case with the step-up on has its own test; the cases under `SameSite=Strict`, where `login/return` completes the
   login, have one too; a hook that throws gives the problem document and one ERROR record; an integration test in the native image
   replays a callback as a navigation and lands on the page of the application.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc, pm-documents:ref-svg-diagrams
   - Persona: implementer
3. **The identity names its session.** The guide tells an application to close its server-sent-event streams in a
   `SessionEndedListener`. The event names the session by `sessionReference`, but the `SecurityIdentity` holds no such value, so the
   code that opens a stream cannot file it under the session. The security review of this epic notes the same gap. Add the reference
   as an attribute of the identity, a `Long` with a public constant in `BffIdentityProvider`. Its name belongs to the extension: a
   value of an augmentor under it is left out, as for the other names.
   The value is not secret, and it is unique within one process only; the Javadoc and the guide say both, and that it is no id for the
   browser, a log that outlives the process, or a second instance.
   Correct the guide where it describes the listener. The sample shows both halves: a stream is filed under the reference first and
   then the session is resolved again, because a session that ended in between was announced before there was anything to close. Say
   there as well that an open stream is no access: it does not move the idle deadline, so the session of a person who only watches a
   stream ends by its idle timeout.
   Done-when: a test compares the attribute of a request with the reference in the `SessionEndedEvent` of the same session, before and
   after a step-up re-issued the cookie; an augmentor's value under the name is left out; a request with a bearer token has no such
   attribute; the sample is a quoted region of the integration-test application, and an integration test opens a stream, logs out and
   sees the stream end.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
4. **A session can be opened without an identity provider, for tests.** `ServerSessionCookieBinding.bind` is public and the
   deployment tests use it. With a `SessionAugmentor` in the application it does not work: `SessionGate` refuses a session whose
   values this process does not hold, and only the package-private `LoginAugmentation` stores them. So the applications that need a
   test login most cannot write one.
   Offer one public bean with one operation: it takes the request's `Cookie` header, a `SessionRecord`, the claims for the augmentors
   (deliverable 1) and the tokens, and does what `BffEndpoints.completeLogin` does after the exchange: ask the augmentors, bind, keep
   the values. It answers the `Set-Cookie` headers, or that no session was opened. `completeLogin` uses the same code, so the two
   cannot drift apart.
   - It is an API and nothing else: no endpoint, no configuration key, no mode that accepts a login. The extension never calls it on
     behalf of a request. Code that can inject it can already call `bind`, so it gives no new power; the threat model says so and
     names the risk that stays: an application that puts it behind an endpoint of its production build has built a login without a
     password.
   - The guide gets a section on testing: a resource in the test sources or in a test application opens the session and hands on
     the cookie. It names what such a session lacks: without a refresh token it is never refreshed, without an ID token the `claims`
     member of the session-info view is empty and the logout answers `204`. It also says what an unreachable provider costs: every
     refresh decision asks for the provider's metadata, and the failure is logged at most once a minute.
   - Whether local users of a production application may use the same operation is **not** decided here. Document it for tests only.
   Done-when: a boot test with an augmentor and an unreachable provider opens a session with the bean and gets `200` with the
   augmentor's attribute from a protected resource, while the same with `bind` alone gets `401` (holds at `46ed5913`); a failing
   augmentor opens no session; a second call with the cookie of the first replaces that session; the logout and the CSRF check treat
   the session as any other; `BffEndpoints` has one code path for both.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
5. **A test can move the time of the extension.** `TokenSheriffBffProducer` passes the system clock at every place, so an application
   cannot test its behaviour at the idle or the absolute deadline without waiting. Take the time from one bean that an application may
   replace, `@Reserve` with `@Priority(0)` like the other defaults, and use it at every place in the producer: the session store, the
   cookie binding, the pending logins, the side table, the step-up with its verifier, the logout token validator and the discovery
   cache. Do not take a plain `java.time.Clock` bean: many applications have one for their own purposes, and it would silently drive
   the deadlines of the sessions. Use a qualifier or a type of the extension; choose the smaller and say why in the pull request.
   The time of the token validation and of the client extension is not moved by it; the guide says so, because a session that holds
   real tokens then sees two times. Say also that the bean is for tests and that the default is the system clock in UTC.
   Done-when: a boot test moves the bean past the idle deadline and the next request gets `401`, and past the absolute deadline
   likewise; a plain `Clock` bean of the application changes nothing; a search of `TokenSheriffBffProducer` for `systemUTC` and
   `InstantSource.system` finds the one default only, and a test fails when another place is added.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer

6. **The documentation starts from the four usages.** The operator, 2027-01-02: rewrite the documentation from the entry point on; the
   four usages must be described clearly, what and how; the start README links to the README of the module for each, a plain module or
   a Quarkus module, with the more precise description there and a diagram where it helps.
   Today `README.md` answers "What is it?" with "A comprehensive library for validating JWT tokens". Session and BFF appear only as rows
   of the module table far below, the quick start ends at the client engine, and the two smaller Quarkus extensions link to the README
   of their parent, which describes the validation. The BFF extension has no README.

   | Usage | What for | Plain Java | Quarkus |
   |---|---|---|---|
   | Validate tokens | an API that accepts bearer tokens | `token-sheriff-validation` | `token-sheriff-validation-quarkus` |
   | Acquire tokens | a server that calls others, or runs the login flow itself | `token-sheriff-client` | `token-sheriff-client-quarkus` |
   | Keep sessions | a BFF or gateway on a framework of its own | `token-sheriff-session` | none of its own; comes with the BFF extension |
   | Be the backend of a front end | a browser application whose tokens stay on the server | none; build on the session module | `token-sheriff-bff-quarkus` |

   - *`README.md`.* Opens with what Token-Sheriff is as a whole, then the four usages: for each one what it is for, when to take it and when
     not, the one dependency to add, the smallest working example or the first step, and the link to its module. A reader who knows only
     the own problem finds the usage without knowing a module name. One diagram shows the four and how they build on each other. Say what
     works together, above all a BFF that also accepts bearer tokens. The badges, the motivation and the performance links stay, below the
     usages; the motivation is marked as the one of the validation. Long samples move to the module they belong to.
   - *The six module READMEs* follow one order: what it is, when to take it and what to take instead, the dependency with its version or
     the BOM, the first working example, what it does, what stays with the application, where to read on. The plain and the Quarkus module
     of one usage link to each other. Each has a diagram where one says more than the text; use the existing ones first
     (`validation-pipeline.svg`, `client-auth-code-pkce.svg`, the four of the BFF).
   - *`token-sheriff-bff-quarkus/README.adoc` is new*, on the operator's word above. It is short: it explains and links to the integrator's
     guide for the steps, and repeats no configuration table. It names the seams of deliverables 1 to 5.
   - *`token-sheriff-quarkus-parent/README.adoc`* becomes the overview of the three extensions: which one for what, how they depend on each
     other, build and tests. Its description of the validation extension moves to the README of that extension and is not kept twice.
   - *The hubs* `doc/README.adoc` and `token-sheriff-quarkus-parent/doc/README.adoc` use the same four names in the same order and link to
     the module READMEs. The `guide` links of the validation and the BFF extension in `quarkus-extension.yaml` name their own README.
   - *Rules.* One fact has one home and the others link to it. What the text says about behaviour is read in the code, not copied from the
     old text. Every example is taken from tested code or is covered by a test. Say what is not released yet. The normative documents
     (requirements, specifications, architecture, threat models, ADRs) are not rewritten here.
   Write this deliverable last, so that it describes the state after 1 to 5, as commits of its own.
   Done-when: `README.md` names the four usages before any badge block of the benchmarks, each with its dependency and a link to a README
   that exists; each of the six module READMEs has the parts above; every relative link, `xref` and anchor in the changed files resolves,
   also those from unchanged files into moved sections, shown by a check whose output is in the pull request; the examples of
   `README.md` compile or start in a test or are quoted from tested code; `ConfigurationExamplesTest`, `DocumentedPackagePatternTest` and
   `QuotedRegionTest` pass; each new diagram is readable in the light and the dark theme; a reviewer without knowledge of the project, an
   agent with a fresh context given `README.md` only, names the right module for each of five described applications.
   - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc, pm-documents:ref-svg-diagrams
   - Persona: documenter

Done-when for the plan: every deliverable above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the integration tests pass; the pull request changes at most 100 files; the
Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered
and resolved.

## Standing Constraints

- New public API is the purpose of this plan, and it stays small: one changed method, one hook with its reasons, one attribute, one
  bean with one operation, one replaceable source of time. Anything more needs the operator's word.
- No public API of `token-sheriff-session` or `token-sheriff-client` changes: API Sheriff adopts the session module of 0.9.11 and
  plans against it as it is. If a deliverable cannot be met without such a change, stop and ask.
- Every check keeps failing closed. No configuration key opens a session, skips the identity provider or moves the time.
- The hooks, the endpoints and the gate hold no Vert.x or Quarkus type; `BffArchitectureTest` and `architecture.adoc`, Boundaries
  enforced, hold that.
- A bean an application may replace is `@Reserve` with `@Priority(0)`; no `io.quarkus.arc.DefaultBean`.
- Free numbers at `46ed5913`: BFF-13, BFF WARN 114, BFF ERROR 203. PLAN-10 adds records to the same catalogue; whichever lands second
  takes the next ones. Extend BFF-5, BFF-6 and BFF-7 before adding a requirement; a new one is likely for deliverables 4 and 5 only.
- Extend the existing documents. The one new document is the README of the BFF extension (deliverable 6). Each quoted region of the guide has its source in the integration-test application
  (`QuotedRegionTest`).
- A new bean has to survive the removal of unused beans when only the application or a test injects it, and work in the native image.
- `BffEndpointsHooksTest` and `BffEndpointsCallbackTest` are above 400 lines: put new tests into classes of their own, by topic.
- No new dependency without the operator's word. A test of server-sent events needs none.
- A security-expert review of the changed lines runs before the merge, with deliverables 2 and 4 named to it.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, so the orchestrator can write the hand-off
  notes for Audit Notary and API Sheriff. The changed signature of `SessionAugmentor` comes first.
- Pre-1.0: no deprecation; change or remove.
- The repository is public. Write nothing about an open question of this epic that is marked as the operator's.
- Size: at most 100 changed files. When the next deliverable would pass the limit, stop at a deliverable boundary and name what
  is left out in the pull request and in the inbox message.
- Start the integration-test command with `maven run --env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel
  --timeout 1800`, as a background command. One integration stack per machine (`AGENTS.md`).
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: an augmentor gets the session record only — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/SessionAugmentor.java` § `augment`
- OBSERVED: the claims of the ID token are at hand when the record is made, and are dropped — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ClientEngine.java` § `loginRecord` (line 162)
- HYPOTHESIS: the map of `TokenValidator.getRawClaims` can be changed by its receiver, at the top or in a nested value — confirm/refute at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/TokenValidator.java` § `getRawClaims` (verify-at-outline)
- OBSERVED: every failure of a login or step-up is answered by a constant of `BffProblem`, without a look at the kind of request — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java` § `login`, `callback`, `completeLogin`, `completeStepUp`
- OBSERVED: with the step-up on, a callback with a `state` and no matching pending-login cookie goes to the step-up — read at `BffEndpoints.java` § `callback` (line 260)
- OBSERVED: the rule for a navigation exists once, in the mechanism, and `BffRequest` does not carry it — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffAuthenticationMechanism.java` § `isNavigation` (line 203)
- HYPOTHESIS: a browser marks the request that the page under `SameSite=Strict` causes with `Sec-Fetch-Mode: navigate` — confirm/refute with a browser run in the integration tests at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/bff/` (verify-at-outline)
- OBSERVED: the identity holds six session attributes and no reference — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffIdentityProvider.java` § `SESSION_ATTRIBUTES`, `identityOf`
- OBSERVED: the event of an ended session names it by `sessionReference` — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionEndedEvent.java` (line 41)
- OBSERVED: the record of the architecture says that a re-issue keeps the reference — read at `doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc` § Follow-up (2026-12-24)
- OBSERVED: a session without stored values is refused when the application has an augmentor — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/SessionGate.java` § `admitted`
- OBSERVED: a deployment test opens its session with `bind` and a made-up access token — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/bff/quarkus/deployment/BffHookReplacementBootTest.java` § `shouldRedirectByApplicationPolicy`
- OBSERVED: metadata that cannot be resolved leaves the session as not refreshable and the request goes on — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/SessionRefresher.java` § `refreshIfDue`
- OBSERVED: the producer names the system clock at nine places — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/TokenSheriffBffProducer.java` (lines 207, 223, 237, 285, 490, 491, 500, 544, 546)
- OBSERVED: beside the producer only default constructors of the session module name the system clock, and nothing calls `Instant.now` or `currentTimeMillis` — searched at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/` and `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/`
- OBSERVED: the start page describes the validation only, and its module table links the validation and the client extension to the README of their parent — read at `README.md` § What is it?, § Modules
- OBSERVED: the BFF extension has no README; the other five modules of the table in deliverable 6 have one — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`
- OBSERVED: the README of the Quarkus parent describes the validation extension under § Core Concepts and § Usage Examples — read at `token-sheriff-quarkus-parent/README.adoc`
- OBSERVED: links from other files name sections of the README of the Quarkus parent (`_maven_coordinates`, `bearer-auth-declarative-security`), and `README.md` names `java-level` of the validation README — found by a search for `README.adoc#`
- OBSERVED: the configuration examples in the README of the validation extension are resolved by a test, those of the parent README are not — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/config/ConfigurationExamplesTest.java` § `DOCUMENTS`
- HYPOTHESIS: a BFF application accepts bearer tokens on other routes in the same build without further code — confirm/refute at `doc/bff/integrator-guide.adoc` § Protect a route and read the identity and its tests (verify-at-outline)
- OBSERVED: no staged or archived plan of this repository builds one of the five — read in the ledger on 2027-01-02: PLAN-10 was read in full; the other specs and the three archived epics were searched by keyword
- Verify-first clause: if PLAN-10 or any other change of the BFF extension landed since `46ed5913`, read the cited places again before
  the outline. Write the failing test of a deliverable first.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/SessionAugmentor.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/LoginAugmentation.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/LoginRecords.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEngine.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ClientEngine.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRequest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRoutes.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffAuthenticationMechanism.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffIdentityProvider.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/TokenSheriffBffProducer.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffLogMessages.java` (the ERROR record of a failing hook) [append]
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/` (new types: the hook, its reasons, the bean that opens a session, the source of time)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/bff/quarkus/deployment/TokenSheriffBffProcessor.java` (beans that must not be removed)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/bff/quarkus/deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/bff/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/bff/`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties` (the public page of a failed login)
- OBSERVED: `doc/bff/requirements.adoc`
- OBSERVED: `doc/bff/integrator-guide.adoc`
- OBSERVED: `doc/bff/architecture.adoc`
- OBSERVED: `doc/bff/threat-model.adoc`
- OBSERVED: `doc/resources/diagrams/bff-hooks.svg`
- HYPOTHESIS: `doc/LogMessages.adoc` (the new record) [append]
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new test classes) [append]
- OBSERVED: `README.md`
- OBSERVED: `doc/README.adoc`
- OBSERVED: `token-sheriff-validation/README.adoc`
- OBSERVED: `token-sheriff-client/README.adoc`
- OBSERVED: `token-sheriff-session/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/README.adoc`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/README.adoc` (new)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-extension.yaml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/resources/META-INF/quarkus-extension.yaml`
- HYPOTHESIS: `doc/resources/diagrams/` (a new diagram of the four usages, others where a module README needs one)

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-10, in most files of this surface. Never beside it. PLAN-10 builds none of the five, and its constraints bar new
  public API. Whichever lands second reads its cited places again. The points that meet: PLAN-10 deliverables 5 and 9 (guide: the
  session-info view and the listener sample), 1 and 33 (fixture, producer tests and a movable clock in tests), 10 to 12 (return
  addresses, headers and status table, `LoginRecords`), 24 (`completeStepUp`), 34 to 36 (routes, identity of a request with two
  credentials).
- Order: proposed before PLAN-10, which is held, and before the release 0.9.11, so that the changed `SessionAugmentor` is never
  released in its old form. The operator decides, and decides the emission, because this plan changes main code of the BFF extension.
- Overlaps with: PLAN-14, in the README of the validation extension. It runs; deliverable 6 starts from its landed text.
- Overlaps with: PLAN-03, in `README.md` (link to the security policy), the READMEs of the client and the Quarkus parent (dead links). The
  module diagram `module-architecture.svg` stays with PLAN-03, deliverable 24: link it, do not change it. PLAN-10, deliverable 9, adds the
  BOM and a login sample to the client README: if it has not landed, deliverable 6 does both and says so in the inbox message.
- Overlaps with: PLAN-03 and PLAN-10, which own the text "empty skeleton" in the POM files and the package documentation of the client
  extension: leave it.
- Adjacent to: PLAN-13 (client and client extension); both append to `doc/LogMessages.adoc` and `doc/developer/test-impl-mapping.adoc`.
- Adjacent to: `token-sheriff-session/` and `token-sheriff-client/`, used and not changed.
- Not in scope: sessions for local users of a production application, form login beside the extension, a session store shared by
  several instances, serving a front end.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-16-bff-standalone-application-seams.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
