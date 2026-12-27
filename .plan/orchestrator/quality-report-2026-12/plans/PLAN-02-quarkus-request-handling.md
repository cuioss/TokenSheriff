# PLAN-02: Validation extension for Quarkus: build enforcement, configuration and request handling

epic: quality-report-2026-12
workstream: WS-04

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 25 deliverables in 8 parts, one part per topic. Each part names the findings of the quality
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

The validation extension for Quarkus lets `@BearerAuth` go unenforced, turns a wrong setting into a switched-off check,
validates one request twice and answers refusals in more than one format. This plan closes the findings of the runtime
code of the extension: build enforcement, configuration, the access log, the request token with DPoP, cookie mode and
the rejection response, with the integration specs of DPoP and of the access log.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 3: The build fails when `@BearerAuth` would not be enforced (QK-2).** A `@BearerAuth`
  annotation in an application either protects the methods it stands for or stops the build. Today it can be ignored
  without a message, and the endpoint answers every caller. Scope: Closes QK-2 and SC-3 of the quality report of
  December 2026: annotations that no interceptor ever runs for. It does not change what the interceptor does when it
  runs (that is part F of this plan). QK-1 and QK-5 are left out because #1054 closed them.
- **Part B, deliverables 4 to 6: The access log writes safe values and never fails a request (QK-4).** A caller cannot
  forge, split or suppress an entry of the access log, and the filter never turns an answer into an error. The client
  address is the one Quarkus computed, and path matching costs bounded time. Scope: Closes QK-4, QK-7, QK-8, QK-9 and
  SD-4 of the quality report of December 2026: the custom access log filter of the validation extension for Quarkus. It
  leaves every other finding of that extension to other plans.
- **Part C, deliverable 7: Access-log tests that see the entry and send hostile input.** The access-log tests do not
  notice when a path without a leading slash is no longer logged, their negative cases fail only through an incomplete
  mock, and none sends hostile input. This part makes them assert the entry, on top of the fixed filter. Scope: TQ-12 of
  the quality report of December 2026. Tests only. The defects of the filter (QK-4, QK-7, QK-8, QK-9, SD-4) are fixed by
  part B of this plan, not here.
- **Part D, deliverables 8 to 12: A wrong setting stops the application instead of switching a check off (QK-3).**
  ADR-0026 promises that a security setting applies or stops the application. After this part that holds for mistyped
  booleans, doubled key sources, empty or contradictory lists, unreadable issuer names and misspelt keys, and the
  samples can be read. Scope: Closes QK-3, QK-10, QK-11, QK-12, SX-3 and DV-13 of the quality report of December 2026:
  how the validation extension for Quarkus reads its configuration. DV-14 is left out because #1055 closed it. The
  switches of the client and BFF extensions (BF-1) belong to another workstream.
- **Part E, deliverables 13 to 15: DPoP and client specs that cannot pass on a defect.** Two DPoP negative cases pass
  without the check they name, client specs skip themselves or count a crash as a refusal, and the README promises
  certificate validation the tests switch off. This part makes each spec fail for its own reason. Scope: TQ-4, TQ-17,
  TQ-18 and TQ-19 of the quality report of December 2026. Tests and test documents only; no production class changes.
  The bearer-endpoint and provider specs are in another plan.
- **Part F, deliverables 16 to 18: One validation per request and the DPoP authorization scheme (SA-3, SA-4).** A
  request is validated once, and the interceptor and every producer see the same token or the same refusal. A bound
  token is accepted in the form RFC 9449 defines and refused in the form it forbids, and the `htu` limit is closed or
  documented. Scope: Closes SA-3, SA-4 and QK-13 of the quality report of December 2026: how the extension validates the
  token of a request and what it does with DPoP. The challenge of the problem-detail mapper (QK-14) and the body of
  rejections (DV-7, QK-31) are part H of this plan. The client side gap (CF-11) belongs to another workstream.
- **Part G, deliverables 19 to 22: Cookie mode is protected and the injected identity says what it is (SC-1).** A token
  from a cookie is not accepted for a cross-site or ambiguous request. `JsonWebToken` and `Principal` can both be
  injected, never throw for an anonymous caller, and the documents say whose identity they carry. Scope: Closes SC-1,
  SC-5, QK-15, QK-16 and SX-10 of the quality report of December 2026: the token cookie, and what `JsonWebToken` and
  `Principal` give an application. SC-4 belongs to PLAN-10 (part L). SX-4 has the same subject as SC-1 and is not owned
  by this spec.
- **Part H, deliverables 23 to 25: Rejection responses have one documented format (DV-7).** `@BearerAuth`,
  `BearerTokenResult.createErrorResponse()` and the exception mapper answer a refused request with the body, the
  challenge and the cache headers the documents promise, also in an application without a JSON provider. Scope: Closes
  DV-7, QK-31 and QK-14 of the quality report of December 2026: what a caller gets when the extension refuses a request.
  It changes no decision about what is refused. The DPoP challenge is added by part F of this plan.

## Deliverables

1. **An annotation that reaches no intercepted method fails the build** (QK-2, `code-review-quarkus.adoc` § QK-2).
   The interceptor runs only where ArC finds a binding on the bean. The report names these cases as not enforced: the
   annotation on an abstract interface method (for example a REST contract declared as interface); class level on a base
   class whose bean subclasses do not repeat it; a base method that the bean overrides without repeating it; a private method
   when `quarkus.arc.fail-on-intercepted-private-method=false`. Default methods of interfaces and inherited, not overridden
   methods are enforced and must stay allowed. Fail augmentation with a message that names the element, the bean and the fix.
   Where a subclass repeats a base annotation, or another method path enforces it, the build passes.
   Done-when: at `04ecda64` an application with each listed case builds; after the change a booted or build-step test refuses
   each, and a control application with the enforced shapes builds and refuses a request without a token.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-core
   - Persona: security-expert
2. **An annotated class that is no bean fails the build** (SC-3, `security-review.adoc` § SC-3).
   A JAX-RS sub-resource locator may return an object it creates with `new`. It is no CDI bean, so `@BearerAuth` on it is
   ignored and the method answers 200 without a token. `isBeanClassCandidate` counts every concrete class that is not vetoed
   as a bean. Compare the classes that carry `@BearerAuth` with the beans ArC really registered and fail for a class that is
   none. Abstract classes and interfaces fall under deliverable 1.
   Done-when: at `04ecda64` a test application with such a sub-resource builds; after the change it is refused, and the same
   class registered as a bean builds and answers 401 without a token.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi
   - Persona: implementer
3. **The documents say where the annotation works** (QK-2, SC-3).
   State in the Javadoc of `BearerAuth` and in the README section about it which placements are enforced, which fail the
   build, and that a sub-resource has to be a bean. Amend ADR-0024, whose consequences say that requirements on a superclass
   are silently not applied, and record the build rule in `doc/validation/requirements.adoc`.
   Done-when: the four texts describe the same cases as the tests of deliverables 1 and 2.
   - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
   - Persona: documenter
4. **Logged values are sanitised, bounded and placed in one pass** (QK-4, `code-review-quarkus.adoc` § QK-4).
   `CustomAccessLogFilter.formatLogEntry` puts the decoded path, the client address and the `User-Agent` into the pattern
   as they are, so an encoded line break in the URL starts a second log line with text of the caller's choice. It also
   replaces the placeholders one after the other, so a path holding the text of a later placeholder is expanded again.
   Render each of these values with `ErrorTextSanitizer` (`COMMONS-14`), limit their length, and replace all placeholders
   in one pass over the configured pattern.
   Done-when: at `04ecda64` a path with an encoded line break writes two lines and a path holding a placeholder is expanded;
   after the change tests with line breaks, other control characters and placeholder text in each value pass.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java-cui:cui-testing
   - Persona: security-expert
5. **The client address comes from the connection, and the filter fails nothing** (QK-7, QK-8, `code-review-quarkus.adoc`).
   `ClientIpExtractor` reads 13 raw request headers and prefers them to the remote address, so `quarkus.http.proxy.*` does not
   protect the entry, although its Javadoc says so (QK-8). A header made only of commas makes `split(",")[0]` throw, the
   exception leaves the response filter, and the request is missing from the log (QK-7). Use
   `HttpServerRequest.remoteAddress()` only, which already carries the forwarding headers of trusted proxies; remove the header
   reading, or, if the operator wants vendor headers, keep one header name as a setting **without a default**. In both cases
   catch every failure at the boundary of the filter, log it once, and leave the response unchanged. Describe in the
   configuration reference which proxy settings put the client's address into the entry.
   **Ask the operator** before building: drop vendor headers (recommended) or add the header setting.
   Done-when: at `04ecda64` a forged `X-Forwarded-For` of a direct client is logged and `X-Forwarded-For: ,` throws; after the
   change the entry shows the remote address, and a test shows that a failing entry leaves status and body as they were.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
   - Persona: implementer
6. **Path patterns match every path in bounded time** (QK-9 `code-review-quarkus.adoc`, SD-4 `security-review.adoc`).
   `globToRegex` turns `**` into `.*` without `Pattern.DOTALL`, so with the include pattern `/jwt/**` a path with an encoded
   line break is not logged (QK-9). Several wildcards in one pattern backtrack badly on a long path that does not match,
   and the path is chosen by the caller and not cut (SD-4). Use a matcher that steps back at most once per wildcard, or
   compare segment by segment, match line breaks like any other character, and cut the path at a fixed length before matching.
   State the limit in the configuration reference.
   Done-when: at `04ecda64` the include pattern misses a path with a line break; after the change that test passes, a test
   with a long non-matching path and several wildcards stays within a time limit, and the existing pattern tests pass.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
   - Persona: implementer
7. **Assert the entry, and send hostile input** (`test-review-session-quarkus.adoc` § TQ-12).
   `CustomAccessLogFilterTest.shouldMatchIncludePatternsWithoutLeadingSlash` asserts only that nothing is thrown: assert the log
   record. Give the negative cases complete mocks and assert that no record is written. Add one table of hostile header values and
   paths (a header of commas, `For=` in another letter case, an encoded line break, a placeholder text in the path), with only the
   rows the tests of part B of this plan do not already cover, and assert what the fixed filter writes.
   Done-when: removing the step that adds the missing slash fails a test, and logging every request fails the negative cases by an
   assertion, not by an exception of a mock.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
8. **Booleans accept `true` and `false` only** (QK-3, `code-review-quarkus.adoc` § QK-3).
   Booleans are read with `getOptionalValue(name, Boolean.class)`, which turns `ture`, `enabled` or a quoted `"true"` into
   `false`. That switches `jwks.http.verify-hostname`, `dpop.required` or `dpop.enabled` to the unsafe side. Move the strict
   parsing of `configureInitialLoadRetry` into `ConfigValueParser` and use it for every boolean of the extension: issuer
   settings, `sheriff.token.retry.enabled`, the two Keycloak mappers, `report-external-validator`, `disclose-issuer` and
   `cui.http.access-log.filter.enabled`. The error names the property.
   Done-when: at `04ecda64` `dpop.required=ture` starts with DPoP not required; after the change tests with a mistyped and a
   quoted value fail startup for every boolean, and the tests of valid values pass.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
9. **One key source per issuer and per decryption** (QK-10, `code-review-quarkus.adoc` § QK-10; same as DV-12).
   Only `jwks.http.url` with `jwks.http.well-known-url` is refused. An HTTP source wins over `jwks.file-path` or
   `jwks.content`, a file wins over content, and nothing is logged. For JWE, `decryption-key-path` with `keystore-path` loads
   both and the keystore key replaces the default. Refuse every combination of more than one source, with an error that names
   the properties (also multi-key `decryption-keys.*` against a single-key source), and test each pair.
   Done-when: at `04ecda64` `jwks.http.url` with `jwks.file-path` starts and ignores the file; after the change each pair
   fails startup, and the integration-test application still starts.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: implementer
10. **Empty client id lists and contradictory audience settings are refused** (QK-11, `code-review-quarkus.adoc` § QK-11).
    `expected-client-id=,` gives an empty list and the `azp` check is skipped with a DEBUG line. `expected-audience` together
    with `audience-validation-disabled=true` is accepted, and the audience is still checked. Refuse a set `expected-client-id`
    without a usable element and the contradictory pair. Correct the Javadoc of `IssuerConfig.audienceValidationDisabled`
    ("regardless of `expectedAudience`"): in `token-sheriff-validation` only Javadoc changes, not the builder.
    Done-when: at `04ecda64` both settings start; after the change tests show the two startup errors, and the Javadoc states
    what a configured audience does.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:javadoc
    - Persona: implementer
11. **No issuer and no key is dropped without a word** (QK-12 `code-review-quarkus.adoc`, SX-3 `security-review.adoc`).
    `discoverNameSegments` cuts a name at the first dot, so `sheriff.token.issuers."idp.example".enabled` yields `"idp` and the
    issuer is ignored (QK-12). A misspelt key such as `dpop.requird` is read by nobody (SX-3). Support quoted segments with the
    name iterator of SmallRye Config, or stop startup when a name segment starts with a quote; document the allowed names.
    Refuse an unknown key below `sheriff.token.`, as the BFF extension does for its keys. A valid key that is only visible in
    its environment-variable form must not be refused. Keys a later plan adds are registered with this list.
    **Ask the operator** before building: refuse (recommended) or one WARN per unknown key.
    Done-when: at `04ecda64` a quoted issuer name and a misspelt key both start silently; after the change tests show the
    startup error (or the record) for each, every key in `JwtPropertyKeys` is accepted, and the integration stack starts.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-documents:ref-asciidoc
    - Persona: implementer
12. **Samples use file-system paths** (DV-13, `documentation-review.adoc` § DV-13).
    `jwks.file-path` is read as a file path; do not add `classpath:` support. Correct `testing-configuration.adoc` (two places),
    the extension README (also a `.pem` file, not a JWKS), the integration-test README and `application.properties`, and the
    Javadoc of `IssuerConfig` § `jwksFilePath`.
    Done-when: a search for `classpath:` in these files finds no JWKS path.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:javadoc
    - Persona: documenter
13. **DPoP negative cases** (§ TQ-4). The stale-proof and wrong-hash helpers of `security/DpopProofHelper` write the address
    without port 10443, so the address check refuses anyway. Pass the real address, add wrong-method and wrong-address cases,
    assert the security event.
    Done-when: each negative case names its own event and no helper writes a fixed foreign address.
    - Skills: pm-dev-java:junit-integration, pm-dev-java:java-security
    - Persona: integration-tester
14. **Client specs cannot pass on a defect** (§ TQ-17, § TQ-18). Two pushed-authorization specs and `ParSpecIT` skip when discovery
    loses the endpoint: assert it, and drive `ParClient` in `ParSpecIT` or delete it. The concurrency spec counts any exception
    with an engine frame as a refusal and demands no success; the production-path spec checks the refreshed ID token only if
    present. Assert type and disposition, demand a rotation (or say why not) and require the ID token.
    Done-when: an engine `NullPointerException` fails the concurrency spec; a missing endpoint fails the flow specs.
    - Skills: pm-dev-java:junit-integration
    - Persona: integration-tester
15. **The trust claim** (§ TQ-19). `IT/README.adoc` promises certificate validation; `BaseIntegrationTest` relaxes HTTPS under a
    method named for a truststore, and client specs carry accept-all trust managers.
    **Ask the operator** before building: keep the recorded choice (TC-9, non-goal) and correct README, comment and method name
    (default), or use `RefreshEngineSupport.chainValidatingSslContext()` in all client specs and delete the copies.
    Done-when: no document or comment of the module claims validation where every certificate is accepted.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-integration
    - Persona: integration-tester
16. **One validation per request** (SA-3, `security-review.adoc` § SA-3).
    The `@BearerAuth` interceptor validates and drops the result; the producers of `JsonWebToken`, `Principal` and
    `BearerTokenResult` validate the same request again. With a DPoP-bound token the second run is refused as a replay, so a
    method behind `@BearerAuth` sees an empty `JsonWebToken`. Keep the validated token, or the refusal, in a request-scoped
    holder that the interceptor and all producers use, and apply each caller's scopes, roles and groups to the held token.
    Then remove the texts that say "call `get()` once" and "do not combine with `@BearerAuth`" for that reason: Javadoc of
    `BearerAuth`, `BearerToken` and `BearerTokenProducer`, parent README, the build message of the
    processor. The same texts in the BFF integrator guide are removed by PLAN-10 (part L), not here. The rule not to keep a result beyond its request stays.
    Done-when: at `04ecda64` a `@BearerAuth` method reading `JsonWebToken` with a bound token sees no subject; after the change
    an integration test of that README pattern sees the subject, a nested `@BearerAuth` bean call succeeds, one request counts
    one replay check, and two requests with one proof still refuse the second.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security, pm-dev-java:junit-integration
    - Persona: security-expert
17. **The `DPoP` scheme is read and bearer use of a bound token is refused** (SA-4, `security-review.adoc` § SA-4).
    Only the `Bearer` scheme is read, so a request with `Authorization: DPoP <token>` and a valid proof gets "no token given",
    while the same bound token sent as `Bearer` is accepted. Read both schemes. With `DPoP`, require a bound token and a proof,
    and refuse when DPoP is not configured for the issuer. With `Bearer`, refuse a bound token when DPoP is on for the issuer.
    A 401 carries `WWW-Authenticate: DPoP` with the accepted algorithms where the issuer set allows DPoP. A token read from a
    cookie has no scheme and is not judged by it. Change `DpopSpecIT` to the standard form and add the refused forms. Record the
    behaviour as an amendment of VALIDATION-8.7 or the next free requirement id. The rule may need
    `token-sheriff-validation` (`BearerCredentials`, the pipeline); keep the `typ` check of `TokenHeaderValidator` untouched.
    **Ask the operator** before building: (a) judge the scheme in the library, so every consumer of the pipeline refuses a bound
    token sent as `Bearer`, or only in the extension; (b) refuse at once (recommended) or keep the present form behind a setting.
    Done-when: at `04ecda64` the `DPoP` scheme is answered "no token given"; after the change it is accepted, the `Bearer` form of
    a bound token is refused for a DPoP issuer, and a plain bearer token is accepted as before.
    - Skills: pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:junit-integration
    - Persona: security-expert
18. **`htu` can be compared with an origin the server knows** (QK-13, `code-review-quarkus.adoc` § QK-13).
    `resolveRequestUri` returns `absoluteURI()`, whose host the client chooses, so a fresh proof and token captured at one
    server pass at another when the path matches. Add an optional setting for the public origin (or allowed hosts) and compare
    `htu` with it; without the setting the present comparison stays. Document the proxy settings DPoP needs behind a TLS proxy
    and add the limit to threat-model row `DP5`. The new key gets a requirement id and is registered as a known key.
    Done-when: after the change a proof for another host with a forged `Host` header is refused when the setting is set, the
    same request is accepted without it, and `DP5` and the configuration reference state both.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-security, pm-documents:ref-asciidoc
    - Persona: implementer
19. **The cookie gets the protection the header does not need** (SC-1, `security-review.adoc` § SC-1).
    With `sheriff.token.token.header=Cookie` a `POST` of a foreign site with the victim's cookie is accepted, the first of two
    cookies of the name wins, and the default name `Bearer` has no `__Host-` prefix. When the token came from the cookie and the
    method is not safe (other than GET, HEAD, OPTIONS, TRACE), require `Sec-Fetch-Site: same-origin` or an `Origin` that matches
    the application's origin, else refuse. Refuse a request that holds the cookie name twice. Warn at startup when the name has
    no `__Host-` prefix, and make a prefixed name the default. Refuse with an existing status of `BearerTokenStatus`. State the
    conditions (`__Host-`, `Secure`, `HttpOnly`, `SameSite`) in the compatibility document and in the security reference, whose
    "CSRF out of scope" is wrong for this mode, and add a threat-model row.
    **Ask the operator** before building: change the default cookie name (recommended) and refuse cross-site requests without
    an opt-out (recommended).
    Done-when: at `04ecda64` a cross-site `POST` with the cookie is accepted and a doubled cookie takes the first; after the
    change tests refuse both, accept the same-origin `POST` and the cross-site `GET`, and the `Authorization` path is unchanged.
    - Skills: pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc
    - Persona: security-expert
20. **`Principal` can be injected** (SC-5, `security-review.adoc` § SC-5).
    The producers of `JsonWebToken` and `Principal` both match `Principal`, so `@Inject Principal` stops the build; limit the
    first with `@Typed(JsonWebToken.class)`. What the two types name in a BFF application (SC-4) is decided and built by
    PLAN-10 (part L), not here.
    Done-when: at `04ecda64` an application injecting both types does not build; after the change a boot test injects both.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:java-security
    - Persona: security-expert
21. **The injected token behaves as `JsonWebToken` promises** (QK-15, QK-16, `code-review-quarkus.adoc`).
    `EmptyJsonWebToken` does not override `getExpirationTime()` and `getIssuedAtTime()`, so for an anonymous caller both throw a
    `NullPointerException` where the documents say `null` (QK-15). Return `0`, describe that, and test every method of the
    interface. `getClaim` returns boolean, number and object claims as text, so `Boolean v = jwt.getClaim("email_verified")`
    throws `ClassCastException` (QK-16). Return the JSON value for claims without a known type, or state the difference in the
    Javadoc and in the compatibility document, whose row says "typed conversion".
    **Ask the operator** before building: JSON values (recommended, changes returned types) or the documented limit.
    Done-when: at `04ecda64` the two time methods throw on the empty token; after the change the tests call all methods, and a
    test with a boolean, a number and an object claim shows what the documents state.
    - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:junit-core
    - Persona: implementer
22. **`getName()` is not presented as a user key** (SX-10, `security-review.adoc` § SX-10).
    `getName()` returns `upn`, then `preferred_username`, then `sub`; the user may change the second. Say in the parent README,
    the project README and the Javadoc of `JsonWebTokenAdapter` to key data by issuer and `sub` and to use `getName()` for
    display only, and mark threat-model row `E9` as partly mitigated.
    Done-when: the three texts and row `E9` say this.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:javadoc
    - Persona: documenter
23. **Rejections are problem documents, and the status table is true** (DV-7, `documentation-review.adoc` § DV-7).
    `COMMONS-11` demands `application/problem+json` at every HTTP edge, "validation rejection responses included", but
    `BearerTokenResponseFactory` sends `application/json` with `{valid, message}`. The message "Bearer token validation failed or
    token not present" is also sent for a missing scope, role or group. The table of `error-model.adoc` differs from the mapper:
    a transport failure is always 502, never 503, there is no 400, and there is a 500. Render the rejections as problem
    documents from constant strings, give the missing right its own message, and correct the table to what the code does.
    **Ask the operator** before building: problem documents (recommended) or a written limit of `COMMONS-11`.
    Done-when: at `04ecda64` a refused `@BearerAuth` call is `application/json`; after the decision a test asserts the content
    type and members that `COMMONS-11` and `error-model.adoc` state, for missing token, invalid token and missing right.
    - Skills: pm-dev-java:java-quarkus, pm-documents:ref-asciidoc, pm-dev-java:junit-integration
    - Persona: implementer
24. **The answer needs no JSON provider** (QK-31, `code-review-quarkus.adoc` § QK-31).
    The entity of a rejection is a Java object. In an application without a JSON provider for JAX-RS the writer is missing, and
    the caller gets a 500 or a 401 without challenge. Write the body as a finished JSON string, escaping what is not constant,
    and remove the reflection registration of `ErrorEntity` in the processor.
    Done-when: after the change a booted test of an application without a JSON provider gets the documented status, challenge
    and body from `@BearerAuth`; the same test at `04ecda64` does not.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-core
    - Persona: implementer
25. **The mapper's 401 carries the challenge** (QK-14, `code-review-quarkus.adoc` § QK-14).
    `ProblemDetailExceptionMapper` answers a `TokenValidationException` with 401 and neither `WWW-Authenticate` nor cache
    headers, unlike the factory. Send the `invalid_token` challenge and the same cache headers, and assert them in
    `ProblemDetailMappingIT`.
    Done-when: at `04ecda64` the mapper's 401 has no `WWW-Authenticate`; after the change unit and integration test assert the
    challenge and `Cache-Control: no-store`.
    - Skills: pm-dev-java:java-quarkus, pm-dev-java:junit-integration
    - Persona: implementer

Done-when for part A (deliverables 1 to 3): the build of the changed and dependent modules passes, the integration tests
run where the change can reach them, the Sonar read at the head shows no open new-code finding (a failed read is
`unknown`, never `0`), every review comment is answered and resolved, and the PR names every finding id.

Done-when for part B (deliverables 4 to 6): the build of the changed and dependent modules passes, the integration tests
run where the change can reach them, the Sonar read at the head shows no open new-code finding (a failed read is
`unknown`, never `0`), every review comment is answered and resolved, and the PR names every finding id.

Done-when for part C (deliverable 7): the runtime module build passes, the pull request's open new-code Sonar findings
are read at the head (`unknown` for a failed read, never `0`), every review comment is answered and resolved, and the
pull request names TQ-12.

Done-when for part D (deliverables 8 to 12): the build of the changed and dependent modules passes, the integration
tests run where the change can reach them, the Sonar read at the head shows no open new-code finding (a failed read is
`unknown`, never `0`), every review comment is answered and resolved, and the PR names every finding id.

Done-when for part E (deliverables 13 to 15): the integration tests pass, the pull request's open new-code Sonar
findings are read at the head (`unknown` for a failed read, never `0`), every review comment is answered and resolved,
and the pull request names the closed finding ids.

Done-when for part F (deliverables 16 to 18): the build of the changed and dependent modules passes, the integration
tests run, the Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`), every
review comment is answered and resolved, and the PR names every finding id.

Done-when for part G (deliverables 19 to 22): the build of the changed and dependent modules passes, the integration
tests run, the Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`), every
review comment is answered and resolved, and the PR names every finding id.

Done-when for part H (deliverables 23 to 25): the build of the changed and dependent modules passes, the integration
tests run, the Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`), every
review comment is answered and resolved, and the PR names every finding id.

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
- Part C: A new test that shows a production defect is reported in the inbox message; this part does not fix runtime
  code.
- Part E: A spec showing that the application accepts what it should refuse is a blocker: report it, do not work around
  it.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- Deliverable 20 is done on `main` by #1087 (`2a1c4868`): `produceJsonWebToken` carries `@Typed(JsonWebToken.class)`
  (`BearerTokenProducer` line 409), and `BffInjectedTokenScopeBootTest` and `BffInjectedTokenAcceptedBootTest` inject
  `JsonWebToken` and `Principal` and start. Build nothing for it; name SC-5 as fixed by #1087 in the pull request. 24
  deliverables are left.
- Deliverable 10 is partly done: the Javadoc of `IssuerConfig` was corrected by #1073 (`dec3cdcd`); it now says that a
  configured audience list is applied all the same. Left are the two startup refusals. Refuse only `expected-audience`
  together with `audience-validation-disabled`: a list per kind of token together with it is a sanctioned combination
  since #1073 (it writes a WARN, `IssuerConfig` about lines 1420 to 1470). `IssuerConfigResolver.readCsvWithValues`
  (about lines 347 to 360) already refuses a set but empty value for the list keys of #1073 and can be reused.
- Deliverable 8 also covers the boolean `shared-token-audience-allowed` that #1073 added (`IssuerConfigResolver`,
  about lines 299 to 306).
- Deliverable 11 accepts the keys that #1073 added: `expected-access-token-audience`, `expected-id-token-audience`,
  `shared-token-audience-allowed` and `access-token-required-claims`.
- Deliverable 1: #1078 added helpers that can be reused (`isIntercepted`, `beanClassesRunningDefault`,
  `inheritsUnchanged`). Lifecycle callbacks are one more case that is never intercepted
  (`BearerAuthInterceptionReachBootTest`). ArC fills the intercepted methods only in the validation phase: read them
  from `ValidationPhaseBuildItem`, not from `BeanDiscoveryFinishedBuildItem`.
- Refuted, deliverable 3: the Javadoc of `BearerAuth` does mention default methods of an interface and overrides of
  generic methods (lines 163 to 168), but only as limits of the scope check at build time; it does not say which
  placements the interceptor enforces. Line 88 says that a class annotation covers every method of the class, which is
  too much for private methods and lifecycle callbacks.
- Deliverable 16: the texts that say to call `get()` once are in the parent `README.adoc` (line 192),
  `TokenSheriffProcessor` (line 474), `BearerToken` (lines 73 to 75), `BearerAuth` (lines 84 to 86) and
  `BearerTokenProducer` (line 102).
- Refuted, deliverable 23: integration tests do assert `valid` and `message` of refused calls (`ApiValidationSpecIT`
  lines 358 and 359, `TokenKindAudienceSpecIT`, `BffTokenKindSpecIT`), but the ones traced read the
  `ValidationResponse` of the test application, not the `ErrorEntity` of the factory. Check each before the body
  changes.
- Part F may change `token-sheriff-validation`, which is Java 21 again (#1083): no unnamed variable `_`, no newer API
  there.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.
- Handed over at the closing of `client-framework-aspects` (2026-12-27), minor, with deliverables 1 and 2, which
  change the same processor: the start check `TokenSheriffProcessor.findInjectedTokensWithoutScope` (BFF-12, added by
  #1087) does not see a `@Context JsonWebToken` or `Principal` parameter of a resource method; the security review of
  #1087 asked for it, and BFF-12 documents it as a limit. The same check reads producers and observers from
  annotations in the index with a list of annotation packages (`PLAIN_ANNOTATION_PACKAGES`); the beans ArC discovered
  (`BeanInfo.isProducerMethod()`) would replace the list and see what an annotation transformer adds. Take both if the
  file count allows, with a boot test each, or name them as left out in the pull request. `doc/bff/` is not changed by
  this plan: if BFF-12 needs a new text, say so in the landing message for PLAN-10.

## Claim Labels

- OBSERVED: the processor checks scope names and direct `BearerTokenResult` injection, and nothing checks that an
  annotation is ever intercepted — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java`
  § `validateAnnotationScopes` (lines 357-363), `validateBearerTokenResultInjection` (384-397)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java 419-425 validateAnnotationScopes, 446-459 validateBearerTokenResultInjection; bearerEndpointsWithoutScope 553-559 only lists; no step checks interception
- OBSERVED: `findScopeViolations` walks the annotations and `isBeanClassCandidate` decides what counts as a bean — same file
  (lines 459-475, 554-557)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java 521-537 findScopeViolations and 1096-1099 isBeanClassCandidate at HEAD
- OBSERVED: ADR-0024 records that requirements on a superclass of the bean are not applied — read at
  `doc/adr/0024-The_bearer-token_interceptor_reads_its_class-level_binding_from_the_bean_class_not_the_ArC_subclass.adoc`
  § Consequences
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/adr/0024 lines 69-70: requirements declared on a superclass of the bean are not applied and must be repeated
- OBSERVED: the Javadoc of `BearerAuth` mentions that the annotation is not inherited only inside the text on
  `requiredScopes`, and says nothing about interfaces or overrides — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/BearerAuth.java`
  (lines 150-160)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 3). Read: BearerAuth.java 157-158 has the not-inherited text, but 163-168 does mention interface default methods and concrete-typed overrides of generic methods
- OBSERVED: the integration application has an abstract base without annotation and annotated subclasses, a shape that must
  stay allowed — `AbstractClassLevelAuthEndpoint` and `ClassLevelAuthEndpoint` in the integration-test module
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IT endpoint AbstractClassLevelAuthEndpoint.java:33 is abstract without BearerAuth; ClassLevelAuthEndpoint.java:43-44 is an annotated subclass
- HYPOTHESIS: ArC does not intercept the four listed cases and does intercept default and inherited methods (report probe
  with the bean processor, not a full application) — confirm/refute with booted tests (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerAuthInterceptionReachBootTest.java shows default methods intercepted and lifecycle callbacks not; none of the four listed cases is tested there; needs boot tests
- HYPOTHESIS: a locator object created with `new` answers 200 (report probe) — confirm/refute with a booted test
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No test with a sub-resource created with new was found; answering 200 needs a booted test
- HYPOTHESIS: a build step can read the registered beans and their intercepted methods after bean registration —
  confirm/refute at the ArC build items used by `TokenSheriffProcessor` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: arc 4.0.2.1: BeanInfo.getInterceptedMethodsBindings is public; ArcProcessor.validate calls initialize first; processor already consumes ValidationPhaseBuildItem at line 450
- Verify-first clause (part A): write the booted cases of deliverable 1 first and let ArC say which are intercepted; refuse only what
  is shown not to run.
- OBSERVED: `formatLogEntry` chains `.replace` calls with the raw path and `User-Agent` and sanitises nothing — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/logging/CustomAccessLogFilter.java`
  § `formatLogEntry` (lines 178-193)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CustomAccessLogFilter.java 178-193 formatLogEntry chains replace calls with raw path and User-Agent; no sanitising
- OBSERVED: `**` becomes `.*`, `*` becomes `[^/]*`, the pattern is compiled without `DOTALL` and no length is limited — same
  file § `globToRegex` (lines 216-241)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CustomAccessLogFilter.java 216-241 globToRegex: double star to .*, single star to [^/]*, Pattern.compile without DOTALL at 240, no length cut
- OBSERVED: the extractor knows 13 proxy headers and takes `headerValue.split(",")[0]` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/logging/ClientIpExtractor.java`
  § `PROXY_HEADERS` (lines 59-73), line 117
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientIpExtractor.java 59-73 PROXY_HEADERS has 13 names; line 117 takes split(",")[0]; Forwarded is handled separately at 95-98
- OBSERVED: its Javadoc says the proxy trust settings limit who can set these headers — same file (lines 42-47)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientIpExtractor.java 44-47 Javadoc names quarkus.http.proxy settings as limiting who can set the headers
- OBSERVED: only the filter and the extractor's test use `ClientIpExtractor` — searched under `token-sheriff-quarkus-parent`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git grep: ClientIpExtractor used only by CustomAccessLogFilter.java:183 and ClientIpExtractorTest.java among Java sources
- HYPOTHESIS: Quarkus leaves the forwarding headers on the request and applies them to `remoteAddress()` only for trusted
  proxies — confirm/refute at `quarkus-vertx-http` § `ForwardedParser` (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: javap quarkus-vertx-http 4.0.2.1 ForwardedParser: remoteAddress rewritten only if isProxyAllowed; forwarding headers kept (only Host and trusted-proxy header touched)
- HYPOTHESIS: an exception in the response filter turns the answer into a server error (report probe) — confirm/refute with a
  test at `CustomAccessLogFilter` § `filter` (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CustomAccessLogFilter.java 101-124 has no try or catch and ClientIpExtractor.java:117 would throw on a comma-only value; the answer needs a test
- HYPOTHESIS: a long non-matching path with several wildcards costs more than linear time (report probe) — confirm/refute with
  a timed test at `CustomAccessLogFilter` § `isPathIncluded` (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CustomAccessLogFilter.java 216-241 builds a regex with repeated .* and no length cut; the running time needs a timed test
- Verify-first clause (part B): check whether an integration test or the test application relies on a forwarding header showing up in
  the access log (`application.properties` of the integration-test module enables the filter).
- OBSERVED: the leading-slash test asserts `assertDoesNotThrow` only — read at `CustomAccessLogFilterTest.java` (lines 141-169)
  under `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/logging/`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CustomAccessLogFilterTest.java 141-169 shouldMatchIncludePatternsWithoutLeadingSlash asserts only assertDoesNotThrow at 168
- HYPOTHESIS: the negative cases fail only through the incomplete mock when every request is logged, and removing the added slash
  goes unnoticed (report mutation runs, not repeated) — confirm/refute by both changes in a scratch copy (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Static trace, no mutation run: negative tests at 212, 322, 378, 407 leave request headers unmocked and assert no missing record; slash step at filter line 151 is unasserted
- HYPOTHESIS: the part depended on may remove the header reading of `ClientIpExtractor`, which makes the header rows moot —
  confirm/refute at `ClientIpExtractor` after it has merged (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ClientIpExtractor.java still reads the proxy headers at HEAD; whether part B removes that depends on work not yet done and an operator choice
- Verify-first clause (part C): read the tests that plan added first; drop rows it covers, and close the part if nothing is left.
- OBSERVED: issuer booleans are read with `Boolean.class` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/IssuerConfigResolver.java`
  § `isIssuerEnabled` (lines 186-191), DPoP (395-410), `verify-hostname` (753-756)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigResolver.java reads booleans with Boolean.class: isIssuerEnabled 209-214, DPoP 483-501, verify-hostname 842-845, and others
- OBSERVED: further boolean reads are in `RetryStrategyConfigResolver` (68), `AccessLogFilterConfigResolver` (81),
  `ObservedValidatorResolver` (240), both Keycloak mapper beans (56) and `JwksEndpointHealthCheck` (116, injected boolean)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git grep: RetryStrategyConfigResolver:68, AccessLogFilterConfigResolver:81, ObservedValidatorResolver:240, both Keycloak mapper beans:56, JwksEndpointHealthCheck:116
- OBSERVED: only the two HTTP sources are passed on together; file and content lose silently — `IssuerConfigResolver` §
  `configureJwksSource` (lines 471-522)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigResolver.java configureJwksSource 560-611: HTTP branch ignores file and content; else file path wins over content at 603-609
- OBSERVED: single key and keystore are both loaded and the keystore key becomes the default — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/jwe/JweDecryptionConfigResolver.java`
  § `resolve` (lines 76-128)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JweDecryptionConfigResolver.java resolveJweDecryptionConfig 76-128 loads both; keystore default set at 169 after 139; JweDecryptionConfig.java 149-151 last wins
- OBSERVED: `configureClientId` accepts an empty result of `splitCsv`; `configureAudience` checks no contradiction —
  `IssuerConfigResolver` (lines 254-287)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigResolver.java configureClientId 365-376 accepts an empty list; configureAudience 279-313 checks no contradiction
- OBSERVED: the Javadoc says "regardless of" the expected audience — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` (lines 139, 536-543)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 10). Read: IssuerConfig.java 139-141, 231-238, 845-853 now say a configured audience list is applied all the same; no regardless-of wording; changed by dec3cdcd
- OBSERVED: a name segment ends at the first dot — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/ConfigValueParser.java`
  § `discoverNameSegments` (lines 67-79)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ConfigValueParser.java 67-79 discoverNameSegments cuts the name at the first dot
- Verify-first clause (part D): before deliverable 11 refuses anything, collect every key read below `sheriff.token.` (runtime, deployment,
  test application, other modules); start the integration stack in all profiles to see that deliverables 9 to 11 refuse nothing there.
- OBSERVED: both DPoP helpers write the address without a port — read at `DpopProofHelper.java` (lines 103-122) under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofHelper.java 103-110 and 115-122 write https://localhost/jwt/validate without a port
- OBSERVED: the concurrency spec accepts any failure with an engine frame — read at `RefreshConcurrentRedemptionSpecIT.java`
  (lines 105-109, 186-193) under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshConcurrentRedemptionSpecIT.java 157 catches RuntimeException; assertWellFormed 186-193 accepts any failure with a production frame; no success demanded
- OBSERVED: the three pushed-authorization specs use `assumeTrue` — read at `PushedAuthorizationFlowSpecIT.java` (line 117),
  `PushedStepUpSpecIT.java` (line 160) and `ParSpecIT.java` (line 69) in the same `client/` directory
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: assumeTrue at PushedAuthorizationFlowSpecIT.java:117, PushedStepUpSpecIT.java:160 and ParSpecIT.java:69
- OBSERVED: the base class relaxes HTTPS under a validation comment — read at `BaseIntegrationTest.java` (lines 38-55) under
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BaseIntegrationTest.java 38-55: comment speaks of proper certificate validation while useRelaxedHTTPSValidation is called at 52
- HYPOTHESIS: the lost DPoP checks would leave both negative cases green (report reasoning, no run) — confirm/refute at the
  unfixed helpers (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Read only: DpopProofValidator.java 387-418 checks iat and ath before htu, and a portless htu never matches port 10443, so both cases still get 401
- Verify-first clause (part E): run the named specs at the base first; drop what already fails as described.
- OBSERVED: the interceptor calls `getBearerTokenResult`, keeps nothing and throws only on refusal — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/interceptor/BearerTokenInterceptor.java`
  § `validateBearerToken` (lines 151-171)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerTokenInterceptor.java 151-171 validateBearerToken calls getBearerTokenResult, keeps nothing and throws only on refusal
- OBSERVED: the producer is `@ApplicationScoped`; each call of `getBearerTokenResult` validates again — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenProducer.java`
  (line 108, lines 167-248); the `BearerTokenResult`, `JsonWebToken` and `Principal` producers follow at lines 374-428
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerTokenProducer.java ApplicationScoped at 109; getBearerTokenResult 169-172 validates on every call; producers at 375-385, 407-414, 431-435
- OBSERVED: a cached token still runs the DPoP check, and no DPoP validator for the issuer means `cnf` is ignored — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java` (line
  183, § `runDpopValidation` lines 302-321)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenValidationPipeline.java 188 runs DPoP on a cache hit; runDpopValidation 310-329 does nothing without a validator for the issuer
- OBSERVED: the proof validator reads the `DPoP` header and `cnf.jkt` and never the authorization scheme — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/DpopProofValidator.java` § `validate`
  (140-173)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java 140-173 validate uses the DPoP header and cnf.jkt; git grep finds no Authorization or scheme read in the dpop package
- OBSERVED: `BearerCredentials` knows the `Bearer` scheme only — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/http/BearerCredentials.java` (line 74)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerCredentials.java:74 SCHEME is Bearer only
- OBSERVED: the request URI is `absoluteURI()` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/servlet/VertxServletObjectsResolver.java`
  § `resolveRequestUri` (lines 89-93)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: VertxServletObjectsResolver.java 89-93 resolveRequestUri returns absoluteURI()
- OBSERVED: `DpopSpecIT` sends bound tokens as `Bearer` — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/DpopSpecIT.java`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopSpecIT.java sends bound tokens with BEARER_PREFIX (lines 79, 102, 124, 145, 168)
- HYPOTHESIS: the second validation of one request is refused as a replay and leaves the empty token (report probe) —
  confirm/refute with the integration test of deliverable 16 (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Read: producer revalidates, cache hit reruns DPoP, DpopProofValidator.java 355-361 refuses the same jti, producer 410-413 returns the empty token; no run
- HYPOTHESIS: the library can judge the scheme itself, because `AccessTokenRequest` carries all headers, so no new public method
  is needed for the judgement — confirm/refute at the pipeline (verify-at-outline)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenRequest record carries httpHeaders and BearerTokenProducer.java 215-216 passes the whole header map
- Verify-first clause (part F): reproduce SA-3 and SA-4 with tests before changing code, and search the repository for callers that send
  a bound token as `Bearer` (benchmarks, scripts, test application).
- OBSERVED: the default cookie name is `Bearer`, the first matching cookie is returned, and neither `Origin` nor
  `Sec-Fetch-Site` is read — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenProducer.java`
  (line 128, § `findCookieValue` lines 309-330)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerTokenProducer.java default cookie Bearer at 129, findCookieValue 310-331 returns the first match; no Origin or Sec-Fetch read in the runtime module
- OBSERVED: `produceJsonWebToken` carries no `@Typed`, beside `producePrincipal` — same file (lines 401-428)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 20). Read: BearerTokenProducer.java:409 produceJsonWebToken now carries @Typed(JsonWebToken.class), added by 2a1c4868
- OBSERVED: the empty token overrides `getName`, `getClaimNames` and `getClaim` only — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/EmptyJsonWebToken.java`
  (lines 41-54)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EmptyJsonWebToken.java 41-54 overrides getName, getClaimNames and getClaim only
- OBSERVED: `getClaim` returns the original string for unknown and for claims that are neither date nor list, and `getName`
  falls back `upn`, `preferred_username`, `sub` — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/JsonWebTokenAdapter.java`
  (lines 50-57, 118-135)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JsonWebTokenAdapter.java getName 50-57 falls back upn, preferred_username, sub; getClaim 119-135 returns the original string otherwise
- OBSERVED: the BFF's CSRF rule is a package-private class of the BFF module and cannot be reused from here — read at
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/CsrfDefence.java`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-bff-quarkus CsrfDefence.java:57 is a package-private final class
- OBSERVED: the security reference lists CSRF as out of scope — read at `doc/validation/security-reference.adoc` (line 159)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/security-reference.adoc:165 lists CSRF / Redirect Attacks as out of scope
- OBSERVED: threat-model row `E9` names only the mandatory `sub` — read at `doc/validation/threat-model.adoc` (about line 300)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/threat-model.adoc row E9 at 301-304 names only the mandatory sub with its claim-sub-optional opt-out
- HYPOTHESIS: `@Inject Principal` is ambiguous at build time and `@Typed` cures it (report probe) — confirm/refute with the boot
  test (verify-at-outline)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 20). Read: Ambiguity gone: @Typed at BearerTokenProducer.java:409; BffInjectedTokenScopeBootTest injects JsonWebToken and Principal and the application starts
- Verify-first clause (part G): confirm each operator decision before the dependent code.
- OBSERVED: every response of the factory is `application/json` with the record `ErrorEntity(valid, message)`, and the
  "token not present" text serves scope, role and group refusals too — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenResponseFactory.java`
  (lines 58, 132-238, 363-373)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerTokenResponseFactory.java: ErrorEntity 371-373, application/json on all responses, TOKEN_NOT_PRESENT at 58 also used for scope 228 and role or group 238
- OBSERVED: the mapper sets status, type and entity only; transport 502, token 401, everything else 500 — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/error/ProblemDetailExceptionMapper.java`
  § `toResponse` (lines 47-73)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ProblemDetailExceptionMapper.java 47-73 sets status, type and entity only: transport 502, token 401, else 500
- OBSERVED: the processor registers `ErrorEntity` for reflection — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java`
  (lines 207-211)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java 265-273 registers BearerTokenResponseFactory.ErrorEntity for reflection
- OBSERVED: `COMMONS-11` includes validation rejection responses — read at `doc/commons/requirements.adoc` (lines 243-249)
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/commons/requirements.adoc 243-249 COMMONS-11 includes validation rejection responses
- OBSERVED: the table promises "502 / 503 as appropriate" and a 400 — read at
  `doc/commons/specification/error-model.adoc` § RFC 9457 mapping at the edge
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/commons/specification/error-model.adoc line 57 says 502 / 503 as appropriate and line 59 says 400
- OBSERVED: `ProblemDetailMappingIT` asserts status, type and no leak, and no header — read at
  `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/error/ProblemDetailMappingIT.java`
  - verdict: corroborated | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ProblemDetailMappingIT.java 59-69 asserts status, content type, type, status member and no leak; no header assertion
- HYPOTHESIS: without a JSON provider the rejection ends in a 500 or loses its challenge (report) — confirm/refute with the
  booted test of deliverable 24 (verify-at-outline)
  - verdict: unverifiable | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a booted application without a JAX-RS JSON provider; reading cannot show the resulting status and headers
- HYPOTHESIS: no test of the integration module asserts the `valid` or `message` member of a refused call (searched by text) —
  confirm at the integration tests (verify-at-outline)
  - verdict: contradicted | checked_at: 11b6a0e1 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 23). Read: Refused calls do assert valid and message: ApiValidationSpecIT.java 358-359, TokenKindAudienceSpecIT.java 121-122, BffTokenKindSpecIT.java 105-106
- Verify-first clause (part H): list every caller of `createErrorResponse()` and every reader of the old body, in this repository and in
  its documents, before the format changes.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/test/java/de/cuioss/sheriff/token/quarkus/deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/BearerAuth.java`
- OBSERVED: `token-sheriff-quarkus-parent/README.adoc`
- OBSERVED: `doc/adr/0024-The_bearer-token_interceptor_reads_its_class-level_binding_from_the_bean_class_not_the_ArC_subclass.adoc`
- OBSERVED: `doc/validation/requirements.adoc`
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/pom.xml` (test dependency for a sub-resource boot test)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/logging/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/logging/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/TokenSheriffQuarkusLogMessages.java`
- OBSERVED: `doc/LogMessages.adoc` [append]
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/config/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/jwe/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/jwe/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/mapper/keycloak/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/observability/ObservedValidatorResolver.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/health/JwksEndpointHealthCheck.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/quarkus-integration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/configuration/testing-configuration.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/README.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/resources/application.properties`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/DpopSpecIT.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/DpopProofHelper.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/BaseIntegrationTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/producer/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/interceptor/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/interceptor/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/servlet/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/annotation/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/JwtPropertyKeys.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/security/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main/java/de/cuioss/sheriff/token/integration/endpoint/`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/http/` (reading the `DPoP` scheme)
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/http/` (its tests)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java` (library judgement)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/` (library judgement)
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/dpop/` (library judgement)
- OBSERVED: `doc/validation/threat-model.adoc`
- OBSERVED: `README.md`
- OBSERVED: `doc/validation/specification/microprofile-jwt-compatibility.adoc`
- OBSERVED: `doc/validation/security-reference.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenResponseFactory.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/error/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/error/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/error/`
- OBSERVED: `doc/commons/specification/error-model.adoc`
- HYPOTHESIS: `doc/commons/requirements.adoc` (only with the written limit of `COMMONS-11`)
- HYPOTHESIS: `doc/commons/architecture.adoc` (describes the producer's mapping)

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part C follows part B; part F follows parts A and D; part G follows parts B and F; part H
  follows part F. The order of the deliverables keeps this.
- Overlaps with (part A): part F of this plan (`TokenSheriffProcessor`, `BearerAuth`, parent README, sequenced there),
  part H of this plan (`TokenSheriffProcessor`)
- Adjacent to (part A): the workstream that owns the tests and the Dev UI of the same deployment module
- Overlaps with (part B): part D of this plan and part G of this plan (other sections of the configuration reference;
  each may add its own log record)
- Adjacent to (part B): the workstream that owns metrics, health and the integration-test module of the same extension
- Order (part C): after part B of this plan.
- Sequencing (part C): that plan (the Quarkus runtime work (PLAN-02)) changes the filter and the same test classes; the
  rows here assert its behaviour.
- Adjacent to (part C): `CustomAccessLogFilter` and `ClientIpExtractor`, read and not changed.
- Overlaps with (part D): part F of this plan and part G of this plan (`JwtPropertyKeys`, sequenced there); part B of
  this plan (other sections of the configuration reference)
- Adjacent to (part D): the workstreams that own `token-sheriff-validation` (Javadoc of `IssuerConfig` only here) and
  health and metrics (two boolean reads); SA-1 and PLAN-22 of `client-framework-aspects` change `expected-token-type`,
  not touched here
- Overlaps with (part E): PLAN-07 (part F) (`client/`), PLAN-07 (part C), PLAN-07 (part I), PLAN-07 (part G)
  (`README.adoc`, `security/`).
- Adjacent to (part E): client engine and BFF (the session and BFF work (PLAN-10)), driven and not changed; the Quarkus
  runtime work (PLAN-02) also changes `DpopSpecIT`.
- Order (part F): after part A of this plan and part D of this plan.
- Overlaps with (part F): part H of this plan (`BearerTokenResponseFactory`, processor) and part G of this plan
  (`BearerTokenProducer`), both sequenced after this part
- Adjacent to (part F): the workstreams that own `token-sheriff-validation`; SA-1 and PLAN-22 of
  `client-framework-aspects` (the `typ` check of `TokenHeaderValidator` and `expected-token-type` are not touched here)
- Order (part G): after part F of this plan and part B of this plan.
- Overlaps with (part G): part H of this plan (tests of `producer/`; this part leaves `BearerTokenResponseFactory`
  alone)
- Adjacent to (part G): the workstreams that own the BFF extension and the tests of this extension (TQ-11 asks for the
  cookie test)
- Order (part H): after part F of this plan.
- Overlaps with (part H): part G of this plan (tests of `producer/`)
- Adjacent to (part H): the workstreams that own `doc/commons/` and the integration-test module

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-02-quarkus-request-handling.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
