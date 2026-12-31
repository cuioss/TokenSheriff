# PLAN-04: Validation: key loading, issuer configuration, transport and log texts

epic: quality-report-2026-12
workstream: WS-01

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 34 deliverables in 9 parts, one part per topic. Each part names the findings of the quality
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

`token-sheriff-validation` loads keys and provider documents without bounds on time and waiters, starts with
configurations it should refuse, writes untrusted text into logs, and its user samples, claim mapping and Javadoc say
things the code does not do. This plan closes the findings of issuer configuration, JWKS and well-known loading,
transport and egress, and of the texts that describe them.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 4: Untrusted text in log records and exception messages (VS-2).** Text from a token or a
  key server reaches log records and exception messages unescaped, in the worst case before any signature check, and the
  guard test stays green. This part sanitizes every such value, keeps claim values out of debug records and turns the
  guard test round so that a new call site cannot repeat the defect. Scope: This part closes VS-2, VS-10, VS-34 and TB-4
  of the quality report of December 2026. VC-2, the same defect as VS-2, is owned by the other validation workstream.
  Text forms (VS-9) and log levels (DV-21) are in part H of this plan. Note: All Java paths are below
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/`.
- **Part B, deliverables 5 to 9: A deadline and an owned refresh thread for every key loader (VS-1, VS-33, VS-4).** A
  key server that stops in the middle of an answer ends the refresh of an issuer for good, and a closed validator can
  end the refresh of another one, both with status `OK`. This part bounds every discovery and JWKS exchange as a whole,
  gives each loader its own refresh thread and records the answers that fail silently today. Scope: This part closes
  VS-1, VS-33, VS-4, VS-18, VS-19, VS-20, VS-31, VS-28, TB-8 and TB-15 of the quality report of December 2026. It leaves
  the escaping of server error text (VS-10) to part A of this plan. Note: Java paths are below
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/`.
- **Part C, deliverables 10 to 14: Issuer configuration and start-up fail closed (VS-3, TB-1, TB-3).** A reused issuer
  builder gives the second issuer the keys of the first, and no test would notice a token of one issuer signed with the
  key of another. This part refuses the wrong configurations at start, pins the rules that exist with tests, and bounds
  what a caller can do while an issuer is still loading. Scope: This part closes VS-3, TB-1, VS-14, SX-6, TB-3, VS-6,
  VS-7, TB-9, VS-8, VS-17 and SD-1 of the quality report of December 2026. It leaves the start-up warnings for relaxed
  checks (SX-5) to part D of this plan. Note: Java paths are below
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/`.
- **Part D, deliverables 15 to 19: The egress guard and the transport settings hold, visibly (TB-2).** Some internal
  address ranges pass the egress policy, parts of the policy and several transport settings can be removed without a
  failing test, and a relaxed check leaves no trace at start. This part closes the ranges, pins the settings with tests
  and makes configuration objects and start-up logs show what they hold. Scope: This part closes VS-12, TB-2, SD-6,
  VS-21, VS-22, TB-5, TB-6, TB-7 and SX-5 of the quality report of December 2026. It leaves out the client's own
  handling of a blocked address (SD-7). Note: Java paths are below
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/`.
- **Part E, deliverables 20 to 24: The user samples of the validation module run (DV-1).** The first sample a new user
  copies throws, and the quickest way out it offers is to switch the audience check off. This part makes the samples of
  the module and its two Quarkus samples work, lets the build notice the next break, and corrects the reference and the
  troubleshooting page that describe calls and messages that do not exist. Scope: This part closes DV-1, DV-16, DV-27,
  VS-25 and VS-26 of the quality report of December 2026. VS-24 is merged into DV-1. The samples for nested roles and
  `wids` (DV-15) go with the mapper fix in part F of this plan.
- **Part F, deliverables 25 to 27: Claims are mapped as documented (VS-5).** The shipped Keycloak roles mapper never
  runs for the tokens it is made for, the samples for nested roles map nothing, and some claim values are taken more
  loosely than documented. This part lets a mapper name its source claim, announces replaced standard mappers and takes
  claim values strictly. Scope: This part closes VS-5, DV-15, SX-12, VS-11, VS-16 and VS-30 of the quality report of
  December 2026. VS-27 is merged into DV-15. Rule refusals and request values are in part I of this plan. Note: Java
  paths are below `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/`.
- **Part G, deliverables 28 to 29: Javadoc and log texts of the validation module match the code.** A number of Javadoc
  statements and one log text describe behaviour the code does not have, among them the claim that RFC 7519 requires
  `sub`. This part corrects them without changing behaviour. Scope: This part closes VS-29 and TB-20 of the quality
  report of December 2026. It owns the RFC 7519 wording in the Java sources; the part for DV-28 in the token pipeline
  workstream edits only the documents under `doc/`. Note: Java paths are below
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/`.
- **Part H, deliverables 30 to 31: Text forms without credentials, and log records at their documented level.** The
  request records print the raw token and the proof in their text form, the content classes print all claims, and a
  record listed as ERROR is logged at WARN. This part takes credentials and claims out of the text forms and makes
  record class, catalogue and requirement agree on the levels. Scope: This part closes VS-9 and DV-21 of the quality
  report of December 2026. Log records and exception messages with untrusted text are closed by part A of this plan.
  Note: All Java paths are below `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/`.
- **Part I, deliverables 32 to 34: Rule refusals are visible and token values are stable (VS-15).** A refusal by a
  custom validation rule is neither logged nor counted, request values can change after construction, and the helper
  methods for missing values disagree. This part records every rule refusal, makes the request values stable and lets
  the helpers agree. Scope: This part closes VS-15, VS-13 and VS-23 of the quality report of December 2026. DV-5 is the
  same defect as VS-15 and belongs to the documentation side. Claim mapping is in part F of this plan. Note: Java paths
  are below `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/`.

## Deliverables

1. **Escape token text in records and exception messages** (`code-review-validation.adoc` § VS-2).
   `IssuerConfigCache.issuerNotFound` writes the unverified `iss` into TokenSheriff-114 and the exception message: a line feed in
   it starts a second log line of the sender's choice. Raw values also stand in `AudienceValidator` (claim names, audiences),
   `AuthorizedPartyValidator` (`azp`, `client_id`), the header validation of `TokenHeaderValidator` (`alg`, `typ`) and
   `TokenSignatureValidator` (`kid`). Use `ErrorTextSanitizer` in the log call and in the message. A value just found in a
   configured set needs none. Do not change `validateTokenType`: it belongs to PLAN-22 of the other epic.
   Done-when: at `04ecda64` a token whose `iss` holds a line feed and an escape character gives a record and a message that
   contain both raw; after the change neither does, and a test per site asserts it.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **Escape the text of the key server** (`code-review-validation.adoc` § VS-10).
   `HttpJwksLoader` logs `result.getErrorMessage()` as it is, at the initial load (TokenSheriff-203) and in the refresh cycle.
   With cleartext HTTP allowed, `HttpJwksLoaderConfig` logs the advertised `jwks_uri` in full, which the loader elsewhere keeps
   out of the log. Sanitize the two messages; drop or reduce the URI in the warning.
   Done-when: at `04ecda64` a broken status line puts control characters into TokenSheriff-203; after the change the record holds
   none, and no record holds the query of an advertised URI.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
3. **Turn the guard test round** (`test-review-validation.adoc` § TB-4).
   `LogRecordSanitizationGuardTest` decides by a list of names what remote text is, so `issuer`, `azp`, `clientId`,
   `audienceList` and `getErrorMessage` pass. Require the sanitizer or an `EXEMPT` entry with a reason for every argument that is
   not a constant, number, enum or configured value. Also report `sanitize(a) + b`, an exception as first argument, arguments
   handed on as an array, and a call the scanner cannot parse. A hit in the token pipeline classes gets the smallest change.
   Done-when: the new guard fails on the tree of `04ecda64` at the sites of deliverables 1, 2 and 4 and passes after the change;
   a test of the guard shows each of the four blind spots as a finding.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-security
   - Persona: module-tester
4. **No claim values at DEBUG or TRACE** (`code-review-validation.adoc` § VS-34).
   `ExpirationValidator` logs the token content at DEBUG, `TokenClaimValidator` at TRACE, and the two Keycloak mappers log the
   whole payload map. The turned-round guard scans DEBUG and TRACE calls, so these sites cannot wait. Log the token type and at
   most the sanitized claim names; do not exempt them.
   Done-when: at `04ecda64` a custom claim value appears in DEBUG and TRACE records of a validation; after the change a captured
   log at the lowest level holds no claim value.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
   - Persona: implementer
5. **One deadline for the whole exchange** (`code-review-validation.adoc` § VS-1, VS-33).
   `HttpJwksLoader` fetches with `getBlocking()` at the initial load, in the refresh cycle and for an unknown `kid`; the read
   timeout ends at the response headers. A stalled body keeps the refresh thread forever: no further request, `maxStaleness`
   never fires, a withdrawn key stays trusted. At the first load the status stays `LOADING` and no refresh is ever scheduled.
   Bound each exchange, discovery included, cancel it on expiry and count it as a failed load. The client back channel has such
   a deadline (`BackChannelHttp`, `EXCHANGE_DEADLINE_EXCEEDED`). Derive the bound from the existing timeouts; no new setting.
   Also judge staleness without waiting for a cycle to end, if the deadline alone leaves a gap.
   Done-when: a test with a server that sends headers and then stalls fails at `04ecda64` for the initial load and for a
   refresh; after the change the loader leaves `LOADING`, fetches again and reports the staleness it is configured for.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-http, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
6. **Closing one loader does not stop another** (`code-review-validation.adoc` § VS-4).
   `HttpJwksLoaderConfig.build()` creates the refresh executor and marks it as owned; `withIssuerIdentifier` copies share both.
   The first `close()` shuts the executor down for every loader of that configuration, and the others stay `OK` without ever
   refreshing again. Let each loader create and own its executor when the caller supplied none; a caller's executor is never
   shut down (holds at `04ecda64`). Say in the Javadoc what a shared configuration means.
   Done-when: at `04ecda64` two validators from one `HttpJwksLoaderConfig`, the first closed, give a second that sends no
   further request; after the change it keeps refreshing, and closing both leaves no refresh thread.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-dev-java:junit-core
   - Persona: implementer
7. **An answer without content is a failure that is visible** (`code-review-validation.adoc` § VS-18, VS-19).
   A 204 from the JWKS server is a success without content: the loader installs nothing and writes no record, at the initial
   load and in the refresh cycle. `HttpWellKnownResolver` caches the same answer of the discovery endpoint for 15 minutes,
   reports `OK` and does not ask again. Log the existing load-failure records with a fixed text, and treat a success without a
   document as `UNAVAILABLE` and uncached.
   Done-when: at `04ecda64` a 204 from the JWKS server leaves no WARN or ERROR record and a 204 from discovery is served again
   from the cache; after the change the first writes a record and the second is requested again.
   - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
8. **Settings and initialisation say what they do** (`code-review-validation.adoc` § VS-20, VS-31;
   `test-review-validation.adoc` § TB-15).
   `refreshIntervalSeconds(0)` switches the refresh off for good, while the Javadoc reads as "no caching": state the effect and
   log one WARN in `build()` for an HTTP source. A second `initJWKSLoader` call replaces the event counter although it is
   otherwise ignored, and `null` is not refused: check for `null` and assign only when the call wins the initialisation.
   Assert the defaults of 600 seconds (refresh) and 15 minutes (discovery lifetime), which no test pins.
   Done-when: at `04ecda64` a second call with another counter moves the events to it, `null` returns a future and a zero
   interval warns nothing; after the change the first counter stays, `null` throws and one WARN names the effect.
   - Skills: pm-dev-java:javadoc, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
   - Persona: implementer
9. **Redirects and hostile answers are tested, and the documents name the tests** (`code-review-validation.adoc` § VS-28;
   `test-review-validation.adoc` § TB-8).
   No discovery or JWKS test redirects, and the commons documents name redirect, oversized and slow modes of
   `WellKnownDispatcher` and `JwksResolveDispatcher` that do not exist. A redirect to another origin is refused only by the
   default of the HTTP library. Add one test per endpoint with a second counting server, set the redirect policy in the code if
   the library lets the module do so, and correct the tables. Correct every statement that the validation side has no exchange
   deadline (transport specification, commons threat model and requirements, threat model row D4, validation architecture).
   Done-when: a redirect test per endpoint shows that the second server gets no request (holds at `04ecda64`; the tests are
   new); every test class or mode the two commons tables name exists.
   - Skills: pm-dev-java-cui:cui-http-testing, pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: module-tester
10. **One builder builds one issuer, with one key source** (`code-review-validation.adoc` § VS-3;
    `test-review-validation.adoc` § TB-1).
    `IssuerConfig.build()` stores the loader it creates in the builder, so a second `build()` keeps the first key source: a token
    of issuer B signed by issuer A is accepted. Refuse a second `build()` and more than one key source on one builder.
    Add a wired test with two issuers, two keys and two key ids, for the access token, ID token, logout token and signature-only
    entry: each issuer accepts its own key only. Rename the case in `WiredNegativePathAttackTest` that the threat model calls
    cross-issuer substitution to what it tests, and point the threat model at the new test.
    Done-when: at `04ecda64` a second `build()` on one builder succeeds and keeps the first keys; after the change it throws. The
    cross-issuer test holds at `04ecda64` and fails when a key lookup also searches another issuer's keys.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
11. **Inputs of the builder are copied and checked** (`code-review-validation.adoc` § VS-14;
    `security-review.adoc` § SX-6; `test-review-validation.adoc` § TB-3).
    `expectedAudience(Set)` and `expectedClientId(Set)` keep the caller's set: a later `expectedAudience(String)` grows it, and
    `Set.of` fails. A blank audience is accepted, a `null` entry gives an exception without message. `clockSkewSeconds` has no
    upper bound: `60000` accepts a token expired for hours. Copy the sets, refuse blank and `null` entries with a message, and
    write one WARN for a skew above 300 seconds. Add tests for the four untested start-up rules: no audience without the opt-out,
    blank issuer identifier, negative skew, negative token age.
    Done-when: at `04ecda64` the caller's set changes, a blank audience builds and a skew of 60000 writes nothing; after the
    change none of the three happens. The four rule tests hold at `04ecda64` and each fails when its check is removed.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
    - Persona: implementer
12. **A validator that cannot be built leaves nothing behind** (`code-review-validation.adoc` § VS-6, VS-7;
    `test-review-validation.adoc` § TB-9).
    The constructor of `TokenValidator` starts all key loading first; a later step (an unknown algorithm name) throws and the
    refresh threads run on. Two enabled configurations with one issuer identifier are accepted and only the last one counts.
    Run what can throw before loading starts, or close the loaders on failure; refuse a duplicate identifier by name.
    The concurrency tests of `IssuerConfigCache` use one issuer name for all holders and end their race inside the constructor:
    give the issuers distinct names, add a case with loading issuers and many threads, remove only tests whose property another
    test asserts.
    Done-when: at `04ecda64` a failed construction leaves a `jwks-refresh` thread and a duplicate identifier builds; after the
    change no thread stays and the duplicate is refused at start.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: implementer
13. **Key sets from a file or a string are not limited to 8 KB** (`code-review-validation.adoc` § VS-8).
    `JwksLoaderFactory` builds these loaders with a default `ParserConfig` (8 KB payload limit), which the `ParserConfig` of the
    validator never reaches, although `security-settings.adoc` says it does. Use the 256 KB bound of HTTP key sets for these
    loaders and correct the document.
    Done-when: at `04ecda64` a key set of 10 KB given as a string ends in loader status `ERROR`; after the change it loads.
    - Skills: pm-dev-java:java-core, pm-documents:ref-asciidoc
    - Persona: implementer
14. **Waiting for a loading issuer is bounded and reported correctly** (`code-review-validation.adoc` § VS-17;
    `security-review.adoc` § SD-1).
    TokenSheriff-206 has two placeholders and gets the issuer only, so it names the issuer as the error. A token nobody has
    verified makes its thread wait 5 seconds while the issuer loads, with no limit on waiters. Pass the sanitized cause and then
    the issuer, and let the tests check the rendered text. Limit the waiters per issuer by a fixed number and refuse above it at
    once, with the refusal a timeout gives today. Describe the wait in threat model row D4, and state that a caller on an event
    loop must not validate there.
    Done-when: at `04ecda64` the record ends in `for issuer: %s` and any number of callers waits; after the change the record
    names both values and a caller above the limit is refused without waiting, while another issuer's token validates.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
    - Persona: implementer
15. **Translated and special-purpose addresses are blocked** (`code-review-validation.adoc` § VS-12;
    `test-review-validation.adoc` § TB-2).
    `EgressPolicy` allows NAT64 (`64:ff9b::/96`), 6to4 (`2002::/16`) and IPv4-compatible forms of internal addresses, and
    `192.0.0.0/24`, `198.18.0.0/15`, `240.0.0.0/4` and `168.63.129.16`. Check the embedded IPv4 address with the same rules and
    add the ranges and the single address. No test covers multicast, `::`, a unique-local address with loopback allowed or a
    public IPv6 address: add those four; `::` is the one that reaches a loopback service.
    Done-when: at `04ecda64` the NAT64 form of `169.254.169.254`, `::127.0.0.1` and `192.0.0.192` pass; after the change they are
    refused. The four new cases hold at `04ecda64` and each fails when its check is removed or loosened.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: security-expert
16. **The proxy case is written down** (`security-review.adoc` § SD-6).
    With a proxy for the Java process the proxy resolves the name, so a host that the application cannot resolve passes the
    policy and is fetched. The comment in `EgressPolicy` says such a host reaches no internal resource. Correct the comment, add
    the case to the residual risks of the commons threat model and to COMMONS-3: with a proxy, the proxy filters the targets.
    No new setting.
    Done-when: at `04ecda64` no commons document mentions an outbound proxy; after the change both places state the limit and the
    comment no longer claims that an unresolvable host is harmless.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:javadoc
    - Persona: documenter
17. **Configuration objects compare and print what they hold** (`code-review-validation.adoc` § VS-21, VS-22).
    `HttpJwksLoaderConfig` leaves endpoint, TLS settings, egress policy and parser configuration out of `equals`; `EgressPolicy`
    leaves the host allow-list out of `equals` and `toString`, so an open policy looks like the secure default. Include them.
    `WellKnownConfig` accepts `wellKnownUrl` and `wellKnownUri` with different values and the URI wins: refuse the second call.
    Done-when: at `04ecda64` two configurations for different hosts are equal and the second call is silently accepted; after the
    change they differ, the text of a policy names its allowed hosts, and the contradiction throws.
    - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-testing
    - Persona: implementer
18. **Settings are tested up to the place where they act** (`test-review-validation.adoc` § TB-5, TB-6, TB-7).
    (a) The discovery issuer check is tested with another host only: add the near misses (other or longer path, other case, two
    trailing slashes) and let the trailing-slash test assert the status. (b) `tlsVersions(...)` is only checked for a non-null
    result: assert the protocols of the context, for both configurations, and the time limits through the getters. (c) A
    `ParserConfig` can be dropped on the way to discovery and JWKS parsing: use a small string limit, serve a document above it,
    assert refusal and event count, and repair the "oversized" test that fails for a missing `jwks_uri`.
    Done-when: the new tests hold at `04ecda64`; each fails when `issuersMatch` accepts a prefix, a TLS setter does nothing or
    the parser configuration is not handed on.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
    - Persona: module-tester
19. **A relaxed check leaves a WARN at start** (`security-review.adoc` § SX-5).
    `audienceValidationDisabled(true)`, `allowLoopbackEgress(true)` and an allow-listed host write nothing above DEBUG, while a
    disabled hostname check warns. Write one WARN per issuer and setting when the configuration is built, and remove the WARN for
    a missing audience in `TokenClaimValidator`, which `build()` makes unreachable.
    Done-when: at `04ecda64` an issuer with the audience check off and an allow-list naming a metadata address logs no WARN;
    after the change one record names the issuer and each setting.
    - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
    - Persona: implementer
20. **Every quick-start sample sets an audience** (`documentation-review.adoc` § DV-1).
    `IssuerConfig.build()` refuses an issuer without `expectedAudience` or the opt-out. Samples without either stand in
    `token-sheriff-validation/README.adoc`, `doc/usage-guide.adoc`, `doc/developing.adoc`, `multi-issuer-setup.adoc` and
    `roles-groups-mapping.adoc` below the module. The YAML sample of the Quarkus module README has no `expected-audience`, and the
    properties sample of `quarkus-integration.adoc` has neither that nor `enabled=true`, so the issuer is ignored.
    Add the settings; do not use `audienceValidationDisabled(true)`. Hold the core samples as compiled test code and let a test
    compare each document block with it (GitHub shows an `include::` as a link, so the text stays in the document).
    Done-when: at `04ecda64` the basic sample of the module README throws "expectedAudience must be non-empty"; after the change
    the compiled samples build, the comparison fails when a block and its source differ, and both Quarkus samples carry
    `enabled` and `expected-audience`.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation, pm-dev-java:junit-core
    - Persona: documenter
21. **The multi-provider sample does not swallow a broken issuer** (`documentation-review.adoc` § DV-16).
    `addProviderFromDiscovery` in `openid-discovery.adoc` catches every `Exception` around `build()` and logs a warning, so a
    wrong configuration starts an application without that provider. Remove the `try` and `catch`: `build()` needs no network.
    Done-when: at `04ecda64` the sample catches `Exception`; after the change it lets the exception reach the caller.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
22. **The reload sample closes the old validator** (`code-review-validation.adoc` § VS-26).
    `reloadIssuers()` in `multi-issuer-setup.adoc` overwrites the field, so every old validator keeps its refresh threads. Close
    the previous validator after the switch, say when that is safe for calls still running, and build a new `IssuerConfig` with a
    new loader configuration for each validator.
    Done-when: at `04ecda64` the sample never calls `close()`; after the change it does, and the text states the two rules.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:java-core
    - Persona: documenter
23. **The API reference shows what exists** (`code-review-validation.adoc` § VS-25).
    `api-reference.adoc` lists `getAudience()` as `Optional<List<String>>`, `getExpirationTime()`, `getIssuedAtTime()` and
    `List<String> getGroups()`; the code has other names and types, and two samples assign `getGroups()` to a `List`. The builder
    lists omit the settings that weaken or tighten a check. Replace copied signatures by links to the Javadoc and keep a table of
    settings with default and risk, for `IssuerConfig` and `HttpJwksLoaderConfig`.
    Done-when: at `04ecda64` the groups sample of the usage guide does not compile; after the change it does, and every public
    setter of the two builders is in the table.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
24. **The Keycloak FAQ quotes what the library sends** (`documentation-review.adoc` § DV-27).
    The page shows a `WWW-Authenticate` header without its realm and description and no status, error texts such as "Invalid
    issuer" and "Token expired" that the library does not write, and names a release "v1.0+" that does not exist. Copy header and
    messages from the code, add the log identifiers and their level, and drop the version.
    Done-when: at `04ecda64` two quoted texts occur in no main source; after the change every quoted text does.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
25. **The Keycloak roles mapper runs** (`code-review-validation.adoc` § VS-5; `documentation-review.adoc` § DV-15).
    `TokenBuilder.extractClaims` asks a mapper only for claims that are present. `KeycloakDefaultRolesMapper` is registered for
    `roles` and reads `realm_access`, so a standard Keycloak token gives no roles. Let a mapper name its source claim through a
    default method on `ClaimMapper`; do not run all mappers for absent claims, which would break mappers that throw then.
    Correct the samples for nested roles (they call a mapper that reads nothing) and the `wids` sample, which maps a JSON array
    with `StringSplitterMapper` and refuses every such token: use `JsonCollectionMapper`.
    Done-when: a validation of a token holding `realm_access.roles` and no `roles` claim, with the mapper switched on, gives an
    empty role list at `04ecda64` and the realm roles after the change; the documented samples run the same way.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-quarkus, pm-dev-java:javadoc, pm-documents:ref-asciidoc
    - Persona: implementer
26. **Replacing a standard mapper is announced** (`security-review.adoc` § SX-12).
    A custom mapper for `exp`, `aud`, `nbf`, `iss` or another standard claim replaces the standard one by name, for the Quarkus
    extension for all issuers, and nothing above DEBUG says that a standard mapper was replaced. Write one WARN per replaced
    claim and state the rule in `roles-groups-mapping.adoc`.
    Done-when: at `04ecda64` a mapper for `aud` changes what the audience check reads with no WARN; after the change a WARN names
    the claim and the issuer.
    - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging
    - Persona: implementer
27. **Claim values are taken strictly** (`code-review-validation.adoc` § VS-11, VS-16, VS-30).
    `aud` uses `JsonCollectionMapper`, which turns a number into text, so `12345` matches the audience `"12345"`: accept a string
    or an array of strings only. `ScopeMapper` fails on a `null` entry of a `scope` array and leaves `"read write"` as one scope:
    drop `null` and split entries at spaces. `OffsetDateTimeMapper` calls `longValue()`, so `"nbf": 1e64` reads as 1970: refuse a
    number that does not fit a `long` as malformed.
    Done-when: at `04ecda64` a numeric `aud` matches, `["read", null]` is refused and `nbf` 1e64 passes; after the change the
    first and third are refused and the second gives the scope `read`.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
28. **Statements that do not match the code** (`code-review-validation.adoc` § VS-29).
    The `classpath:` example of `IssuerConfig` fails and the file is read in `build()`, not at the first key access: remove the
    example rather than adding the prefix. `HttpJwksLoader` says rejections are logged with message and cause. TokenSheriff-116
    says the loader returns empty results, but `build()` throws. The groups mapper "optionally" strips the slash. The mapper
    package claims all mappers handle `null`, and its list is incomplete. `TokenValidatorMonitor` promises microseconds and
    averages. `BaseTokenContent` lists a non-subtype.
    RFC 7519 wording: the Javadoc of `IssuerConfig` (claim-sub-optional, field and builder), `ClaimName`, `TokenContent` and the
    text of TokenSheriff-131 say RFC 7519 requires claims. The RFC makes them optional; the library requires them, and for `sub`
    the sources are OpenID Connect Core section 2 (ID token) and RFC 9068 section 2.2 (access token). This part is the only one
    that edits the `IssuerConfig` Javadoc, the TokenSheriff-131 text and its catalogue row in `doc/LogMessages.adoc`; the DV-28
    plan of the token pipeline workstream edits only the other documents under `doc/`.
    Done-when: at `04ecda64` the Javadoc of `IssuerConfig` says RFC 7519 section 4.1.2 requires `sub`; after the change no Java
    source of the module says RFC 7519 requires a claim, and each other statement listed is corrected or removed.
    - Skills: pm-dev-java:javadoc, pm-dev-java-cui:cui-logging
    - Persona: documenter
29. **Three small Javadoc errors** (`test-review-validation.adoc` § TB-20).
    `HttpJwksLoader` names an `initFuture` compare-and-set, while the field is plain and guarded by a lock. `JwkKey` names RSA and
    EC as the only key types, although the record also holds OKP keys. `Jwks.isEmpty` is described as checking for keys.
    Done-when: the three statements say what the code does; no production behaviour changes.
    - Skills: pm-dev-java:javadoc
    - Persona: documenter
30. **Text forms without credentials and claims** (`code-review-validation.adoc` § VS-9).
    The three request records use the generated `toString`, which prints the token and the `Authorization` and `DPoP` headers:
    print the token length and the header names. `AccessTokenContent` and `IdTokenContent` print all claims: leave them out, as
    `SignatureVerifiedToken` does, and keep the threat model statement about `toString()` true.
    Done-when: at `04ecda64` the text of a request record contains the token and that of a content class a claim value; after the
    change neither does.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
31. **Record type and log level agree** (`documentation-review.adoc` § DV-21).
    VALIDATION-7.1 asks for ERROR on failures and INFO on success; the code logs WARN and DEBUG. TokenSheriff-200 is listed under
    ERROR and `TokenSignatureValidator` logs it with `LOGGER.warn`, so an alert on ERROR never fires. State the levels in use in
    the requirement, move the record to the WARN class with the next free number, retire the old one in the catalogue and correct
    "validate validation" in its text. `TokenSignatureValidatorTest` changes with it.
    Done-when: at `04ecda64` a record listed under ERROR is logged at WARN; after the change record class, catalogue range and
    call level agree, and VALIDATION-7.1 names the levels used.
    - Skills: pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc
    - Persona: implementer
32. **A refusal by a custom rule is logged and counted** (`code-review-validation.adoc` § VS-15).
    `AccessTokenValidationPipeline` calls `rule.validate` unguarded, at the first validation and on a cache hit. TokenSheriff-159
    has no user and `CUSTOM_RULE_REJECTED` is never incremented, although the catalogue and the threat model promise both. Catch,
    log TokenSheriff-159 with sanitized text, count the event type of the exception and rethrow.
    Done-when: at `04ecda64` a refusing rule leaves the counter at zero and no record, on both paths; after the change each
    refusal gives one record and one count.
    - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
    - Persona: implementer
33. **Request values and claim lists do not change after construction** (`code-review-validation.adoc` § VS-13).
    `IdTokenRequest` and `RefreshTokenRequest` copy the header map but not the value lists, `ClaimValue.forList` keeps the
    caller's list, only `AccessTokenRequest` ignores the case of header names, and of `DPoP` and `dpop` it keeps the last only.
    Use one normalising deep copy for the three records, merge the values of names that differ in case, and copy the list.
    Done-when: at `04ecda64` a later change of the caller's list shows inside, and the two spellings leave one value; after the
    change neither happens, and a request with two DPoP values is refused.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
34. **The scope, role and group helpers agree** (`code-review-validation.adoc` § VS-23).
    Without the claim, `providesScopes(List.of())` is `false` while `determineMissingScopes` returns nothing missing, and the
    debug variant logs no missing value. Treat an absent claim as an empty list in all three methods, for roles and groups too.
    Done-when: at `04ecda64` the two methods disagree for an empty list and an absent claim; after the change they agree and the
    debug variant names the missing values.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: implementer

Done-when for part A (deliverables 1 to 4): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved, and the pull request names every finding id.

Done-when for part B (deliverables 5 to 9): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved, and the pull request names every finding id.

Done-when for part C (deliverables 10 to 14): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; the open new-code Sonar findings of the pull request are read at the head (`unknown`
for a failed read, never `0`); every review comment is answered and resolved; the pull request names every finding id
above.

Done-when for part D (deliverables 15 to 19): the Maven build of `token-sheriff-validation` and of the modules that
depend on it passes, including the integration tests (they run against local hosts and use the loopback and allow-list
settings); the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never
`0`); every review comment is answered and resolved; the pull request names every finding id above.

Done-when for part E (deliverables 20 to 24): the Maven build of `token-sheriff-validation` passes with the new sample
test; the documents render; the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed
read, never `0`); every review comment is answered and resolved; the pull request names every finding id above.

Done-when for part F (deliverables 25 to 27): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the Keycloak integration tests; the open new-code Sonar findings are read at the head (`unknown` for a
failed read, never `0`); every review comment is answered and resolved, and the pull request names every finding id.

Done-when for part G (deliverables 28 to 29): the Maven build of `token-sheriff-validation` and its dependent modules
passes; the open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review
comment is answered and resolved, and the pull request names every finding id.

Done-when for part H (deliverables 30 to 31): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved, and the pull request names every finding id.

Done-when for part I (deliverables 32 to 34): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; the open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved, and the pull request names every finding id.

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
- Part E: Behaviour a consumer can notice: none is expected, the part changes documents and tests. If production code
  must change, name it in the pull request and the inbox message.
- Part F: No new dependency or setting. The default method on `ClaimMapper` is new public API: name it and give it a
  requirement id.
- Part G: Behaviour a consumer can notice: only the text of two log messages. Name it in the pull request and the inbox
  message.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main` as a whole; four are partly done.
- cui-http is 3.4 on `main` since #1088 (it was 3.2 when the spec was written); the cui-http epic sent a notice of the
  release. The library now cleans and bounds the failure text of the transport (`HttpHandler.sanitizeForMessage`, used
  by the adapter's failure records and by `HttpResult.getErrorMessage()`), a cancel ends the request on any redirect
  hop, `HttpAdapter.withDeadline` and a `Duration` form of each `*Blocking` method bound a whole exchange, and
  `redirectPolicy` is on the handler builder (deliverable 9).
- Refuted, deliverable 2: `HttpJwksLoader` (line 539) still passes `getErrorMessage()` on without sanitising it
  itself, but with cui-http 3.4 the text of the key server no longer arrives raw. Its Done-when ("a broken status line
  puts control characters into TokenSheriff-203") describes `04ecda64` and may hold already: test it first. Sanitising
  in the loader is then a second line of defence; the complete text stays on `getCause()`, so a record that logs the
  cause must still sanitise it. The warning with the full `jwks_uri` is still open.
- Deliverable 5 (VS-1, VS-33): use the deadline of cui-http 3.4 (`getBlocking(Duration)` or
  `HttpAdapter.withDeadline`) and build none of your own. The bound is still derived from the existing timeouts, with
  no new setting.
- Deliverable 1 is partly done: the `typ` refusal of `TokenHeaderValidator` is sanitised since #1069. Still raw: the
  message of the `alg` exception (line 233), the messages for a missing `kid` (lines 258 to 275) and the `kid` and
  `alg` messages of `TokenSignatureValidator`.
- Refuted, deliverable 11, partly done: the setters copy the caller's set since #1073 (`IssuerConfig` lines 698 and
  907), a `null` entry is refused with a message since #1078, and blank values are refused in the lists per kind of
  token. Left: blank values in `expectedAudience` alone and in `expectedClientId`, the WARN for a large clock skew,
  and the tests of the rules. `IssuerConfigTokenKindTest` (lines 298 and 299) pins that a blank `expectedAudience`
  alone still builds; refusing it changes that test.
- Refuted, deliverables 11 and 12: a missing audience and a missing identifier are tested (`BffConfigRefusalBootTest`
  line 87, `IssuerConfigTest` line 247); a negative skew and a negative token age have no test of `IssuerConfig`.
  `IssuerConfigCacheTest` (lines 308 to 317) loads three enabled configurations with one issuer identifier and changes
  with a rule against that.
- Deliverable 19 is partly done: the records 174 and 176 warn of a shared audience and of a kind of token that is not
  checked. `audienceValidationDisabled` alone, loopback egress and an allowed host still log nothing. The WARN numbers
  174 to 176 are taken; the next free one is 177.
- Deliverable 20: the keep-off rule for `validateTokenType` and the section `expected-token-type` is history, because
  PLAN-22 of `client-framework-aspects` landed as #1069. The fragment at `security-settings.adoc` line 307 sits in
  that section and may be needed.
- Refuted, deliverable 25: the Quarkus mapper beans have no wrapper. `KeycloakRolesMapperBean` (lines 66 and 67)
  returns the mapper of the library itself, and `ClaimMapperRegistry` (line 85) registers that instance, so a default
  method on `ClaimMapper` reaches `TokenBuilder` unchanged. The mapper directory of the Quarkus extension in Expected
  Surface needs no change.
- From the closing of `client-framework-aspects` (2026-12-27), with deliverable 11: an `IssuerConfig` with a `null`
  entry in `claimMappers` fails in `Map.copyOf` without a message. Refuse it with a message that names the entry, as
  the other `null` entries are.
- `token-sheriff-validation` is Java 21 again (`pom.xml` lines 25 and 26): no unnamed variable `_` and no newer API.
  `BackChannelHttp` (line 603) of the client uses `catch (TimeoutException _)`; do not copy that form.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done as a whole.
- Numbers taken: WARN 177 (the next free one is 178) and VALIDATION-11.3 to 11.6. The heading of the WARN section in
  `doc/LogMessages.adoc` (line 53) still says 100-176; the plan that lands first corrects it.
- Deliverable 3: `DpopSchemeRule.refuse` (lines 121 to 123), new with #1094, logs a parameter named `reason`. The
  inverted guard will report it: exempt it with a reason or rename it (added to Expected Surface).
- Deliverable 24: `BearerTokenResponseFactory` now writes problem documents and a DPoP challenge; `keycloak.adoc` line 179
  is the place to read.
- Refuted, deliverable 28: #1094 removed the classpath example. Left in `IssuerConfig` are lines 263, 920, 1238 and 1279.
- Deliverables 20 and 23: a sample must be exact now. An unknown key, a quoted name segment, a boolean other than `true`
  or `false`, two key sources, or an audience beside `audience-validation-disabled` stops the start.
- Deliverable 33: `DpopSchemeRule` reads the first `Authorization` value. Merging header names of different case must
  keep that value deterministic.
- Deliverable 32: the calls of the rules are at lines 198 and 297 of `AccessTokenValidationPipeline`.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.


Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- Numbers taken: VALIDATION-10.6 (#1100). The heading of the WARN section in `doc/LogMessages.adoc` still says 100-176.
- #1100 changed `TokenSignatureValidator.validateSignature` (it returns the algorithm name), `TokenBuilder` and `IdTokenContent`
  (a third constructor, `getSignatureAlgorithm()`). The wrong log level of the signature record is still there (from line 212).
- `TokenBuilder.createIdToken(DecodedJwt)` has test callers only; remove it if this plan changes the class.
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

## Claim Labels

- OBSERVED: `issuerNotFound` passes `issuer` raw to the record and into the message — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfigCache.java` (line 312)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigCache.java:313 passes the raw issuer to WARN.NO_ISSUER_CONFIG and :317 puts it into the exception message
- OBSERVED: the audience validator puts claim names and audiences raw into records and messages — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/AudienceValidator.java`
  § the refusal paths (lines 113 to 187)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AudienceValidator.java:113 (claim names), 132 (azp), 145/149, 169/173 and 183/187 put audiences raw into records and messages
- OBSERVED: the guard matches argument names against a fixed set and scans TRACE and DEBUG calls too — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/LogRecordSanitizationGuardTest.java` (lines 62 to 73)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: LogRecordSanitizationGuardTest.java:62-64 has a fixed REMOTE_TEXT_NAMES set; the LOGGER_CALL regex at 72-73 includes trace and debug
- OBSERVED: the initial load logs the server's error message raw — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java` (line 539)
  - verdict: contradicted | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 2). Read: HttpJwksLoader.java:539 passes getErrorMessage unsanitized, but HEAD runs cui-http 3.4, whose adapter cleans and bounds transport text (ETagAwareHttpAdapter.failureText)
- OBSERVED: the expiry check logs the token object at DEBUG — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/ExpirationValidator.java` (line 69)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ExpirationValidator.java:69 logs the token object at DEBUG
- HYPOTHESIS: the forged line, the control characters and the array hand-over in the parser occur as the report says; not
  repeated — confirm/refute with the tests of deliverables 1 to 3, written first (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: By reading: raw issuer at IssuerConfigCache.java:313/317; array hand-over at NonValidatingJwtParser.java:508 and JweDecryptor.java:274. No test was run
- Verify-first clause (part A): write the inverted guard first and take its hits as the work list; a hit not named here is fixed too.
- OBSERVED: the refresh cycle blocks on `getBlocking()` with no time limit — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java`
  § `runRefreshCycle` (line 1692)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoader.java:1692 calls getBlocking() with no time limit inside runRefreshCycle (starts at 1660)
- OBSERVED: the refresh starts after the blocking first load, `close()` shuts down an owned executor — same file (526, 1990)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoader.java:526 blocking first load, 530-532 then startBackgroundRefresh; close() calls shutdownNow on an owned executor at 1990-1991
- OBSERVED: the executor is created in `build()` and marked as owned — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpJwksLoaderConfig.java`
  § `build` (lines 1135 to 1146)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoaderConfig.java:1135-1146 creates the executor in build() and sets executorOwned = true
- OBSERVED: a success without content returns `false` before anything is logged, and the event counter is assigned before the
  lock without a null check — read at the loader § `installKeysAndPublishOk` (line 1159), § `initJWKSLoader` (line 426)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoader.java:1162 returns false before any log when newJwks is null; :426 assigns securityEventCounter before the lock with no null check
- OBSERVED: the resolver caches a success with an empty document with status `OK` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpWellKnownResolver.java`
  § `loadDiscovery` (lines 241 to 256)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpWellKnownResolver.java:241-256 rejects only a present document with empty issuer; an empty document is cached with status OK
- HYPOTHESIS: the stall ends refresh and first load as the report's probes say; they were not repeated — confirm/refute with
  the stall tests of deliverable 5, written first (verify-at-outline)
  - verdict: unverifiable | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a stall test. HttpJwksLoader.java:526/1692 and HttpWellKnownResolver.java:241 call getBlocking with no deadline
- HYPOTHESIS: cancelling the asynchronous exchange of `cui-http` ends a stalled body read — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java` (verify-at-outline)
  - verdict: unverifiable | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a stall test; BackChannelHttp.java:599-612 cancels its own JDK future on expiry
- HYPOTHESIS: the redirect policy can be set from this module without a change of `cui-http` — confirm/refute at
  `HttpJwksLoaderConfig` § `getHttpHandler` (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: cui-http 3.4 HttpHandlerBuilder has redirectPolicy(RedirectPolicy); the module owns that builder in HttpJwksLoaderConfig.java, and no code uses the method yet
- Verify-first clause (part B): write the stall test first; if the exchange already ends at `04ecda64`, keep only the documents of it.
- OBSERVED: the created loader is stored in the builder field `jwksLoader` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java`
  § `createJwksLoaderIfNeeded` (lines 1078 to 1093)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfig.java:1608-1621 stores the created loader in the builder field
- OBSERVED: the set setters keep the caller's set, and `clockSkewSeconds` refuses negative values only — read at the same file
  § `expectedAudience` (lines 510 to 532) and `clockSkewSeconds` (line 719)
  - verdict: contradicted | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 11). Read: the setters copy into a LinkedHashSet (IssuerConfig.java:698, 907); clockSkewSeconds (1044) refuses only negative values
- OBSERVED: the cache, which starts loading, is created before the signature templates — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/TokenValidator.java`
  § the constructor (lines 293 to 307)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidator.java:293 creates IssuerConfigCache before the SignatureTemplateManager loop at 303-333
- OBSERVED: enabled configurations are stored by issuer with `put` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfigCache.java`
  § the constructor (lines 114 to 123)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigCache.java:117 enabledConfigs.put(issuer, config) inside the constructor loop 114-139
- OBSERVED: the wait is the constant 5 seconds and TokenSheriff-206 gets one argument — read at the same file
  § `awaitLoadingConfig` (lines 221 to 247)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigCache.java:60 LOADING_WAIT_SECONDS = 5; :244 passes only the issuer to JWKS_LOAD_EXECUTION_FAILED, id 206, which has two placeholders
- OBSERVED: file and in-memory loaders are built without a parser configuration — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/JwksLoaderFactory.java`
  § `createFileLoader`, `createInMemoryLoader` (lines 87 to 109)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwksLoaderFactory.java:87-109 builds the file and in-memory JWKSKeyLoader without a parserConfig
- HYPOTHESIS: no test reaches the four start-up rules, and no shipped or test configuration has two enabled issuers with one
  identifier — confirm/refute across the module tests and integration tests (verify-at-outline)
  - verdict: contradicted | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 11, 12). Read: BffConfigRefusalBootTest.java:87 and IssuerConfigTest.java:247 reach two of the rules; IssuerConfigCacheTest.java:308-317 loads three enabled configs with one test issuer
- Verify-first clause (part C): write the two-issuer builder test first; if the second `build()` already refuses, drop that part.
- OBSERVED: the IPv4 check covers shared address space, "this network" and broadcast and unwraps no translated form — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/EgressPolicy.java`
  § `rejectIfBlocked`, `isBlockedIpv4Range` (lines 166 to 210)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EgressPolicy.java:166-210 covers 100.64/10, 0/8 and 255.255.255.255 and unwraps no translated address form
- OBSERVED: `allowedHosts` and `resolver` are excluded from `equals` and `toString` — read at the same file § the class
  fields (lines 81 to 108)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EgressPolicy.java:104-109 excludes allowedHosts and resolver from toString and equals
- OBSERVED: the test's blocked list has no multicast address and no `::` — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/transport/EgressPolicyTest.java`
  § the blocked cases (lines 56 to 69)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EgressPolicyTest.java:57-68 blocked list has no multicast address and no ::, and no other case in the transport tests adds one
- OBSERVED: six fields are excluded from `equals` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpJwksLoaderConfig.java`
  § the field annotations (lines 153 to 239)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoaderConfig.java has six EqualsAndHashCode.Exclude fields, at lines 153, 162, 176, 220, 230 and 239
- OBSERVED: both well-known setters write the endpoint and nothing checks exclusivity — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/WellKnownConfig.java`
  § `wellKnownUrl`, `wellKnownUri` (lines 245 to 263)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WellKnownConfig.java:245-263 both setters write wellKnownEndpoint; build() at 342 checks only verifyHostname against sslContext
- OBSERVED: the missing-audience WARN sits in the claim validator — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenClaimValidator.java`
  § the constructor (lines 97 to 100)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Moved to TokenClaimValidator.java:114-117 in the constructor; it now fires when the audience of either token kind is empty and validation is not disabled
- HYPOTHESIS: the listed addresses pass as the report's probe says; it was not repeated — confirm/refute with the new test
  cases written first (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: By reading EgressPolicy.java:166-210: no check covers NAT64, 6to4, IPv4-compatible forms, 192.0.0/24, 198.18/15, 240/4 or 168.63.129.16
- HYPOTHESIS: `IssuerConfig.build()` can name the egress relaxations only with a new accessor on `EgressPolicy` — confirm/refute
  at `EgressPolicy` and `IssuerConfig` § `build` (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EgressPolicy.java:103-115; HttpJwksLoaderConfig.java:231
- Verify-first clause (part D): add the address cases first; drop any range that is already refused and say so.
- OBSERVED: the basic sample sets no audience — read at `token-sheriff-validation/README.adoc` § the usage sample (line 29)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-validation/README.adoc:55-58 builds the issuer with identifier and jwksContent only, no audience
- OBSERVED: the Quarkus YAML samples set `enabled` and no `expected-audience` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc` § the YAML samples (lines 119 to 153)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: README.adoc of the validation extension:119-153
- OBSERVED: the properties sample has neither `enabled` nor `expected-audience` — read at
  `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc` § `Configuration` (lines 43 to 48)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: quarkus-integration.adoc:43-48 sets issuer-identifier and jwks.http.url only, neither enabled nor expected-audience
- OBSERVED: the helper catches `Exception` around `build()` — read at
  `token-sheriff-validation/doc/configuration/openid-discovery.adoc` § `addProviderFromDiscovery` (line 346)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: openid-discovery.adoc:346 catches Exception around build() in addProviderFromDiscovery
- OBSERVED: the reload sample overwrites the validator without `close()` — read at
  `token-sheriff-validation/doc/configuration/multi-issuer-setup.adoc` § `Dynamic Issuer Loading` (lines 108 to 123)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: multi-issuer-setup.adoc:108-123 reloadIssuers assigns a new validator to the field and never calls close()
- OBSERVED: the reference lists `List<String> getGroups()` and `getExpirationTime()` — read at
  `token-sheriff-validation/doc/api-reference.adoc` § `AccessTokenContent` (lines 90 to 99)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: api-reference.adoc:94 lists getExpirationTime() and :99 List<String> getGroups(); AccessTokenContent.java:129 returns Set<String>
- OBSERVED: the FAQ names "v1.0+", "Invalid issuer" and "Token expired" — read at `doc/validation/faq/keycloak.adoc`
  § `Alternative: Token-Sheriff Default Mappers` (lines 187 to 225)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/faq/keycloak.adoc:189 says v1.0+, :220 Invalid issuer and :223 Token expired
- HYPOTHESIS: further sample blocks without an audience exist beyond the listed files — confirm/refute with a search for
  `IssuerConfig.builder` over all documents (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: security-settings.adoc:307-312 is a fragment only; UnitTesting.adoc:147
- HYPOTHESIS: the root `README.md` and the discovery samples already set an audience — confirm/refute at those files
  (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: README.md:102, 157; openid-discovery.adoc:21, 307, 340
- Verify-first clause (part E): compile the samples first; a sample that fails for a further reason is fixed too and named.
- OBSERVED: mappers are asked only for present claims, and custom mappers replace standard ones with `putAll` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/TokenBuilder.java`
  § `extractClaims` (line 171), § the constructor (line 89)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenBuilder.java:101 putAll replaces standard mappers; extractClaims at 174-176 looks up mappers only for claims present in the token
- OBSERVED: `ClaimMapper` has one method, `map` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/mapper/ClaimMapper.java` (line 63)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClaimMapper.java:50-63 declares the single method map
- OBSERVED: the collection mapper renders every entry with `toString` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/mapper/JsonCollectionMapper.java`
  § `map` (lines 48 to 66)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JsonCollectionMapper.java:52-60 turns every list entry (nulls dropped) and every single value into text with toString
- OBSERVED: the date mapper takes `longValue()` of a number — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/mapper/OffsetDateTimeMapper.java`
  (line 55)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: OffsetDateTimeMapper.java:55 long epochSeconds = numberValue.longValue()
- HYPOTHESIS: the Quarkus mapper beans must hand the source claim through their wrapper — confirm/refute at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/mapper/`
  (verify-at-outline)
  - verdict: contradicted | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 25). Read: KeycloakRolesMapperBean.getMapper returns the library mapper itself; ClaimMapperRegistry.java:85
- Verify-first clause (part F): write the end-to-end test with the Keycloak layout first; if roles already arrive, drop that part.
- OBSERVED: the Javadoc says RFC 7519 section 4.1.2 requires `sub` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` (lines 167 and 605)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Now at IssuerConfig.java:263 and 920
- OBSERVED: the text of TokenSheriff-131 says the same — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java` (line 325)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JWTValidationLogMessages.java:324-325; LogMessages.adoc:88
- OBSERVED: the `classpath:` example stands in the builder Javadoc — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` (line 925)
  - verdict: contradicted | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 28). Read: #1094 removed the classpath example; IssuerConfig.java:1249-1251
- OBSERVED: `JwkKey` says RSA and EC — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/JwkKey.java` (line 32)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwkKey.java:32 says it supports both RSA and EC key types
- OBSERVED: `isEmpty` says it checks for keys — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/Jwks.java` (line 49)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Jwks.java:49 isEmpty Javadoc says it checks if this JWKS contains any keys
- HYPOTHESIS: no test compares the catalogue row of TokenSheriff-131 with the template, so the two can change in two pull
  requests — confirm/refute in the architecture and log message tests (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Statement stands at 3d3ae043
- Verify-first clause (part G): check each statement against the current tree first and drop what an earlier plan has already corrected.
- OBSERVED: the three request records override no `toString` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/context/AccessTokenRequest.java` (line 50)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenRequest.java:50, IdTokenRequest.java:41 and RefreshTokenRequest.java:41 are records with no toString override
- OBSERVED: the content classes generate their text with the superclass included — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/AccessTokenContent.java` (line 61)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenContent.java:61 and IdTokenContent.java:61 carry ToString(callSuper = true)
- OBSERVED: the signature validator logs the ERROR record with `LOGGER.warn` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenSignatureValidator.java`
  § the four calls (lines 191 to 225)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSignatureValidator.java from line 212: ERROR.SIGNATURE_VALIDATION_FAILED still logged with LOGGER.warn
- OBSERVED: VALIDATION-7.1 asks for ERROR and INFO — read at `doc/validation/requirements.adoc` § `VALIDATION-7.1`
  (lines 346 to 355)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: requirements.adoc:347-356
- OBSERVED: the signature validator test expects the ERROR record at level WARN — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenSignatureValidatorTest.java`
  (line 130)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSignatureValidatorTest.java:129-130 asserts the ERROR record id at TestLogLevel.WARN
- HYPOTHESIS: no other record is logged at a level that differs from its class — confirm/refute over the log calls of the module
  (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: All record log calls in module main match their class except TokenSignatureValidator.java:191-225; records passed to helpers are WARN records
- Verify-first clause (part H): print one request record and one content object first; if no credential or claim shows, drop that part.
- OBSERVED: both rule calls are unguarded — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
  § `validate` (lines 192 and 288)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenValidationPipeline.java:197-198, 296-297
- OBSERVED: the record for a rule refusal is defined and has no other user — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java`
  § `CUSTOM_RULE_REJECTED` (line 462)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JWTValidationLogMessages.java:462 is unused
- OBSERVED: the ID token request copies the map only — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/context/IdTokenRequest.java`
  § the compact constructor (line 53)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IdTokenRequest.java:53 httpHeaders = Map.copyOf(httpHeaders) copies the map but not the value lists
- OBSERVED: the three helper methods handle an absent claim differently — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/AccessTokenContent.java`
  (lines 263 to 281)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenContent.java:263-281: two helpers return false for an absent claim without listing values, the third returns all expected values
- HYPOTHESIS: the DPoP validator refuses a request with two DPoP values once both are kept — confirm/refute at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/DpopProofValidator.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 150d7497 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:198-201; the scheme rule runs first at 146
- Verify-first clause (part I): write the test with a refusing rule first; if the counter already moves, drop that part.

## Expected Surface

- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfigCache.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpJwksLoaderConfig.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/mapper/`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/` (parser hits of the guard)
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/LogRecordSanitizationGuardTest.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/IssuerConfigCacheTest.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/validator/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/http/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/domain/claim/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/HttpWellKnownResolver.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/TransportLogMessages.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/transport/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/test/dispatcher/`
- OBSERVED: `doc/commons/`
- OBSERVED: `doc/validation/architecture.adoc`
- OBSERVED: `doc/validation/threat-model.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/TokenValidator.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/JwksLoaderFactory.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/`
- OBSERVED: `token-sheriff-validation/doc/configuration/security-settings.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/EgressPolicy.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/WellKnownConfig.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenClaimValidator.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoaderIssuerTest.java`
- OBSERVED: `doc/commons/threat-model.adoc`
- OBSERVED: `doc/commons/requirements.adoc`
- OBSERVED: `token-sheriff-validation/README.adoc`
- OBSERVED: `token-sheriff-validation/doc/usage-guide.adoc`
- OBSERVED: `token-sheriff-validation/doc/developing.adoc`
- OBSERVED: `token-sheriff-validation/doc/api-reference.adoc`
- OBSERVED: `token-sheriff-validation/doc/configuration/`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/util/` (home of the sample test)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc`
- OBSERVED: `doc/validation/faq/keycloak.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/TokenBuilder.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/mapper/` (wrappers of the two Keycloak mappers)
- OBSERVED: `token-sheriff-validation/doc/configuration/roles-groups-mapping.adoc`
- OBSERVED: `token-sheriff-validation/doc/configuration/multi-issuer-setup.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/metrics/TokenValidatorMonitor.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/JwkKey.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/Jwks.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/context/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenSignatureValidator.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/domain/`
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/ClaimValue.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/AccessTokenContent.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwe/JweDecryptor.java` (deliverable 3: `report()` hands its log arguments on as an array, line 274, with a raw `e.getMessage()` at lines 225 and 229)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/DpopSchemeRule.java` (deliverable 3: exempt or rename the logged parameter)

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part B follows part A; part C follows part A; part D follows parts B and C; part F follows
  parts A and E; part G follows parts D and F; part H follows part A; part I follows part H. The order of the
  deliverables keeps this.
- Overlaps with (part A): part H of this plan, part B of this plan, part C of this plan and part F of this plan, all
  after this part. The token pipeline workstream may change the validators and the parser.
- Adjacent to (part A): SA-1 / PLAN-22 of `client-framework-aspects`, which changes
  `TokenHeaderValidator.validateTokenType` and `expected-token-type`; keep off that method and rebase on it if it lands
  first.
- Order (part B): after part A of this plan.
- Sequencing (part B): that plan changes the log calls of `HttpJwksLoader` and `HttpJwksLoaderConfig` and turns the log
  guard round.
- Overlaps with (part B): part D of this plan, PLAN-08 (part E), part C of this plan
- Adjacent to (part B): the key parsing and JWE classes of the token pipeline workstream (`jwks/key`, `jwks/parser` and
  the key installation in `HttpJwksLoader`), which that workstream changes; not adjacent to PLAN-22 of
  `client-framework-aspects`.
- Order (part C): after part A of this plan.
- Sequencing (part C): that plan changes `IssuerConfigCache` and turns the log guard round.
- Overlaps with (part C): part D of this plan (`IssuerConfig`), part B of this plan (documents, tests)
- Adjacent to (part C): SA-1 / PLAN-22 of `client-framework-aspects`, which changes the Javadoc of `expectedTokenType`
  in `IssuerConfig` and the `typ` check; keep off both. The DPoP replay effect of a large skew belongs to the token
  pipeline workstream.
- Order (part D): after part B of this plan and part C of this plan.
- Sequencing (part D): the first changes `HttpJwksLoaderConfig`, the second `IssuerConfig.build()`; this part edits
  both.
- Overlaps with (part D): PLAN-08 (part E), PLAN-08 (part C), part G of this plan
- Adjacent to (part D): PLAN-22 of `client-framework-aspects`, which changes the DEBUG line about `typ` in
  `TokenClaimValidator`; only the audience WARN of that class is changed here. The Quarkus `IssuerConfigResolver` is not
  changed.
- Overlaps with (part E): part F of this plan (`multi-issuer-setup.adoc`, `roles-groups-mapping.adoc`, the FAQ), which
  comes after this part; part B of this plan may touch `openid-discovery.adoc`. Other workstreams change the two Quarkus
  documents and the FAQ (RFC 7519 wording, reflection registration).
- Adjacent to (part E): SA-1 / PLAN-22 of `client-framework-aspects`, which changes `security-settings.adoc` around
  `expected-token-type`; do not edit that section.
- Order (part F): after part A of this plan and part E of this plan.
- Sequencing (part F): the first changes the log line of the Keycloak roles mapper, the second the same two
  configuration documents.
- Overlaps with (part F): part G of this plan (mapper package), after this part. The token pipeline workstream changes
  `TokenBuilder` and the date mapping (an `exp` near the largest date) as well.
- Adjacent to (part F): SA-1 / PLAN-22 of `client-framework-aspects`; no change to `TokenHeaderValidator` or
  `expected-token-type` here.
- Order (part G): after part D of this plan and part F of this plan.
- Sequencing (part G): the first is the last plan to change `IssuerConfig`, the second changes the mappers the package
  text describes.
- Overlaps with (part G): the other parts of this topic area in the classes listed. The DV-28 plan of the token pipeline
  workstream shares no Java file with this part.
- Adjacent to (part G): SA-1 / PLAN-22 of `client-framework-aspects`, which changes the Javadoc of `expectedTokenType`
  in `IssuerConfig`; leave that part as that plan left it.
- Order (part H): after part A of this plan.
- Sequencing (part H): that plan changes `TokenSignatureValidator` and turns the log guard round first.
- Overlaps with (part H): part I of this plan (request records, content classes) and PLAN-08 (part E) (log catalogue),
  both after this part.
- Adjacent to (part H): SA-1 / PLAN-22 of `client-framework-aspects`, which changes the validation requirements and the
  threat model in other sections.
- Order (part I): after part H of this plan.
- Sequencing (part I): that plan changes the text form of the request records and of `AccessTokenContent` first.
- Overlaps with (part I): part F of this plan in the test tree only; the token pipeline workstream changes the access
  token pipeline and its cache as well.
- Adjacent to (part I): SA-1 / PLAN-22 of `client-framework-aspects`; no change to `TokenHeaderValidator` or
  `expected-token-type` here.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-04-validation-key-loading-and-configuration.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
