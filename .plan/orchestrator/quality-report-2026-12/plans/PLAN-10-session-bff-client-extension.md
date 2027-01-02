# PLAN-10: Session module, BFF extension and client extension for Quarkus

epic: quality-report-2026-12
workstream: WS-03

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 38 deliverables in 12 parts, one part per topic. Each part names the findings of the
> quality report of December 2026 that it closes and those it leaves out.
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

`token-sheriff-session`, the BFF extension and the client extension for Quarkus have test gaps, settings that fail open,
unbounded stores, unclear ownership of dropped grants and gaps in the integrator guide. This plan closes the findings of
these three modules, and the BFF side of three findings whose other half belongs to the client and to the validation
extension.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 4: BFF tests that fail when the producer drops a setting (TS-2).** The BFF producer can
  drop `SameSite=Strict` and other settings without a failing test, and the non-default protections never run against an
  identity provider. This part tests the producer's beans, adds a second integration-test profile and repairs weak
  assertions. It changes no behaviour of production code. Scope: This part closes TS-2, TS-8, TS-9, TS-11 and TS-12 of
  the quality report of December 2026 for the BFF extension, and the BFF copies of TS-13. The session-module items are
  in `part J of this plan`, the client-extension item of TS-12 in `part F of this plan`. TS-7 is in `part K of this
  plan`. Note: All findings are in `test-review-session-quarkus.adoc` under their ids.
- **Part B, deliverables 5 to 9: Close the gaps of the integrator's guide and the client documents.** An integrator who
  follows the guide does not learn that the session view can be empty, that some sessions are never refreshed, that the
  root path changes every address, or that nothing checks the logout `state`. This part adds these to the guide, the
  threat model, the client documents and the module READMEs. Scope: This part closes DC-9, DC-10, DC-15, DC-19, DC-24
  and SB-7 of the quality report of December 2026. It leaves out every change of behaviour.
- **Part C, deliverables 10 to 12: Return addresses and answers of the BFF endpoints.** The default return-address rule
  accepts the extension's own paths, so a foreign link can reach the step-up start through the login's return, and two
  statements about the answers of the endpoints do not hold. This part refuses the own paths, tests the rule against
  attack strings, completes the status table and aligns the login's reading of `auth_time` with the refresh. Scope: This
  part closes BF-9, BF-23, BF-26, DC-13 and DC-20 of the quality report of December 2026. It leaves out the answer to a
  wrong method (`part K of this plan`).
- **Part D, deliverable 13: One source address holds at most half of the pending logins.** One source address
  cannot fill the pending-login store because of a configuration that the application accepts without a message. The
  settings and their document say what is allowed. Scope: BF-27 of the quality report of December 2026. It leaves out
  SE-2, which has the same cause and which the session workstream owns.
- **Part E, deliverables 14 to 16: The client extension says what was refused and what it needs (DC-3).** The client
  extension reports a refused credential as an unreachable identity provider, its leak test cannot fail, and its
  documents offer methods it cannot produce and leave out an entry the login needs. This part corrects the mapper and
  its test and makes the reference, the README and the Javadoc true. Scope: This part closes BF-8, BF-24, TS-4, DC-14
  and the rest of DC-3 of the quality report of December 2026. It leaves out the parts of DC-3 already fixed in the
  integrator's guide and the BFF reference.
- **Part F, deliverables 17 to 20: A mistyped or half client setting stops the start (BF-1).** A misspelt value switches
  a protection off and a misspelt or half client setting is ignored. This part makes both stop the start, with one
  reading of booleans for both extensions, and proves the client extension's start checks and method refusals by tests.
  Scope: This part closes BF-1, BF-7, TS-5 and TS-6 of the quality report of December 2026, and the client-extension
  item of TS-12. It leaves out the other BFF settings (`part G of this plan`) and the validation extension.
- **Part G, deliverables 21 to 23: The BFF accepts every valid setting and names one that cannot work (DC-1).** A valid
  BFF setting given as an environment variable stops the application, and a redirect URI that can never work is
  accepted. This part corrects both checks and closes the gaps of the BFF configuration reference. Scope: This part
  closes DC-1, BF-4, BF-19 and BF-25 of the quality report of December 2026. It leaves out the boolean reading and the
  client settings (`part F of this plan`). The code of BF-19 is fixed; only its `404` statements are left.
- **Part H, deliverables 24 to 26: Say who owns a dropped grant, and keep tokens with their provider.** A step-up that
  cannot be written leaves a new grant alive at the provider without saying who revokes it, and a logout sends a
  session's tokens to whatever provider document it is given. This part closes both and corrects the statements of the
  session threat model about the step-up. Scope: This part closes SE-8, SE-11, SB-2, DC-12 and DC-23 of the quality
  report of December 2026. It leaves out the bounds of the stores (`part I of this plan`) and the tests (`part J of this
  plan`).
- **Part I, deliverables 27 to 30: Bound what one user can hold in the session stores.** The session module accepts
  bounds under which one user fills the whole store. This part refuses them, and makes the Javadoc of the bindings and
  the documents about the stores say what the code does. Scope: This part closes SE-2, SE-9, SE-10, SE-12, SE-13, SE-14,
  SE-15 and DC-21 of the quality report of December 2026. It leaves out the grant and provider findings (`part H of this
  plan`) and the tests (`part J of this plan`).
- **Part J, deliverables 31 to 33: Session tests that fail when the session lock is lost (TS-1).** The session lock can
  be removed without a failing test, and several other session tests cannot fail at all. This part adds tests that hold
  these properties and corrects the evidence the threat model names. It changes no behaviour of production code. Scope:
  This part closes TS-1, TS-10 and TS-13 of the quality report of December 2026, and the session-module items of TS-8,
  TS-9 and TS-12. The BFF items of those, and the BFF copies of TS-13, are in `part A of this plan`. Note: All findings
  are in `test-review-session-quarkus.adoc` under their ids.
- **Part K, deliverables 34 to 35: Answer a wrong method on a BFF endpoint.** BFF-7 says that a method an endpoint does
  not serve is answered `405`, but six endpoints leave it to the application. This part answers `405` with `Allow` on
  all of them, gives the anti-CSRF check's route the extension's problem answer, and settles the callback's exemption
  from that check. Scope: This part closes BF-5 and TS-7 of the quality report of December 2026. It changes the routes
  and the anti-CSRF exemption of the BFF extension.
- **Part L, deliverables 36 to 38: The BFF side of findings that other plans own (SC-4, SA-3, CF-2).** Three findings of
  other modules need a change in the BFF extension or in its integrator guide. They are collected here. Scope: Closes
  SC-4 of the quality report of December 2026 and finishes SA-3 and CF-2 inside the BFF extension. PLAN-02 (part F) owns
  SA-3, PLAN-02 (part G) owns SC-5 and PLAN-01 (part D) owns CF-2; they leave the BFF extension and `doc/bff/` alone, so
  that one plan owns that extension.

## Deliverables

1. **The producer's beans are what is tested.** TS-2 and the BFF copies of TS-13.
   `BffFixture` builds its own cookie binding, session binding and step-up, so the producer can ignore `same-site`, the session
   lifetime, idle timeout and bounds, the step-up skew and limits, and the freshness window and replay capacity of the
   back-channel logout. Let `BffFixture` take these objects from the producer, or test each through `ProducedBff`: compare the
   whole `Set-Cookie` under `strict`, and reach a short lifetime, the configured skew and the freshness window. TS-13: the BFF
   base properties, `keyFile()` and the movable clock of `GateFixture` are written out more than once; keep one of each.
   Done-when: a mutated producer that drops any one of the listed settings fails at least one test, shown once per setting.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-cdi, pm-dev-java-cui:cui-testing
   - Persona: module-tester
2. **Smaller branches and weak assertions of the extension.** TS-9, TS-12.
   TS-9: the own-path test of the identity filter runs for every flow endpoint, not only session info; the step-up return test
   uses a policy whose answer changes; add the boundaries (body of exactly 65,536 bytes, skew of exactly five minutes, a path of
   exactly the largest length); the anti-CSRF token stays valid after a step-up.
   TS-12: the back-channel exemption expects `400`, not "not 403"; the trailing-slash boot test expects one status; merge the two
   near-equal `CsrfDefenceTest` cases.
   Done-when: each new case fails on a copy of the code with its branch changed, or is stated as a preservation case that holds at
   `04ecda64`; no listed assertion accepts two statuses.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
3. **One run with the non-default protections.** TS-11. The integration tests use one configuration: shared secret, `Lax`, no
   DPoP, no anti-CSRF token. Run the BFF login, step-up and logout classes a second time under a profile with `strict`, DPoP, the
   token and `private_key_jwt`. If the operator declines the CI time, name the gap as residual risk in the BFF threat model.
   Done-when: the CI run shows the second profile passing those classes, or a read finds the residual risk.
   - Skills: pm-dev-java:junit-integration, pm-dev-java:java-quarkus
   - Persona: integration-tester
4. **Architecture rules that can find something.** TS-8. The slice rule `bff.quarkus.(*)..` sees the package `config` only.
   Replace it by a direct rule (`config` does not use the root package of the extension) or remove it with the sentence in
   `doc/bff/architecture.adoc`; say at the `..internal..` patterns that they guard future packages.
   Done-when: the replacing rule fails on a fixture that breaks it, or rule and sentence are gone.
   - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: module-tester
5. **The session view and the start, as they behave.** DC-9 and DC-15 (`documentation-review.adoc`).
   DC-9: the section "The session-info endpoint" must say that `200` is the sign of a live session, that `claims` is empty once
   the ID token has expired, that a poll never refreshes, and that the claims come back only with a refresh that brings a new ID
   token, which a request to a path of the application starts. DC-15: "The identity provider is not contacted at the start" is
   wrong. The discovery document is read at the first login; the key set of each issuer is loaded in the background at start, and
   a failure there is logged and shows in the readiness check.
   Done-when: a read finds both statements and no sentence that says the provider is not contacted at start.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. **Two limits the guide leaves out.** DC-10 (`documentation-review.adoc` § DC-10).
   Under "Three things follow from the order in the diagram" (a list about the refresh) the guide names DPoP-bound sessions
   as the one kind that is not
   refreshed; a session without a refresh token is not refreshed either and keeps the groups of its login until its deadline. Say
   that too, tell the integrator to check that the provider issues a refresh token, and add it to the residual risk of the BFF
   threat model. In the CSRF section say that a WebSocket handshake is a `GET`, passes the check without a look at `Origin`, and
   that the endpoint must compare `Origin` itself.
   Done-when: a read of the guide and of the threat model's residual risks finds both limits.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
7. **The root path.** DC-19 (`documentation-review.adoc` § DC-19).
   With `quarkus.http.root-path=/app` the redirect URI is `<origin>/app/auth/callback`, and the same prefix applies to the
   back-channel logout address, to the paths the front end calls and to the paths a permission names. Add one paragraph to the
   section "Register the client at the identity provider" and correct the table entry that gives `<origin>/auth/callback`.
   Done-when: a read finds the key `quarkus.http.root-path` in that section and the table entry naming the prefix.
   - Skills: pm-documents:ref-asciidoc
   - Persona: documenter
8. **What the logout `state` is.** SB-7 (`security-review.adoc` § SB-7).
   CLIENT-13 and CLIENT-39 ask for a session-bound `state` at logout and the specification adds "verified on return". The engine
   offers `verifyPostLogoutState`; the BFF extension passes no `state`, stores none and checks none, and the session it would be
   bound to has ended. Say so in the two requirements and the specification, say why it is harmless (the page after logout is
   public and the return changes nothing), and add one sentence to the guide's logout section: do not treat the return as proof of
   a logout.
   Done-when: a read finds no statement that the BFF extension verifies the logout `state`, and the guide sentence.
   - Skills: pm-documents:ref-asciidoc
   - Persona: documenter
9. **READMEs of the client and one sample.** DC-24 (`documentation-review.adoc` § DC-24).
   In `token-sheriff-client/README.adoc`: give the version or the BOM import as the session README does; add a short sample that
   starts a login and handles the callback with `AuthorizationCodeFlow`; add `LogoutStep`, `BackChannelLogoutHandler` and
   `RefreshDisposition` to the feature list. Link `doc/client/README.adoc` (not the directory) from the module's
   `doc/README.adoc`.
   The listener sample of the guide has no closing brace: it is the tagged region `session-ended-listener` of
   `BffSessionEndRecorder`. Move the end tag behind the class's closing brace and copy the region into the guide.
   Done-when: `QuotedRegionTest` passes, the sample compiles when pasted, and a read of the two READMEs finds the four points.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-dev-java:java-core
   - Persona: documenter
10. **The extension's own paths are no return address.** BF-9 (`code-review-session-bff.adoc` § BF-9), BF-23 (§ BF-23), DC-20
    (`documentation-review.adoc` § DC-20). `ReturnAddresses` accepts `/auth/step-up?max_age=0`. With `SameSite=Strict` the callback
    answers a page of the own origin, so the redirect that follows is same-origin and the step-up start accepts it (browser rules,
    not tried). Refuse the extension's served paths in the default rule and again when a stored address is used. Compare the
    normalised path: dot segments and percent-encoded letters must not get through (`/x/../auth/step-up`, `%61uth`). BF-23: add
    one test that runs generated strings and known open-redirect attacks through the rule and checks every accepted value with a
    URL parser; keep one of the two fixed lists that repeat each other. DC-20: BFF-6 and `T-BFF-OPEN-REDIRECT` say "only printable
    ASCII characters without a space". The class Javadoc of `ReturnAddresses` refers to a constant `FALLBACK` it does not have;
    correct that too.
    Done-when: at `04ecda64` `/auth/step-up?max_age=0` and `/x/../auth/step-up` are accepted; after the change both become the
    fallback, an ordinary application path is still accepted (holds at `04ecda64`), and the attack test passes.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-http, pm-dev-java-cui:cui-testing
    - Persona: security-expert
11. **The answers are what the documents say.** DC-13 (`documentation-review.adoc` § DC-13).
    Three documents and the Javadoc of `BffEndpoints` say every answer carries `Referrer-Policy: no-referrer`; `sessionInfo` copies
    the session module's headers and adds none. Add the header there and test it for every endpoint. Add the missing cases to the
    status table of BFF-7: `403` for a step-up start that is not a same-origin navigation and for `step-up-not-possible`, `500` for
    `logout-failed`.
    Done-when: at `04ecda64` the session-info answer has no `Referrer-Policy`; after the change a test per endpoint sees the
    header, and a read of the table finds the three cases.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: implementer
12. **The login reads `auth_time` as strictly as the refresh.** BF-26 (`code-review-session-bff.adoc` § BF-26).
    `LoginRecords` takes `Number.longValue()`, `RefreshedClaims` checks the range of the exact value. Apply the same range rule in
    `LoginRecords`, without making the session module's reader public, and say in both places that they keep one rule. Test both
    readers with the same values: a normal one, a fraction, a value outside the range of an instant and one outside a long.
    Done-when: at `04ecda64` the two readers answer an out-of-range value differently; after the change the same cases give the
    same verdict in both.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:junit-core
    - Persona: implementer
13. **One source holds at most half of the started logins.** BF-27, `code-review-session-bff.adoc` § BF-27.
    `PendingAuthorizationLimits` refuses `maxPerSource > maxTotal` only. With equal values one source address fills the store and
    every other login start gets `503`. The settings are `sheriff.bff.pending-login.max-per-source` and
    `sheriff.bff.pending-login.max-total`. Rule (operator, 2026-12-29, the same as deliverable 27): `maxPerSource` is at most
    `maxTotal / 2`. The record refuses a larger value. `BffConfigMapper` knows whether `max-per-source` was set: it passes an
    explicit value on, so the start fails, and lowers the default of 256 to half of a smaller total (`max-total` 100 to 511) and
    logs it. Correct the Javadoc of the record, change the case in `PendingAuthorizationLimitsTest` that accepts equal values
    today and every other test above the half, and say "at most half of `max-total`" in the BFF configuration document and in the
    integrator guide. `max-per-source` above 5,000 with the default total of 10,000 is refused then; say so in the pull request.
    Done-when: a value of half the total is accepted and one above it is refused, at construction and at start of the BFF
    extension, with a message naming both settings; at `04ecda64` equal values are accepted. With `max-total` 100 alone the
    extension starts with 50 per source and logs it. The defaults still start.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-documents:ref-asciidoc
    - Persona: implementer
14. **A refused credential is not an outage.** BF-8 (`code-review-session-bff.adoc` § BF-8) and TS-4
    (`test-review-session-quarkus.adoc` § TS-4). `ClientExceptionMapper` answers every `TransportException` with `502` "could not
    be reached or returned an invalid response", also a rejected refresh token or a refused client authentication, where the
    provider did answer. Give those two cases their own problem type, status and constant text: `400` for a rejected credential, as
    the BFF endpoints answer it, and `500` for a refused client authentication. Every other subtype stays as today. Add the rows to
    `doc/commons/specification/error-model.adoc`. TS-4: the leak test checks a constant and calls nothing. Call `toResponse` with
    an exception whose message and cause hold a generated marker and check status, media type and that no marker is in the body,
    for every case. Follow the validation extension's `ProblemDetailExceptionMapperTest`.
    Done-when: at `04ecda64` both cases answer `502`; after the change a test shows the two statuses and `502` for a plain
    transport failure, and the leak test fails when the exception's message is put into the body (shown once, then restored).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java-cui:cui-testing
    - Persona: implementer
15. **The client reference names what works and what is missing.** DC-14 (`documentation-review.adoc` § DC-14) and DC-3 (§ DC-3).
    `sheriff.client.auth-method` is described as any registered method; `private_key_jwt` and `tls_client_auth` pass the mapping
    and then fail at first use. List the two values that work and say that `private_key_jwt` is available through the BFF
    extension or an application's own producer. Name what only the Java API has: connect timeout, read timeout and the
    `SSLContext` per client.
    DC-3: the minimal sample of the reference has no issuer entry of the validation extension; say in the sample or directly above
    it that a login needs an enabled issuer entry, with the two keys. Bring the module README in line.
    Done-when: a read of the reference and the README finds the two methods, the three Java-only options and the issuer note.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
16. **The package documentation describes the module.** BF-24 (`code-review-session-bff.adoc` § BF-24).
    `package-info.java` of the deployment module calls it a "wired-but-empty skeleton" and names internal plan numbers. Describe
    what `TokenSheriffClientProcessor` does today and remove the numbers.
    Done-when: a read finds no "skeleton" and no plan number, and the Javadoc build of the module passes.
    - Skills: pm-dev-java:javadoc
    - Persona: documenter
17. **A boolean that is no boolean stops the start.** BF-1 (`code-review-session-bff.adoc` § BF-1).
    `ClientConfigMapper` and `BffConfigMapper` read switches as `Boolean.class`; the converter answers `false` for unknown text, so
    `sheriff.client.verify-hostname=enabled` turns hostname verification off. Read every boolean key of both extensions as text,
    accept the true spellings the converter accepts today and the matching false spellings, and refuse anything else with an
    `IllegalStateException` that names the key. Put one helper into the client extension's `config` package for both mappers, and
    keep it consistent with `BffAuthenticationMechanism.TRUE_VALUES`. Name it in the pull request.
    Done-when: at `04ecda64` `verify-hostname=ture` builds a client without hostname verification; after the change a parameterised
    test over every boolean key of both extensions shows the refusal, and one over the accepted spellings shows each value.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:junit-core
    - Persona: implementer
18. **A misspelt or half client configuration stops the start.** BF-7 (`code-review-session-bff.adoc` § BF-7).
    An unknown key under `sheriff.client` is ignored (`strict-scope-reconcilation` leaves the stricter check off), and an issuer
    without a client id only fails at the first use of a bean. Check the prefix against the list of known keys, including the named
    and indexed keys, and accept a known key also in its environment spelling, where SmallRye lists dots for dashes. Put that
    matching next to the boolean helper so that the BFF extension can use it. Fail the start when only one of issuer and client id
    is set. Call the check from the startup observer of `TokenSheriffClientProducer`. That changes the producer, so its two
    `@DefaultBean` producers move to `@Reserve` with `@Priority(0)`, and `AGENTS.md` drops the note that they have not yet. State
    both refusals and the accepted spellings in the client configuration reference.
    Done-when: at `04ecda64` both configurations start; after the change each fails the start naming the key, a known key given
    only as an environment variable and a fully or not at all configured application start, and `DefaultBeanReplacementTest`
    passes.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-cdi, pm-dev-java:java-quarkus, pm-documents:ref-asciidoc
    - Persona: implementer
19. **The start checks are proven at a real start.** TS-5 (`test-review-session-quarkus.adoc` § TS-5).
    The tests call `validateConfigurationOnStartup` by hand, so a lost `@Observes` would not fail one. Add `QuarkusExtensionTest`
    cases in the deployment module: an orphaned `sheriff.client.discovery-cache` key, a refused resource list, and the unknown key
    and half configuration of deliverable 18, each asserting the message of the failed start.
    Done-when: the four tests pass, and each fails when the `@Observes` annotation is removed (shown once by hand, then restored).
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core, pm-dev-java:junit-integration
    - Persona: module-tester
20. **Both key-based methods are held by a test.** TS-6 and the client item of TS-12 (same report).
    The fail-closed test uses `private_key_jwt` only and sets no secret, so a downgrade would fail anyway. Run it for every
    key-based `ClientAuthMethod` with a secret configured. TS-12: "should wire the validation bridges and flow orchestrators
    through their null-guards" passes `null` and expects a `NullPointerException`; rename it for what it checks, or wire the beans.
    Done-when: the parameterised test fails when a method is moved to the shared-secret branch (shown once, then restored).
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
21. **A key given only as an environment variable is accepted when it is known.** DC-1 (`documentation-review.adoc` § DC-1).
    `BffConfigMapper.refuseUnknownKeys` compares each listed property name with `KNOWN_KEYS`. SmallRye lists
    `SHERIFF_BFF_SESSION_COOKIE_SAME_SITE` under a name with dots in place of the dashes, so a valid setting is refused. Use the
    environment-name matching of the client extension's `config` package, and refuse only what matches no known key. Correct the
    class Javadoc, which says the opposite, and document environment variables in the BFF configuration reference.
    Done-when: at `04ecda64` a source with only that variable fails the start; after the change a test with an environment source
    passes for a known key with a dash and for a list key with an index, and still refuses an unknown one.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:javadoc, pm-dev-java:junit-core
    - Persona: implementer
22. **A redirect URI that can never work is named at start.** BF-4 (`code-review-session-bff.adoc` § BF-4).
    The BFF checks only that `sheriff.client.redirect-uri` is set. An `http` URI without `sheriff.client.allow-insecure-http` is
    accepted and even becomes a trusted origin; a path that does not end in `<root-path>/callback` is accepted silently. Refuse the
    first. Log a warning at start for the second (a proxy may rewrite paths, so it is not a refusal), with a log record.
    Done-when: at `04ecda64` both configurations start without a message; after the change the first fails the start naming the
    key, the second logs the warning, and a test shows each.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
    - Persona: implementer
23. **The references say what is accepted.** BF-25 (`code-review-session-bff.adoc` § BF-25) and BF-19 (§ BF-19).
    BF-25: list the accepted values of `sheriff.bff.private-key-jwt.algorithm`; state the path limit of 256 characters in the
    reference and in the error message; point the guide link of `quarkus-extension.yaml` at `doc/bff/integrator-guide.adoc`.
    BF-19: `doc/bff/requirements.adoc` (BFF-1 text and the status table) and the BFF reference still promise `404` for an endpoint
    that is not switched on; the path is the application's own then (BFF-5). Correct the statements. Say in the BFF reference which
    boolean spellings count.
    Done-when: a read finds no statement that a switched-off endpoint answers `404`, and each of the other points stated once.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
24. **The caller owns the grant of an unwritten step-up, and the BFF extension revokes it.** SE-8
    (`code-review-session-bff.adoc` § SE-8). `SessionStepUp.complete` redeems the code and then writes. On `SESSION_GONE` or
    `SUPERSEDED` the new tokens are dropped but stay valid at the provider. The Javadoc of both kinds and of `Exchange` must say
    that the caller owns and revokes the grant; extend the residual risk "The module revokes no token of a step-up" and the BFF
    threat model. In `BffEndpoints.completeStepUp` keep the grant and revoke it, best effort, in both cases (and when the write
    throws after the exchange, if the same code serves it). Revoke the access token; revoke the refresh token only when it
    provably belongs to another provider session than the one that stays, as `ClientEngine.revokeReplaced` decides for a replaced
    grant.
    Done-when: at `04ecda64` no revocation is sent in either case; after the change a test per case sees it, and a test with a
    failing revocation client sees the same answer to the browser as without the failure.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java-cui:cui-logging
    - Persona: security-expert
25. **A logout sends a session's tokens only to its own provider.** SB-2 (`security-review.adoc` § SB-2).
    `SessionLogout.logout` ends the session and hands the tokens to `LogoutStep` with the caller's metadata, without comparing
    issuers; refresh and step-up do compare. When the metadata names another issuer than the ended session, or none: end the
    session, send nothing, log it, return no redirect. Do not read the issuer through `resolve` before the end: a handle the latest
    re-issue retired still ends its session but resolves to nothing. Without a new public API, read the `iss` of the ID token in
    the returned bundle; without a readable one behave as today. State the rule in SESSION-6 and the Javadoc.
    Done-when: at `04ecda64` a logout with another issuer's metadata reaches `LogoutStep`; after the change a test sees that it
    does not and that the session is gone. A logout with the matching issuer behaves as before (holds at `04ecda64`).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc
    - Persona: security-expert
26. **The threat model says what happens around a step-up.** SE-11 (`code-review-session-bff.adoc` § SE-11); DC-12 and DC-23
    (`documentation-review.adoc`). SE-11: `T-STALE-RECORD` ends with a replacement `SessionStepUp` cannot cause; limit it to a
    consumer that re-issues and stores the tokens in two calls, or remove it. DC-12: `T-STEPUP-ACTION` says the pending action
    never travels through the browser; it arrives from the browser in `return`, the return-address policy checks it, it may show in
    history and access logs, and it stays on the server only between start and completion. DC-23: a line of a residual risk starts
    with `4.` and renders as a list; rewrap it.
    Done-when: a read finds both statements corrected, and no line inside a bullet of the threat model starts with `4.`.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
27. **No configuration in which one subject fills the store.** SE-2 (`code-review-session-bff.adoc` § SE-2).
    `SessionConfiguration` accepts `maxSessions=10` with the default per-subject bound of 10, and one subject then holds the whole
    store. Rule (operator, 2026-12-29, the same as deliverable 13): one subject holds at most half of the total. For sessions the
    per-subject bound is at most `maxSessions / 2`. In `SessionStepUpLimits` a subject can hold twice its bound (stored and in
    flight), so the bound is at most `maxTransactions / 4`. Refuse an explicit bound above that; lower a defaulted one to it and
    log it (sessions: totals below 20, step-ups: totals below 16). A total too small to split (1 for sessions, 1 to 3 for
    step-ups) stays accepted with a bound of 1; say so. Extend the Javadoc tables, `T-SUBJECT-EXHAUSTION` and the bound
    descriptions of the BFF configuration reference, and change the tests that use a larger bound. Name the configurations that
    no longer start in the pull request.
    Done-when: at `04ecda64` both classes accept such a bound; after the change a test per class shows the largest accepted bound
    and the refusal of the next one, and a test shows the lowered default and that a second subject is still admitted.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java:junit-core
    - Persona: implementer
28. **The Javadoc of the bindings states the rules they keep.** SE-9 and SE-10 (`code-review-session-bff.adoc`).
    SE-9: `SessionCookieBinding` must say that `reissue` replaces record and tokens in one step when sessions are held on a server
    (SESSION-9), that a failed token write must not leave the new record with the old tokens, and that `persist` compares the
    stored record with the basis. SE-10: the class comment of `ServerSessionBinding` and the comment in the re-issue say a replaced
    handle ends nothing; it does end the session, on purpose (SESSION-3). Correct both and the lock-order row of
    `doc/session/architecture.adoc` that still lists a handle check in `end`.
    Done-when: a read finds the three rules stated and no sentence that says a retired handle ends nothing.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter
29. **Seven small mismatches.** SE-13 (same report, § SE-13). (a) `architecture.adoc` and the class comment of
    `InMemorySessionStore` leave out the map of retired handles; (b) `SessionInfoContributor` does not say that
    `PROTOCOL_CLAIMS` names are always dropped and other allowed names are disclosed from it while the ID token does not validate;
    (c) the `@throws` of `SessionInfoView` leaves out a failing `TokenStore` and claim source; (d) `SessionRefreshCoordinator`
    does not say that a session it ends itself keeps its unwritten claims; (e) `ResolvedSession.of` does not say the reference
    must be unique per session; (f) the README says no claims are applied after another write, but `sid` and `groups` are;
    (g) `SessionBinding` has a doubled blank comment line.
    Done-when: a read of the seven places finds each corrected.
    - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: documenter
30. **What the documents owe about the stores.** SE-12, SE-14, SE-15 (`code-review-session-bff.adoc`); DC-21
    (`documentation-review.adoc`). SE-12: the README quick start never calls `sweep()`; add it and say what happens without it.
    SE-14: name as residual risk that a clock set back lengthens sessions past their lifetime and a jump ahead ends all at the next
    sweep; correct a neighbouring sentence on the step-up store's time if it claims more than the code does. SE-15: name that a
    slow `TokenStore` blocks every session on the same of 64 locks, and say in its Javadoc that calls need a short timeout.
    DC-21: ADR-0034 gets the memory cost of `DpopReplayProtection`, which holds live entries without a hard bound, and what an
    operator watches.
    Done-when: a read of the README, the session threat model, `TokenStore` and the ADR finds each statement.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-dev-java:javadoc
    - Persona: documenter
31. **The session lock is held by tests with two threads.** TS-1, TS-10.
    TS-1: most interleaving tests run the second action on the same thread; the lock is reentrant, so they pass without it. Add two
    tests with two threads, blocking a `TokenStore` in `store` and in `retrieve`: a back-channel logout during a token write leaves
    no token behind; a token read with the previous cookie during a step-up answers the tokens of before. Add one for the store's
    monitor if it can be made deterministic. Correct the evidence column of `T-LATE-TOKEN-WRITE` and `T-STEPUP-STALE-COOKIE-READ`
    and of the other rows that name the lock. TS-10: the scripted ID token of the refresh tests carries no `acr`, `amr` or
    `auth_time`, so "the newer values are kept" cannot fail. Let it carry values that differ from both records.
    Done-when: each new test and each repaired assertion fails on a copy of the code with the protecting line removed, shown once
    per case in the pull request, and passes on the real code.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
32. **Smaller branches and weak assertions of the session module.** Items of TS-9, TS-12 and TS-8.
    TS-9: nothing tests the width of the internal session id (32 bytes), the two bounds on claims kept after a failed write, or
    that kept claims are dropped once written. TS-12: the unsatisfied step-up cases of `SessionStepUpTest` check the exception type
    only, which the `nonce` check throws too; compare the message as `SessionStepUpReauthenticationTest` does. TS-8: say at the
    `..internal..` patterns of `SessionArchitectureTest` that they guard future packages.
    Done-when: each new case fails on a copy of the code with its branch changed, and a read finds the comment on the patterns.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
33. **One copy of each session test helper.** TS-13. Move the movable clock, the recording listener and revocation client and the
    record and token builders of the session tests into shared test support. Where two recording doubles implement different
    interfaces, leave both and say so.
    Done-when: each listed helper of the session module is declared once; the test count does not fall and the tests pass.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
34. **`405` for a method the endpoint does not serve.** BF-5 (`code-review-session-bff.adoc` § BF-5).
    Login start, callback, the two return endpoints, session info and step-up start are registered with `router.get`, so
    `POST /auth/login` or `HEAD /auth/session` reaches a catch-all route of the application. Register them for every method, answer
    `405` with `Allow` as the logout does, and serve `HEAD` where `GET` is served. When the anti-CSRF check throws, the route has
    no failure handler and the answer is not the extension's problem document; give it the one of the other routes. The permission
    the extension sets for its paths must let the `405` be reached.
    Done-when: at `04ecda64` `POST /auth/login` is answered by the application's catch-all route; after the change it is `405` with
    `Allow`, `HEAD` on a `GET` endpoint is answered without a body, a test pins that a switched-off endpoint is left to the
    application, and a failing check answers the problem document.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
35. **The callback's exemption from the anti-CSRF check.** TS-7 (`test-review-session-quarkus.adoc` § TS-7).
    BFF-4 names the callback as an exception. Its test sends a `GET`, which passes at every path, so removing the exemption fails
    no test. After deliverable 34 the callback serves `GET` and `HEAD` only and both pass the check anyway: remove the callback from
    `checksCrossSiteItself` and from BFF-4, so that less is exempt, and replace the test by one with a cross-site `POST`.
    Done-when: at `04ecda64` a cross-site `POST` to the callback passes the check; after the change the check refuses it, and
    the test of a login completed through a cross-site `GET` to the callback passes.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
36. **A BFF application knows which caller it sees** (SC-4, `security-review.adoc` § SC-4).
    In a BFF application `JsonWebToken` reads the `Authorization` header (or the token cookie) and never the session: a request
    with a session cookie and another user's bearer token shows the session user in `SecurityIdentity` and the other one in
    `JsonWebToken`. Say so in the BFF integrator guide and test it.
    **Ask the operator** before building: (a) refuse a request that carries a live session and a bearer token on the BFF's
    protected paths (recommended), or document it; (b) in a BFF application `Principal` follows `SecurityIdentity`
    (recommended) or names the bearer token.
    Done-when: a BFF test shows the decided answer for a request with both credentials, and the guide states it.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security
    - Persona: security-expert
37. **The integrator guide follows "one validation per request"** (SA-3, `security-review.adoc` § SA-3).
    PLAN-02 (part F) keeps the validated token per request and removes the texts that say "call `get()` once" and "do not combine with
    `@BearerAuth`" from the validation extension. Remove the same texts from `doc/bff/integrator-guide.adoc`. The rule not to
    keep a result beyond its request stays.
    Done-when: the guide holds neither text and says nothing that the validation extension no longer does.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
38. **A BFF application can set the client's limits for the size of an answer** (CF-2, `code-review-client.adoc` § CF-2).
    PLAN-01 (part D) adds two settings to `ClientConfiguration`, for the size of an answer body and of one JSON string, with their
    `sheriff.client.*` properties. Read how the BFF extension builds its client configuration. If it needs its own properties
    for the two settings, add them to its configuration mapping and to its configuration document, and test them. If the
    properties of the client extension already reach it, change nothing and say so in the pull request.
    Done-when: a configuration test shows that a BFF application can set both limits, or the pull request says why no change
    was needed.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core
    - Persona: implementer

Done-when for part A (deliverables 1 to 4): the Maven build of the changed modules passes, including the integration
tests; the coverage of the changed modules does not fall; the open new-code Sonar findings are read at the head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the pull request names the
finding ids.

Done-when for part B (deliverables 5 to 9): the Maven build of the modules whose sources or quoted regions change
passes, including `QuotedRegionTest` and the tests of the BFF deployment module that compare the guide's configuration;
the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every
review comment is answered and resolved; the pull request names the finding ids.

Done-when for part C (deliverables 10 to 12): the Maven build of the changed modules and of the modules that depend on
them passes, including the integration tests (login, step-up and session-info run against Keycloak); the pull request's
open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is
answered and resolved; the pull request names the finding ids.

Done-when for part D (deliverable 13): the build of `token-sheriff-client`, of `token-sheriff-bff-quarkus` and of the
modules that depend on them passes; the integration tests pass where the change can reach them; Sonar open new-code
findings are read at head (`unknown` for a failed read, never `0`); every review comment is answered and resolved; the
finding id is named in the PR.

Done-when for part E (deliverables 14 to 16): the Maven build of the changed modules and of the modules that depend on
them passes (integration tests of the Quarkus modules included when the mapper changes); the pull request's open
new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is answered
and resolved; the pull request names the finding ids.

Done-when for part F (deliverables 17 to 20): the Maven build of the changed and dependent modules passes, including the
integration tests (their application must still start under the stricter checks; a refusal there is reported, not worked
around); the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review
comment is answered and resolved; the pull request names the finding ids.

Done-when for part G (deliverables 21 to 23): the Maven build of the changed and dependent modules passes, including the
integration tests (their application must still start under the new check; a refusal there is reported, not worked
around); the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review
comment is answered and resolved; the pull request names the finding ids.

Done-when for part H (deliverables 24 to 26): the Maven build of the changed and dependent modules passes, including the
integration tests (logout and step-up run against Keycloak); the open new-code Sonar findings are read at the head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the pull request names the
finding ids.

Done-when for part I (deliverables 27 to 30): the Maven build of the changed and dependent modules passes, including the
integration tests; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every
review comment is answered and resolved; the pull request names the finding ids.

Done-when for part J (deliverables 31 to 33): the Maven build of the session module passes; its coverage does not fall;
the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is
answered and resolved; the pull request names the finding ids, and names TS-8, TS-9 and TS-12 as closed for the session
module only.

Done-when for part K (deliverables 34 to 35): the Maven build of the changed modules and of the modules that depend on
them passes, including the integration tests (the login returns to the callback from Keycloak); the pull request's open
new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is answered
and resolved; the pull request names the finding ids.

Done-when for part L (deliverables 36 to 38): the build of the BFF extension and of its deployment module passes and
their coverage gates hold.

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
- Build and test with Maven through the build skill of the project. A native build, if one is run, keeps its memory
  limits: `native-image` capped at 4g and Maven at 1g.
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
- Parts A and J: Behaviour a consumer can notice: none. A test that shows a defect in production code is not worked
  around: fix it if it is small, and name it in the pull request and the inbox message for the hand-off notes to API
  Sheriff, Audit Notary and the NiFi extensions.
- Parts A, B, C, E, F, G, H, I, J, K and L: Change only the classes and documents the deliverables name. In
  `doc/bff/integrator-guide.adoc` leave the examples of path permissions (`quarkus.http.auth.permission`) as they are;
  they are not part of this part.
- Parts A and J: No test waits by sleeping for a fixed time; wait for a state.
- Part B: Behaviour a consumer can notice: none is changed. If a statement turns out to need a code change, it is named
  in the inbox message and not made here.
- Part B: No new dependency, no new public API and no new setting.
- Part C: An application's own `ReturnAddressPolicy` keeps its say; state in the pull request whether the own paths are
  refused for it too.
- Part E: The answers carry constants only: never the exception's message.
- Part F: No setting that restores the lenient reading.
- Part K: If the change makes a sentence of that guide about the open methods untrue, say so in the inbox message.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main` as a whole. The production code of the session module and of the client extension
  is unchanged since `04ecda64`; the BFF extension changed with #1074, #1078 and #1087.
- Refuted, deliverable 15: the `README.adoc` of the client extension names no authentication method at all, so it
  offers no key-based one and has no sample. Only the reference has to be corrected; the README needs at most a short
  pointer.
- Refuted, deliverable 17: there are more boolean reads than listed. Also name `discovery-cache.enabled`
  (`ClientConfigMapper` lines 284 and 341), the implicit `Boolean` conversion of `sheriff.bff.enabled` in
  `LoginIssuerAudienceDefault` (line 130) and the reads of `shared-token-audience-allowed` in the configuration
  package of the BFF (`LoginIssuerAudience` line 76, `BearerTokenKindSeparation` line 139), which #1074 added, and say
  which of them the deliverable covers. `LoginIssuerAudienceDefault` runs as a `ConfigSourceInterceptor` and must read
  the same spellings as the mapper.
- Refuted, deliverable 22: two unit tests of the BFF use an `http` redirect URI (`BffConfigMapperTest` line 257,
  `BffConfigMapperRequestSideTest` line 151), both with `allow-insecure-http=true`, so the new refusal should not
  break them. Integration and boot configurations use `https`.
- Refuted, deliverable 34: the baseline is wrong. An anonymous request with another method on a GET endpoint is
  refused with 401 by the permission before any route (`BffHttpSecurity` lines 115 to 122,
  `WholeApplicationProtectedContract` lines 84 to 95); BFF-5 (`doc/bff/requirements.adoc` lines 197 to 199) and the
  integrator guide (lines 363 to 368) require that 401. Only a request that carries another identity reaches a route
  of the application. Default: keep 401 for the anonymous request and answer 405 with `Allow` where a route is
  reached. The operator confirmed this default on 2026-12-29; `GetOnlyPolicy`, BFF-5, the contract test and the guide
  stay as they are. The Done-when reads accordingly: `POST /auth/login` with an
  identity is answered 405 with `Allow`, and the anonymous case is pinned as decided.
- Refuted, deliverable 38: the BFF extension needs no properties of its own. `BffConfigMapper` (line 309) builds its
  client with `ClientConfigMapper.map`, so the `sheriff.client.*` properties that PLAN-01 adds reach a BFF
  application. The deliverable is a configuration test and a sentence in the pull request.
- With deliverable 38, after PLAN-01 has landed: its deliverable 18 lets the client configuration refuse a
  secret-based method without a secret. The check of `BffConfigMapper` for the same case (lines 335 to 338) and
  `requireSecret` of the client producer can then no longer be reached. Remove both or keep each with a test that
  reaches it, and keep the property name in the message an application gets.
- Deliverable 36 is partly covered by #1087 (`2a1c4868`): `integrator-guide.adoc` (lines 378 to 381),
  `BffInjectedPrincipalOfSessionBootTest` (session only) and the start check for an injected `JsonWebToken` or
  `Principal` (BFF-12). Left: the decision, the test and the statement for a request with both credentials. Choice (b)
  would rework that text and that check; the producer of `Principal` is in the validation extension, which this plan
  only reads.
- From the closing of `client-framework-aspects` (2026-12-27), for deliverable 36 to know: the start check for an
  injected `JsonWebToken` or `Principal` (BFF-12) is `TokenSheriffProcessor.findInjectedTokensWithoutScope` in the
  deployment module of the validation extension, which this plan only reads. It does not see a `@Context` parameter of
  a resource method, and it reads producers and observers from a list of annotation packages. Both points are notes of
  PLAN-02, which changes that processor. If PLAN-02 left them out, name them in the pull request; do not change the
  processor here.
- From the same closing, with the documents of part B: the rule for an exempt bean class is written out four times
  (twice in the integrator guide, in BFF-12 and in the configuration reference), each in one sentence of about 60
  words. Keep it in one place and link to it from the others.
- Deliverable 27: the rule of twice per subject also refuses bounds that tests of the session module use:
  `SessionStepUpLimitsTest` (lines 56 and 57: 100000 of 100000) and `SessionStepUpHardeningTest` (line 111: 2 of 4).
- Deliverable 5: with `jwks.http.well-known-url` the validation side reads a discovery document at start too, so "read
  at the first login" holds for the discovery of the client only.
- Deliverable 6: the WebSocket limit is already in `doc/bff/threat-model.adoc` (line 299); the CSRF section of the
  guide (lines 505 to 529) still lacks it.
- A claim of part A: `BffEndpointsStepUpFailureTest` (lines 72 to 101) already fails the policy at the end of a
  step-up. Not tested is that a changed address returned at the end becomes the redirect target.
- Deliverables 37 and 38 still wait for PLAN-02 and PLAN-01: `BearerAuth` (lines 85 and 86) and `BearerToken` (lines
  73 to 75) keep the SA-3 texts, and `ClientConfiguration` has no size limit settings yet.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- PLAN-01 and PLAN-02 have landed: deliverables 37 and 38 can be built, and the note above that they wait is history.
- Refuted, deliverable 38: `BffConfigMapper` (line 309) builds the client with `ClientConfigMapper.map`, which maps both size limits
  (lines 123 to 126). Left are a configuration test and the sentence in the pull request.
- Deliverable 37: `integrator-guide.adoc` (lines 203 to 205) still says that a token is validated twice.
- Numbers taken: CLIENT-40 and CLIENT-41.
- Refuted, deliverable 15: the README of the client extension names no authentication method; the configuration document
  allows any (lines 29 and 30).
- Refuted, deliverable 17: there are more `Boolean` reads than named: `ClientConfigMapper` 104 to 118, 299, 356,
  `BffConfigMapper` 140 and 568, three more classes in the `config` package of the BFF extension, `BffHttpSecurity` 107. The
  validation extension accepts `true` and `false` only since #1094 (`ConfigValueParser` 86 to 99); use one rule.
- Deliverable 18: `ConfigurationGuard` of the validation extension already refuses unknown keys for `sheriff.token`; follow
  its form (the rule for environment names is in the notes of `ca321818` below). The
  list needs the three new client settings.
- Deliverable 19: a client with a secret-based method and no secret is refused when it is built; boot configurations need a
  secret.
- Deliverable 22, partly done: an `http` redirect URI without `allow-insecure-http` is refused. Left: the warning for a path that
  is not the callback.
- Deliverable 25, partly done: tokens no longer reach the revocation endpoint of another issuer (`RevocationClient` 166).
  Left: `LogoutStep` (138 to 170) swallows that refusal and still builds the redirect with the ID token.
- Deliverable 14: `ProblemDetailExceptionMapper` sends the challenge and no-store headers; `ClientExceptionMapper` (58 to 64)
  still builds its own answer without them.
- Deliverable 38: the checks for a missing secret at `TokenSheriffClientProducer` 405 and `BffConfigMapper` 333 can no longer be
  reached; remove them with the change.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.

- Deliverable 18: since #1098 `ConfigurationGuard` takes the names of every `EnvConfigSource` (a `.env` file included) and
  of the variables of an active profile. Take over that rule.
- `SessionRecordTest.shouldDifferInEveryComponent` can fail by chance: it draws the differing value from the generator
  that made the original. Make the values differ by construction.

Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- PLAN-05 has landed. Next free numbers: CLIENT-42 and client WARN 127.
- `doc/client/specification/step-up-and-logout.adoc`: the statements on the logout `state` are at lines 290, 294 and 348.
- #1106 changed the integration realm and the application of the integration tests (a client `rule-refused-client`, a rule, the
  audiences); the BFF block of `application.properties` starts at line 131.
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

Read again at `947c391b` (2027-01-02), after #1121 (PLAN-09) and #1122 (PLAN-06) landed. Only the claims that cite a changed
file were read. Where a note below differs from one above, the note below counts.

- No deliverable is done or made wrong.
- Deliverable 30: the replay store holds a digest of fixed size per `jti` since #1122, and keeps it for the proof age plus the clock
  skew plus one second. There is still no hard bound. Describe the memory cost by that.
- Deliverable 33: `RecordingRevocationClient` records endpoint, token, hint and client authentication since #1121
  (`SessionRefreshDispositionTest` lines 461 to 494). A shared double must keep all four; `SessionLogoutTest` has a second one.
- A new realm file of the integration tests needs the key providers `hmac-generated` and `aes-generated`, as the five existing ones
  have since #1121 (README of the integration-test module, "Keycloak Realms"). Without them two first logins at once can fail.
- CLIENT-42 and client WARN 127 are free, but PLAN-13 names the same numbers. Whichever lands second takes the next ones.

Read again at `16778015` (2027-01-02), after #1125, #1126 and #1120 (PLAN-15) landed. Only the claims that cite a changed file
were read; all of them hold.

- Nothing in the surface of this plan changed.

## Claim Labels

- OBSERVED: `BffFixture` builds its own bindings and step-up — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/BffFixture.java` (line 131)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffFixture.java:129-143 builds side table, session binding (line 131), cookie binding, pending store and step-up itself
- OBSERVED: the slice rule matches `bff.quarkus.(*)..` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/BffArchitectureTest.java` (lines 37, 50)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffArchitectureTest.java:52 matches bff.quarkus.(*)..; lines 37-40 hold the ..internal.. patterns; the only subpackage is config
- OBSERVED: the back-channel exemption is asserted with `assertNotEquals(403, ...)` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/BffRoutesCsrfTest.java` (line 220)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffRoutesCsrfTest.java:220 assertNotEquals(403, response.statusCode()) for the back-channel logout
- OBSERVED: the integration tests have one application configuration without `strict`, DPoP, token or `private_key_jwt` — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties` (line 132)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-quarkus-integration-tests application.properties:131-165: one BFF configuration with a client secret; no same-site strict, client DPoP, CSRF token or private_key_jwt
- HYPOTHESIS: the report's mutant of the producer still survives — confirm/refute by running each new test against it (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Search: no test sets these non-default settings on a producer-built object; BffHttpRootPathBootTest.java:51 sets strict but checks no Set-Cookie
- HYPOTHESIS: the own-path test, the step-up return re-check and the anti-CSRF token after a step-up are still untested — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Own-path test covers session info only (BffAuthenticationMechanismTest.java:286-316), step-up return policy is constant (BffEndpointsHooksTest.java:257-268), no token test after step-up
- HYPOTHESIS: a second profile can run on the existing compose stack with a `private_key_jwt` client in the realm — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml` and `docker-compose.yml` (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: integration-realm.json:173-193 has use.jwks.string but no jwks.string; docker-compose.yml has no second BFF profile; needs a run
- Verify-first clause (part A): for every test added, first show it fail on the mutant it is written for; a test that cannot fail is
  not added.
- OBSERVED: the refresh list of the guide names DPoP-bound sessions only — read at `doc/bff/integrator-guide.adoc` § "Protect a route and read the identity" (line 384)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: integrator-guide.adoc:407-416, the list of three, names only DPoP-bound sessions as not refreshed
- OBSERVED: the session-info section says nothing about empty `claims` — read at `doc/bff/integrator-guide.adoc` § "The session-info endpoint" (line 520)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: integrator-guide.adoc:549-567, section on the session-info endpoint, says nothing about empty claims
- OBSERVED: the guide says the identity provider is not contacted at the start — read at `doc/bff/integrator-guide.adoc` § "When the start fails" (line 833)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: integrator-guide.adoc:889 says the identity provider is not contacted at the start
- OBSERVED: the specification says the logout `state` is verified on return — read at `doc/client/specification/step-up-and-logout.adoc` (lines 253, 309)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: step-up-and-logout.adoc:290 says session-bound, verified on return; 294 and 348 name verifyPostLogoutState
- OBSERVED: the BFF passes `null` as the logout `state` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ClientEngine.java` § logout (line 174)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientEngine.java:174-175 calls sessionLogout().logout with null as the last argument, the state
- OBSERVED: the tagged region ends before the class does — read at `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/bff/BffSessionEndRecorder.java` (lines 37, 48)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffSessionEndRecorder.java:37 tag, line 48 end tag, class closes at line 56
- OBSERVED: a test compares each quoted region of the guide with its source — read at `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/QuotedRegionTest.java` § `collectQuoted`, `collectTagged` (lines 112, 128)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: QuotedRegionTest.java:112 collectQuoted and line 128 collectTagged compare guide regions with integration-test sources
- HYPOTHESIS: the key sets are loaded in the background at start — confirm/refute at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfigCache.java` § constructor (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigCache.java:162 calls initJWKSLoader in the constructor; HttpJwksLoader.java:501 runs initialize with supplyAsync
- HYPOTHESIS: a session without a refresh token is `NOT_REFRESHABLE` — confirm/refute at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionRefreshCoordinator.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionRefreshCoordinator.java:234-236 and isRefreshable at 276-279: no refresh token gives NOT_REFRESHABLE
- Verify-first clause (part B): check each statement against the code before writing it; a statement the code does not bear out is not
  written and is named in the inbox message.
- OBSERVED: the default rule checks length, form and characters and no path of the extension — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ReturnAddresses.java` § the rule (line 59)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ReturnAddresses.java:57-69 checks length, leading slash, //, printable and backslash only; no path of the extension
- OBSERVED: the producer builds the policy from the mount point — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/TokenSheriffBffProducer.java` § `returnAddressPolicy` (line 272)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffBffProducer.java:294-301 returnAddressPolicy builds it from mountPoint() + /
- OBSERVED: the class Javadoc says every answer is `Referrer-Policy: no-referrer`, and `sessionInfo` copies the outcome's headers only — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java` § class comment, `sessionInfo` (lines 96, 444)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffEndpoints.java:96-97 claims Referrer-Policy on every answer; sessionInfo at 444-450 copies outcome.headers() only
- OBSERVED: the login reads `auth_time` with `longValue()` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/LoginRecords.java` § `instant` (line 109)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: LoginRecords.java:109 Instant.ofEpochSecond(seconds.longValue())
- OBSERVED: the refresh reads it with `longValueExact()` and the reader is package-private — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/RefreshedClaims.java` § record declaration and instant reading (lines 50, 366)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshedClaims.java:50 is a package-private record and line 366 uses longValueExact()
- HYPOTHESIS: the raw claims of the login can hold a number outside the range of a long — confirm/refute at `LoginRecords.java` § `instant` and the parser that fills the raw claims (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: LoginRecords.java:109 takes longValue() of any Number; LogoutTokenValidatorNumericDateTest.java:111-122 shows 1e19 and 1e99999999 parsed, then refused only by the logout check
- HYPOTHESIS: a browser counts the redirect after the `Strict` navigation page as same-origin — the report did not try it; confirm/refute with a browser run in the integration tests, else keep the refusal and say the chain is not shown (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Browser behaviour after the Strict navigation page needs a browser run
- Verify-first clause (part C): write the return-address cases first and run them at the base; a case already refused is dropped from
  the Done-when and named.
- OBSERVED: only a per-source bound above the total is refused — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/PendingAuthorizationLimits.java` (lines 94-97)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PendingAuthorizationLimits.java:94-96 refuses only maxPerSource > maxTotal
- OBSERVED: a test accepts equal values on purpose — read at
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/PendingAuthorizationLimitsTest.java` (line 77)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PendingAuthorizationLimitsTest.java:77 lists per source equal to total among the accepted limits
- OBSERVED: the BFF builds the limits from its settings — read at
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffConfigMapper.java`
  (lines 347-351)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffConfigMapper.java:405-415 pendingLoginLimits builds PendingAuthorizationLimits from the two settings
- OBSERVED: the document says "Not above `max-total`" — read at
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc` (line 90)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: quarkus-config-doc.adoc:127 of the BFF extension says Not above max-total
- HYPOTHESIS: one source then gets every place (the report's probe) — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/InMemoryPendingAuthorizationStore.java` § `put`
  (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemoryPendingAuthorizationStore.java:215-218: below the per-source bound a source takes a total slot each time, so at equal bounds it takes all
- Verify-first clause (part D): see whether the fix of SE-2 landed first and already applies the rule of deliverable 13.
- OBSERVED: the mapper handles `TransportException` with one status and one text — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/ClientExceptionMapper.java` § `toResponse` (lines 56, 59, 70)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientExceptionMapper.java:45 and 59-64 answer every TransportException with 502 and one constant text
- OBSERVED: the leak test calls `problemJson()` only — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/ClientExceptionMapperTest.java` § test methods (lines 39, 55)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientExceptionMapperTest.java:39 and 55 call problemJson() only, never toResponse
- OBSERVED: `CredentialRejectedException` is tested as a subtype of the caught `TransportException` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java` § `completeLogin` (line 472)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffEndpoints.java:470-474 catches TransportException and tests instanceof CredentialRejectedException
- OBSERVED: the client reference offers the key-based methods and its sample has no issuer entry — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc` (lines 12, 29)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: quarkus-config-doc.adoc:29-30 of the client extension allows any method; sample 14-20 has no issuer entry
- OBSERVED: the package text calls the module a skeleton — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/client/quarkus/deployment/package-info.java` (line 19)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-client-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/client/quarkus/deployment/package-info.java:20 says wired-but-empty skeleton (Plan 05)
- HYPOTHESIS: `ClientAuthenticationFailedException` is a subtype of `TransportException`, so the mapper receives it — confirm/refute at the exception types of `token-sheriff-commons` and `token-sheriff-client` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientAuthenticationFailedException.java:67 extends TransportException; created at OAuthErrorReader.java:80
- HYPOTHESIS: the README of the module offers the key-based methods too — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/README.adoc` (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: token-sheriff-quarkus-parent/token-sheriff-client-quarkus/README.adoc:1-26 names no authentication method, so it offers no key-based one; it links the configuration reference (line 24)
- HYPOTHESIS: `JoinedRefreshExceptionMapper` does not already separate these cases — confirm/refute at that class (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JoinedRefreshExceptionMapper.java:36-43 delegates to ProblemDetailExceptionMapper, 502 at 63-64
- Verify-first clause (part E): settle which exception types reach `toResponse` before writing the branches; if a case cannot arrive,
  drop it and say so.
- OBSERVED: the client mapper reads its switches as `Boolean.class` with a default — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/config/ClientConfigMapper.java` § `map` (line 96)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfigMapper.java:104-119 reads five switches as Boolean.class
- OBSERVED: the BFF mapper reads `enabled` and its flags the same way — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffConfigMapper.java` § `isEnabled`, `flag` (lines 135, 506)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffConfigMapper.java:139-141 isEnabled and 567-569 flag read Boolean.class
- OBSERVED: a client with issuer but no client id counts as not configured — read at `ClientConfigMapper.java` § `isConfigured` (line 60)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientConfigMapper.java:60-63 needs issuer and client id
- OBSERVED: the startup observer checks the discovery cache and the resources only, and the producer uses `@DefaultBean` — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/TokenSheriffClientProducer.java` § `validateConfigurationOnStartup` (lines 213, 248)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffClientProducer.java:213-216 checks cache and resources only; @DefaultBean at 248 and 263
- OBSERVED: the producer refuses both key-based methods in one branch — read at `TokenSheriffClientProducer.java` § method switch (line 334)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffClientProducer.java:334-338 refuses PRIVATE_KEY_JWT and TLS_CLIENT_AUTH in one case
- OBSERVED: the fail-closed test builds `private_key_jwt` without a secret — read at `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/TokenSheriffClientProducerTest.java` (line 432)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffClientProducerTest.java:458
- HYPOTHESIS: the converter answers `false` for `ture`, `enabled` and `tru e`, and lists an environment variable under a dotted name, as the report's probes say — confirm/refute with the tests written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Behaviour of the SmallRye converter and environment source; no test in the repository pins it, needs a run
- HYPOTHESIS: the boolean keys are the ones read at the lines above and through `flag` — confirm/refute by a search for `Boolean.class` in both extensions (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 17). Read: more Boolean reads in ClientConfigMapper 104-118, 299, 356, BffConfigMapper 140, 568 and BffHttpSecurity 107
- HYPOTHESIS: no test, fixture or integration-test configuration relies on an unknown key or a half configuration — confirm/refute with the module and integration tests (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The integration configuration has known keys and a full client; not run
- Verify-first clause (part F): write the failing tests of deliverables 17 and 18 first and run them at the base; a case that already refuses
  is dropped and named.
- OBSERVED: the unknown-key check has no handling of environment names, and the class Javadoc says an upper-case known key is read — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffConfigMapper.java` § `refuseUnknownKeys` and class comment (lines 187, 72)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffConfigMapper.java:248-260 refuseUnknownKeys has no environment handling; class comment 76-78 says a known upper-case key is read
- OBSERVED: the redirect URI is turned into a trusted origin with insecure HTTP allowed — read at `BffConfigMapper.java` § origin list (line 447)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffConfigMapper.java:508-509 originOf(client.getRedirectUri(), true, true) allows http
- OBSERVED: the longest path is 256 characters — read at `BffConfigMapper.java` § `MAX_PATH_LENGTH` (line 107)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffConfigMapper.java:111 MAX_PATH_LENGTH = 256
- OBSERVED: the requirements say an endpoint that is not switched on answers `404` — read at `doc/bff/requirements.adoc` § `BFF-1` and the status table (lines 110, 257)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/bff/requirements.adoc:111 and the status table row at 258 still say 404
- HYPOTHESIS: an environment variable is listed under a dotted name, as the report's probe says — confirm/refute with the test of deliverable 21 written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a run; BffConfigMapper.java:76-78 says the name is listed as the variable's name, which differs from the report's dotted name
- HYPOTHESIS: no test, fixture or integration-test configuration relies on an `http` redirect URI — confirm/refute with the module and integration tests (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 22). Read: BffConfigMapperTest.java:257 and BffConfigMapperRequestSideTest.java:151 use http redirect URIs, both with allow-insecure-http=true
- Verify-first clause (part G): write the failing tests of deliverables 21 and 22 first and run them at the base; a case that already behaves
  as demanded is dropped and named.
- OBSERVED: the step-up kinds `SESSION_GONE` and `SUPERSEDED` say nothing was written and name no owner of the grant — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/StepUpCompletion.java` § `Kind` (line 127)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpCompletion.java:127-142: SESSION_GONE and SUPERSEDED say nothing was written and name no owner of the grant
- OBSERVED: the BFF answers both kinds without a revocation — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java` § `completeStepUp` (line 524)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffEndpoints.java:524-527 answers SESSION_GONE and SUPERSEDED with a problem and no revocation
- OBSERVED: the logout ends the session and passes the metadata on without an issuer comparison — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionLogout.java` § `logout` (line 85)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionLogout.java:85-95 ends the session and passes metadata to logoutStep without comparing issuers
- OBSERVED: the threat model says the pending action never travels through the browser — read at `doc/session/threat-model.adoc` § `T-STEPUP-ACTION` (line 365)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/session/threat-model.adoc:365 says the pending action never travels through the browser
- OBSERVED: a line of a residual risk starts with `4.` — read at `doc/session/threat-model.adoc` § residual risks (line 575)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/session/threat-model.adoc:575 is an indented line starting with 4., inside the bullet that starts at 572
- HYPOTHESIS: the bundle the end returns holds an ID token whose `iss` can be read without a new public API — confirm/refute at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionLogout.java` § `logout` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionLogout.java:90-94 gets the removed StoredToken; StoredToken.java:74 holds idToken; RefreshedClaims.java:206 reads a signed body
- HYPOTHESIS: revoking the refresh token of a dropped grant can end the whole provider session in Keycloak — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ClientEngine.java` § `revokeReplaced` and an integration test (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: StepUpCompletion.java:84-87 states Keycloak ends the whole session with a refresh token; proving it needs an integration run
- Verify-first clause (part H): write the tests of deliverables 24 and 25 first and run them at the base; a case that already behaves as
  demanded is dropped and named.
- OBSERVED: the two session bounds are each checked for being positive only — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionConfiguration.java` § constructor (line 101)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionConfiguration.java:101-115 checks maxSessions and maxSessionsPerSubject for positive only, never against each other
- OBSERVED: a per-subject step-up bound equal to the total is accepted and the default is the smaller of 4 and the total — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionStepUpLimits.java` § constructor (line 117)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionStepUpLimits.java:117-121 accepts per subject up to the total; default is min(4, total)
- OBSERVED: the Javadoc of `persist` and `reissue` names neither the one-step rule nor the basis comparison — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionCookieBinding.java` § `persist`, `reissue` (line 98)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionCookieBinding.java:98-129: Javadoc of persist and reissue states neither the one-step write nor a record comparison
- OBSERVED: the class comment says a replaced handle ends nothing while the end path resolves a retired handle — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/ServerSessionBinding.java` § class comment, `endByHandle` (lines 91, 414)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ServerSessionBinding.java:92-94 says a retired handle ends nothing; end at 394-395 says a retired handle ends the session
- HYPOTHESIS: one subject fills a store of 10, as the report's probe says (not repeated) — confirm/refute at `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionConfigurationTest.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemorySessionStore.java:242-249 with per-subject 10 and total 10 lets one subject hold every slot; no refusal in SessionConfiguration
- HYPOTHESIS: existing tests that set a small total keep passing with a lowered default — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/` § the capacity tests (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffEndpointsCallbackTest.java:329 and BffEndpointsStepUpTest.java:169 use total 1; BffConfigMapper.java:397-399 and 430-432 pass only set bounds
- Verify-first clause (part I): write the tests of deliverable 27 first and run them at the base; a case that already refuses is dropped
  and named.
- OBSERVED: a test of one refusal path waits for a second thread — read at `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionRefreshInterleavingTest.java` (line 327)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionRefreshInterleavingTest.java:324-344 uses a second thread on a refused refresh path
- OBSERVED: the scripted ID token carries `iss`, `sub`, `groups`, `sid` and `nonce` only — read at `SessionRefreshInterleavingTest.java` § `scriptedIdToken` (line 134)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionRefreshInterleavingTest.java:138-150 scripts iss, sub, groups, nonce and sid only
- OBSERVED: the internal session id is drawn from 32 bytes — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/ServerSessionBinding.java` § `INTERNAL_ID_BYTES` (lines 155, 775)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ServerSessionBinding.java:155 INTERNAL_ID_BYTES = 32, used at line 775
- OBSERVED: the step-up refusals assert the exception type — read at `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionStepUpTest.java` (lines 195, 231)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionStepUpTest.java:195, 213 and 231 assert the exception type only
- OBSERVED: the `..internal..` patterns carry no such note — read at `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionArchitectureTest.java` (line 62)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: SessionArchitectureTest.java:58-67 has the ..internal.. patterns with no note on future packages
- OBSERVED: the movable clock is declared twice in the session tests — read at `ServerSessionBindingTest.java` (line 130) and `SessionDeadlineTest.java` (line 62)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: MutableClock is declared at ServerSessionBindingTest.java:130 and SessionDeadlineTest.java:62
- HYPOTHESIS: the report's mutants still survive (lock removed) — confirm/refute by running each new test against the mutant (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Mutation runs are needed to show that the lock-removal mutants survive
- HYPOTHESIS: no test covers the two bounds on unwritten claims — confirm/refute at `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionRefreshCoordinatorTest.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No test names MAX_UNWRITTEN_PER_SESSION; SessionRefreshCoordinatorTest.java:662-687 bounds back-off entries, not unwritten claims
- Verify-first clause (part J): for every test added, first show it fail on the mutant it is written for; a test that cannot fail is
  not added.
- OBSERVED: the six endpoints are registered with `router.get` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRoutes.java` § route registration (line 108)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffRoutes.java:108-119 registers login, callback, login return, session info, step-up and its return with router.get
- OBSERVED: the anti-CSRF route calls `context.fail` and has no failure handler — read at `BffRoutes.java` § `checkCrossSite` (lines 107, 154)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffRoutes.java:107 registers checkCrossSite without a failure handler; line 154 calls context.fail
- OBSERVED: the callback's exemption is decided in `checksCrossSiteItself` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffSettings.java` § `checksCrossSiteItself` (line 159)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffSettings.java:159-163 checksCrossSiteItself exempts logout, callback and back-channel logout
- OBSERVED: the test of the exemption sends a `GET` — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/BffRoutesCsrfTest.java` (line 193)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffRoutesCsrfTest.java:193-206 sends a GET to the callback
- HYPOTHESIS: a catch-all route of the application answers the other methods, as the report's probe says — confirm/refute with the test of deliverable 34 written first (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 34). Read: BffHttpSecurity.java:115-122 refuses anonymous non-GET before any route; WholeApplicationProtectedContract.java:84-93 sees 401
- HYPOTHESIS: the extension's path permissions open `GET` only, so another method needs an identity before the route — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffHttpSecurity.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffHttpSecurity.java:94 and 115-122: GetOnlyPolicy permits GET, other methods need an identity
- HYPOTHESIS: no identity provider answers the authorization request with a `POST` to the callback (the extension asks for `response_mode=query`) — confirm/refute with the integration tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientEngine.java:188 asks for response_mode=query and BffRoutes.java:109 serves GET only; what a provider sends needs a run
- Verify-first clause (part K): if `BffRoutes` or `BffHttpSecurity` changed since `04ecda64`, re-derive the deliverables before coding.
- HYPOTHESIS: in a BFF application the two identities differ as described (report probe) — confirm/refute with a test
  (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BffAuthenticationMechanism.java:117-126 reads the session cookie; BearerTokenProducer never reads the session; no test
- HYPOTHESIS: the extension's `Principal` producer replaces the default one of Quarkus, so following `SecurityIdentity` means
  not registering it in BFF applications — confirm/refute at the two deployment processors (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java:295; producePrincipal at BearerTokenProducer.java:639
- HYPOTHESIS: the integrator guide carries the two texts of SA-3 — confirm/refute by a search in
  `doc/bff/integrator-guide.adoc` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: integrator-guide.adoc:203-205 holds Do not use both for one method and Call get() once per request
- HYPOTHESIS: the BFF extension needs its own properties for the two new settings — confirm/refute at the configuration
  mapping of `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/` (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 38). Read: BffConfigMapper.java:309 uses ClientConfigMapper.map, which maps both limits (123-126)
- Verify-first clause (part L): confirm each operator decision before the dependent code.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/bff/quarkus/deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/bff/`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties` (second profile)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/pom.xml` (second run)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/docker-compose.yml` (second application)
- OBSERVED: `doc/bff/threat-model.adoc`
- OBSERVED: `doc/bff/architecture.adoc`
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new tests) [append]
- OBSERVED: `doc/bff/integrator-guide.adoc`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`
- OBSERVED: `token-sheriff-client/README.adoc`
- OBSERVED: `token-sheriff-client/doc/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/bff/BffSessionEndRecorder.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ReturnAddresses.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/TokenSheriffBffProducer.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpoints.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/LoginRecords.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ReturnAddressPolicy.java` (contract text)
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/RefreshedClaimsTest.java` (the shared cases)
- OBSERVED: `doc/bff/requirements.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/PendingAuthorizationLimits.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/PendingAuthorizationLimitsTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffConfigMapper.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/ClientExceptionMapper.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/ClientExceptionMapperTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/client/quarkus/deployment/package-info.java`
- OBSERVED: `doc/commons/specification/error-model.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/TokenSheriffClientProducer.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/client/quarkus/deployment/`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/config/BffConfigMapperTest.java` (boolean keys)
- OBSERVED: `AGENTS.md`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffLogMessages.java` (the new record) [append]
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/bff/quarkus/deployment/BffConfigRefusalBootTest.java` (boot cases)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/resources/META-INF/quarkus-extension.yaml`
- HYPOTHESIS: `doc/LogMessages.adoc` (the new record) [append]
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionStepUp.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/StepUpCompletion.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionLogout.java`
- HYPOTHESIS: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/internal/SessionLogMessages.java` (new record) [append]
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionLogoutTest.java` (issuer tests)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/ClientEngine.java` (revocation of a dropped grant)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/ReplacedGrantRevocationTest.java` (revocation tests)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/test/java/de/cuioss/sheriff/token/bff/quarkus/BffEndpointsStepUpTest.java` (both cases)
- OBSERVED: `doc/session/threat-model.adoc`
- OBSERVED: `doc/session/requirements.adoc`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionConfiguration.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionStepUpLimits.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionCookieBinding.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/ServerSessionBinding.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionInfoContributor.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionInfoView.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionRefreshCoordinator.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/ResolvedSession.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionBinding.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/internal/InMemorySessionStore.java`
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionConfigurationTest.java` (bound tests)
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionStepUpLimitsTest.java` (bound tests)
- OBSERVED: `token-sheriff-session/README.adoc`
- OBSERVED: `doc/session/architecture.adoc`
- OBSERVED: `doc/adr/0034-A_bounded_store_of_security_state_never_evicts_another_owners_live_entry.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenStore.java`
- OBSERVED: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRoutes.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRouteRegistrar.java` (registration)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffHttpSecurity.java` (permitted methods)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/config/BffSettings.java`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/` (both credentials, new settings)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/bff/quarkus/deployment/` (`Principal`)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/JoinedRefreshExceptionMapper.java` (deliverable 14: renders a joined refresh through the mapper of the validation extension, which answers 502)
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/RefreshedClaims.java` (deliverable 12: both readers say that they keep one rule)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/docker/keycloak/integration-realm.json` (deliverable 3: the `private_key_jwt` profile needs a BFF client with a registered key)

## Dependencies and Sequencing

- Depends on: PLAN-01, PLAN-02
- Order inside the plan: part G follows part F. The order of the deliverables keeps this.
- Overlaps with (part A): part C of this plan (BFF tests), part K of this plan (route tests), part G of this plan
  (config mapper tests)
- Adjacent to (part A): production code of the BFF extension, unchanged.
- Overlaps with (part B): part C of this plan (BFF threat model), part H of this plan (BFF threat model)
- Adjacent to (part B): `token-sheriff-client/src/`, the validation extension and the rest of the integration-test
  module, none changed.
- Overlaps with (part C): part H of this plan (`BffEndpoints`, BFF threat model), part G of this plan (BFF requirements,
  producer), part B of this plan (BFF threat model), part A of this plan (BFF tests), part K of this plan (BFF
  requirements)
- Adjacent to (part C): `token-sheriff-validation/`, untouched.
- Overlaps with (part D): none of the client plans in code; `requirements.adoc` is also edited, in other requirements
- Adjacent to (part D): the session workstream's plan for SE-2
- Overlaps with (part E): part F of this plan (client reference)
- Adjacent to (part E): the BFF endpoints, which already separate these cases and are not changed.
- Overlaps with (part F): part E of this plan (client reference), part G of this plan (`BffConfigMapper`)
- Adjacent to (part F): `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`, which reads its switches the
  same way and is not changed here.
- Order (part G): after part F of this plan.
- Sequencing (part G): deliverable 21 uses the environment-name matching that plan adds, and both change
  `BffConfigMapper`.
- Overlaps with (part G): part C of this plan (BFF requirements, producer), part I of this plan (BFF reference)
- Adjacent to (part G): `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`, not changed.
- Overlaps with (part H): part I of this plan (session threat model, log messages), part C of this plan (`BffEndpoints`,
  BFF threat model), part J of this plan (session threat model)
- Adjacent to (part H): `token-sheriff-client/`, whose revocation and logout steps are used and not changed.
- Overlaps with (part I): part H of this plan (session threat model, log messages), part J of this plan (session threat
  model), part G of this plan (BFF configuration reference)
- Adjacent to (part I): `token-sheriff-client/` § `PendingAuthorizationLimits`: BF-27 has the same cause as SE-2 and is
  planned alone as part D of this plan, which edits that class and CLIENT-37.
- Overlaps with (part J): part I of this plan (session threat model, bound tests), part H of this plan (session threat
  model, logout tests)
- Adjacent to (part J): production code of the session module, unchanged.
- Overlaps with (part K): part A of this plan (route tests), part C of this plan (requirements status table)
- Adjacent to (part K): `BffEndpoints`, not changed.
- Order (part L): after PLAN-02 (part F), PLAN-01 (part D) and PLAN-02 (part G).
- Sequencing (part L): each deliverable finishes what one of those plans starts.
- Adjacent to (part L): `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/` (read, not changed).

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-10-session-bff-client-extension.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
