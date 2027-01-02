# PLAN-08: Validation: refusal rules, test accuracy and the security documents

epic: quality-report-2026-12
workstream: WS-01

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 31 deliverables in 7 parts, one part per topic. Each part names the findings of the quality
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

Some refusals of the token pipeline and their log records are missing or wrong, tests of `token-sheriff-validation`
assert less than their names say, and the security documents and the guard documents state things the code does not do.
This plan closes these findings after the two code plans of the module.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 5: Refuse `crit`, log every refusal, print no token (VC-5, TA-2, TA-4).** A header that
  demands an extension the library does not know is refused, every refusal of the validation side leaves one record that
  says whose token it was, and no text form of a token holds the token. The signature and client checks get tests that
  fail when the check is gone. Scope: VC-5, VC-14, SD-8, TA-2, TA-4 and TA-9 of the quality report of December 2026. The
  token `typ` check and `expected-token-type` belong to another epic and stay untouched. A rejection by a custom rule
  (VS-15) belongs to the key loading and configuration work (PLAN-04, PLAN-08).
- **Part B, deliverables 6 to 8: Tests for the refusals and limits that nothing holds in place.** Each listed refusal
  and limit has a test on both sides, a DPoP header given in two spellings is refused, and one test shows that only
  `TokenValidationException` leaves the public entry points. Scope: VC-15, TA-12 and TA-13 of the quality report of
  December 2026, all minor. Weak existing tests (VC-19, TA-10, TA-14) are in `part D of this plan`. The `scope` and date
  behaviour of the claim mappers (VS-16, VS-30) belongs to the key loading and configuration work (PLAN-04, PLAN-08).
- **Part C, deliverables 9 to 13: The validation tests check what they say, without network or timing luck.** Several
  tests depend on the network or on machine speed, promise more than they check or leave threads behind. This part
  corrects them in one pass, after the code plans have settled the classes concerned. Scope: This part closes TB-10,
  TB-11, TB-12, TB-13, TB-14, TB-16 and TB-19 of the quality report of December 2026. It changes tests and test
  resources only. Javadoc is in PLAN-04 (part G). Note: Test paths are below
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/`.
- **Part D, deliverables 14 to 16: Validation tests that can fail and say why a token was refused.** Each listed test
  can fail for the reason its name gives, and each listed refusal is asserted with its event. Scope: VC-19, TA-10 and
  TA-14 of the quality report of December 2026, all minor, tests only. Missing cases (TA-12, TA-13, VC-15) are in `part
  B of this plan`, test helpers and fixtures (TA-15 to TA-19) in `part G of this plan`. The case "`htu` missing" named
  in VC-19 is TA-5 in `PLAN-06 (part B)`.
- **Part E, deliverables 17 to 21: Architecture guards, commons documents and the log catalogue.** Some architecture
  guards check less than their names and the documents say, and two of them cannot fail at all. This part makes each
  guard check what is claimed or says what it leaves out, and corrects the commons documents and the log catalogue.
  Scope: This part closes TB-17, TB-18, DV-22, DV-23 and DV-24 of the quality report of December 2026. The levels of
  TokenSheriff-200 (DV-21) are settled by PLAN-04 (part H); the client's session guard (TS-8) is not part of it. Note:
  Test paths are below `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/`.
- **Part F, deliverables 22 to 26: The security documents and Javadoc say what the code does (DV-3, DV-4).** An auditor
  who relies on the threat model, the security reference or a Javadoc statement is not misled. The part changes
  documents and comments only. Scope: DV-3, DV-4, DV-28, DV-34, DV-36, VC-23 and VC-24 of the quality report of December
  2026. Documents that describe a code change of this epic are updated by the part that makes the change.
- **Part G, deliverables 27 to 31: Test fixtures that are repeatable, honest and closed.** A failed test can be run
  again with the same data, the shared token fixture produces the forms servers send, a helper that cannot do its job
  says so, and no test leaves a validator thread behind. Scope: TA-15, TA-16, TA-17, TA-18 and TA-19 of the quality
  report of December 2026 (minor and info). Single tests that cannot fail are in `part D of this plan`, missing cases in
  `part B of this plan`. Loaders left open by other test classes are TB-14 of the key loading and configuration work
  (PLAN-04, PLAN-08).

## Deliverables

1. **`crit` is refused** (VC-5, `code-review-validation.adoc`, major). Nothing reads `crit`: RFC 7515 section 4.1.11 requires
   refusal of a header that names an extension the recipient does not understand, and the library understands none. Refuse a
   `crit` header of any value in signed tokens, encrypted tokens and DPoP proofs, with `UNSUPPORTED_ALGORITHM` unless the
   operator wants an own event. Put the token check beside `validateTokenType`, not inside it, in both header methods.
   `JwtHeader` is a public record: a new component changes its constructor, so name that. Extend threat row T5.
   Done-when: a validly signed token, a JWE and a proof with `crit: ["x"]` are each refused (each fails at `04ecda64`), and a
   token without `crit` is accepted as before.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: security-expert
2. **Each refusal leaves a record** (SD-8, `security-review.adoc`). A proof checked without request URL or method is refused
   and counted with no log record. "Invalid signature" names neither issuer nor `kid`. An unknown issuer and a configured
   issuer whose keys are not available give the same event `NO_ISSUER_CONFIG` and text, so an outage looks like an attack.
   `ProblemDetailExceptionMapper` and `ClientExceptionMapper` answer 401, 500 and 502 with no record. Log each once, with
   sanitised issuer and `kid` where known; the mappers log the exception class, and the sanitised cause for a 500. A new event
   for "configured, but no keys" changes a public enum: the operator confirms it. Correct the Javadoc of `validateHtuHtm`.
   Done-when: a test per case finds the record (each fails at `04ecda64`), the two issuer cases differ in event or text, and
   `doc/LogMessages.adoc` lists the new records.
   - Skills: pm-dev-java-cui:cui-logging, pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: implementer
3. **The text form of a token holds no token** (VC-14, `code-review-validation.adoc`; TA-9, `test-review-validation.adoc`).
   `DecodedJwt.toString` prints header, payload, signature and parts and shortens only the raw token; `parts()` hands out the
   internal array. Print algorithm, key id and the shortened token, and return a copy. `DecodedJwtTest` asserts that the
   signature is printed: turn it round. Only one of the five token classes has a test for the exclusion.
   Done-when: `toString` of `DecodedJwt` and of the four token content classes holds neither payload part nor signature, with a
   test each, and changing the returned array changes nothing (the `DecodedJwt` cases fail at `04ecda64`).
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
4. **A wrong ECDSA signature is tested** (TA-2, `test-review-validation.adoc`, major). The tamper test leaves out `ES256`,
   `ES384` and `ES512` with a comment that no longer holds, and no unit test sends a well formed but wrong ECDSA signature. Add
   the three, and for each algorithm a genuine signature over another payload. Correct the comments.
   Done-when: replacing the ECDSA verification in `SignatureVerificationUtil` with `true` turns a test red.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
5. **A foreign client is refused with the fallback on** (TA-4, `test-review-validation.adoc`, major). No test gives a token
   with no `azp`, a foreign `client_id` and the `client_id` fallback on. Add it on the validator and through `TokenValidator`,
   asserting event, counter and log record, and the accepted twin.
   Done-when: a fallback that accepts any `client_id` turns both new tests red.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
6. **Refusals and limits with no test** (TA-12, `test-review-validation.adoc`). `HS*` and `none` in a custom algorithm list;
   blank `sub` or `sid` in a logout token; an audience that is neither text nor list; a wrong IV length; an oversized proof part;
   a cache entry of another token; a claim that is not a list; a key id of 100 and 101 characters; an RSA key of 2047 bits; the
   array limit and brackets or escaped quotes inside strings; a token size limit with multi-byte characters.
   Done-when: each item has a test, and each limit one on the last accepted and first refused value.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
7. **Unusual values** (TA-13, `test-review-validation.adoc`). Add the `null` and empty list cases of `JsonCollectionMapper`, the
   refusals of `ScopeMapper`, a large date number and an Ed448 key. `AccessTokenRequest` keeps only the later of `DPoP` and
   `dpop`, so the multiple-header refusal does not see the first: merge the values (the one production change of this part). The
   refusal of a wrong OKP length is made by `PLAN-06 (part A)`; where VS-16 or VS-30 have not landed, leave their cases
   to them.
   Done-when: a header map with both spellings is refused as multiple DPoP headers (fails at `04ecda64`), and each listed value
   has a test.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
   - Persona: implementer
8. **The guard against undeclared exceptions names its limit** (VC-15, `code-review-validation.adoc`).
   `UncheckedThrowBoundaryTest` says it removes that class of failure by construction; it sees constructor calls of four types
   only. Correct the Javadoc and add a test that feeds mutated signed tokens, encrypted tokens and proofs to the public entry
   points and asserts that only `TokenValidationException` comes out. Use a fixed seed. A new escape found this way is fixed here
   if small, else reported in the inbox message.
   Done-when: the mutation test is green, and it turns red when the signature decode fix of `PLAN-06 (part B)` is
   reverted locally.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-security
   - Persona: module-tester
9. **No outside network and no leftover threads** (`test-review-validation.adoc` § TB-10, TB-14).
   `JwksLoaderFactoryTest`, `HttpJwksLoaderIssuerTest` and `HttpJwksLoaderWellKnownAsyncTest` start loaders for `example.com`
   names; use a closed local port or the mock server. `HttpJwksLoaderTest`, `SimpleHttpJwksLoaderTest`,
   `HttpJwksLoaderIssuerTest` and `JwksLoaderFactoryTest` leave loaders open: close them in `@AfterEach` or with resources.
   Done-when: no test of the module starts a loader for a non-local host, and every started loader is closed on success and on
   failure.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
10. **Names and bodies agree** (`test-review-validation.adoc` § TB-11).
    Eleven tests would pass without the property in their name, first the two identical cases of `ClientConfusionAttackTest`:
    give those the configurations they describe. Rename the tests that check something useful, delete those whose property
    another test asserts, and remove the "WILL FAIL" comment of `HttpJwksLoaderGracePeriodTest`.
    Done-when: for each row of the finding the test is renamed, repaired or removed, and the pull request lists which.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
11. **The compliance tests cite the right sections** (`test-review-validation.adoc` § TB-12).
    `OAuth2JWTBestPracticesComplianceTest` has wrong RFC 8725 section numbers and no case for algorithm verification or explicit
    typing; `RFC7519JWTComplianceTest` cites sections that do not exist or say other things, calls `sub` mandatory and has two
    tests that call no library code; `OpenIDConnectComplianceTest` cites a section that does not exist and has positive cases
    only. Correct the citations, point to the class that tests a demand, and name the classes after what they are.
    Done-when: every cited section exists and matches its title, and each test calls the library.
    - Skills: pm-dev-java:junit-core, pm-dev-java:javadoc
    - Persona: module-tester
12. **Assertions can fail and do not depend on speed** (`test-review-validation.adoc` § TB-13, TB-16).
    Durations asserted as not negative, a parser asserted as not null, refusals asserted without event type, 10 ms limits for a
    constructor, and two test classes that test only themselves. Assert the event type in every negative test, replace time
    limits by exact checks, delete the self-testing classes. Create the key material of `IssuerConfigDiscoveryIssuerTest` before
    the server starts, so a slow key generation cannot cause a second request.
    Done-when: the listed assertions are replaced or removed, and the discovery test creates its keys before the first request.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
13. **Unused test resources go** (`test-review-validation.adoc` § TB-19).
    `src/test/resources/token/` holds nine files nothing refers to, among them a password-protected key store and an empty
    left-over of a copy tool. Delete the directory.
    Done-when: the directory is gone and the build and tests of the module and of the modules using its test jar pass.
    - Skills: none
    - Persona: module-tester
14. **Security tests that test what they name** (VC-19, `code-review-validation.adoc`). The embedded key test asserts a count
    `>= 0` and does not sign the changed token again; the key disclosure test checks a test factory; "too many keys" tests a byte
    limit; a replay test claims eviction of live entries, which ADR-0034 forbids; two "Should create validator" tests assert a
    getter; one test name says `IllegalStateException` and expects another. Sign again and assert the event; rename or remove the
    rest. The security reference and the CVE register name the first two classes as evidence: name the real test instead.
    Done-when: the embedded key test turns red when the `jwk` refusal is removed, and both documents name a test that covers the
    threat in the row.
    - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: module-tester
15. **Tests that cannot fail** (TA-10, `test-review-validation.adoc`). Assertions lost in an unread `Future`
    (`TokenBuilderTest`), a test that throws the exception itself (`SignatureTemplateManagerTest`), `assertEquals` of a value
    with itself (`AccessTokenCacheTest`, `AccessTokenCacheConfigTest`), a list checked against a list
    (`TokenSecurityPropertiesTest`), two literals compared (`MinimalTokenContentTest`), contract tests of an enum
    (`ClaimNameTest`). Read each `Future`, assert concrete values, delete what has nothing to assert. Tests of plain enum
    methods such as `EventCategoryTest` stay.
    Done-when: each listed method asserts a value produced by production code or is gone.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
16. **Every refusal is asserted with its event** (TA-14, `test-review-validation.adoc`). Listed negative tests check no event,
    accept either of two, or only read a counter. Assert `getEventType()` in each, assert the claims in "extract claims", and
    remove weaker copies.
    Done-when: a search of the listed classes finds no `assertThrows(TokenValidationException.class` whose result is not checked
    for its event type.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester
17. **The guards name and close their limits** (`test-review-validation.adoc` § TB-17).
    `UncheckedThrowBoundaryTest` counts constructor calls only, not constructor references, `Objects.requireNonNull` or
    `Preconditions`: name that in its Javadoc with the places that exist. `DocumentedPackagePatternTest` passes when it scans no
    file: demand a minimum number. No guard compares the class of a log record with the level of the call: add one.
    Done-when: the file guard fails for an empty root and the level guard fails for a WARN record logged at ERROR.
    - Skills: pm-dev-java:junit-core, pm-dev-java:javadoc
    - Persona: module-tester
18. **The commons layer rule is what the document says** (`documentation-review.adoc` § DV-23).
    The architecture document says ArchUnit allows commons only the JDK, `cui-http` and `cui-tooling`; `CommonsLayeringTest`
    forbids the validation packages and cycles, and commons uses DSL-JSON and JSpecify. Add an allow-list rule that names every
    library in use, correct the document and the transport specification, and add `http` to the package list of the Javadoc.
    Done-when: at `04ecda64` a commons class may use any library without a failing test; after the change one outside the list
    fails it, and the document names the same list.
    - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: module-tester
19. **Rules that can never fail are removed** (`test-review-validation.adoc` § TB-18).
    `SessionDependencyDirectionTest` forbids validation and commons to use `session` and `bff` packages, which are not on the
    class path of this module. Remove the rules, or replace them by a check of the module dependencies, and correct
    `doc/session/architecture.adoc` and `test-impl-mapping.adoc`, which cite the class.
    Done-when: no document cites a rule that cannot fail; a replacement, if added, fails for a forbidden module dependency.
    - Skills: pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: module-tester
20. **The commons documents name the right packages** (`documentation-review.adoc` § DV-24).
    The commons threat model puts "`wellknown` and `jwks.http` transport code" of the validation side in scope; there is no
    `wellknown` package. The architecture gives JWKS caching to `commons.transport`, while `HttpJwksLoader` in
    `validation.jwks.http` fetches, refreshes and caches. Name classes and packages and say which control sits where.
    Done-when: at `04ecda64` the documents name a package that does not exist; after the change every named package exists.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
21. **The log catalogue is complete** (`documentation-review.adoc` § DV-22).
    The build-time records `TokenSheriff_Q_D-1` and `TokenSheriffClient_Q_D-1` and their prefixes are missing from
    `doc/LogMessages.adoc`; the row of TokenSheriff-103 says a literal `null` header is rejected without that message, while the
    parser logs it; unused identifiers are not named.
    Done-when: at `04ecda64` the two records are not listed; after the change they are, the row matches the parser and every
    unused identifier of a range is named.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
22. **Two ways to read unverified claims are named** (DV-3, `documentation-review.adoc`, major). Threat E4 and the security
    reference say there is no public decode without verification. `NonValidatingJwtParser` is a public class with public `decode`
    and `decodeOpaqueToken`, and `TokenValidator.createRefreshToken` returns the claims of any token in JWT form. Rewrite both
    passages: name the two entries, say what a caller must not do with the claims, point to `verifySignature`. Say in the metrics
    document that `REFRESH_TOKEN_CREATED` does not mean a verified token.
    Done-when: E4 and the security reference name both entries, and the metrics document carries the sentence.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
23. **The coverage table follows its own rule** (DV-4, `documentation-review.adoc`, major). The rule counts a threat as covered
    only with a negative test through the real `TokenValidator` that asserts the event. Many rows name a component test, a topic
    or a benchmark. Name one test class and method per row and count only rows that meet the rule; list the others as uncovered.
    Split S3 into expiry (covered) and revocation (not mitigated). Do not write new tests here; record the uncovered rows in the
    inbox message.
    Done-when: every covered row names an existing class and method that builds a `TokenValidator` and asserts an event, the
    totals equal the rows, and S3 is two entries.
    - Skills: pm-documents:ref-asciidoc, pm-dev-java:junit-core
    - Persona: security-expert
24. **`sub` is cited from the right documents** (DV-28, `documentation-review.adoc`). RFC 7519 does not require `sub`, yet the
    Keycloak FAQ and the security reference say or suggest it does. Cite OpenID Connect Core section 2 for ID tokens and RFC 9068
    section 2.2 for access tokens. This deliverable edits documents under `doc/` only. The `IssuerConfig` Javadoc and the
    TokenSheriff-131 text, in the log message and in its catalogue row, belong to the key loading and configuration work (PLAN-04, PLAN-08) for VS-29, as do the statements
    in `ClaimName` and `TokenContent`: leave them.
    Done-when: apart from the TokenSheriff-131 row, no document under `doc/` says that RFC 7519 requires a claim it leaves
    optional.
    - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc
    - Persona: documenter
25. **Requirements and open points are current** (`documentation-review.adoc`: DV-34, DV-36; `code-review-validation.adoc`:
    VC-24). Remove the two threat model recommendations that are done (audience validation, constant-time comparison). The CVE
    register announces two residuals and lists one: add the second or correct the number. VALIDATION-12.5 requires a throughput
    range that faster measurements fail: state a lower bound, the operator confirms the number. Say how each latency of
    VALIDATION-12.1 is measured. Add `htm` and `htu` to VALIDATION-8.7. The Java 21 part of VC-24 is overtaken: the module is
    compiled for Java 21 again (#1083), so "Java 21 JDK providers" in the security reference is right and stays.
    Done-when: the two recommendations are gone, VALIDATION-12.5 is a lower bound, and VALIDATION-8.7 lists `htm` and `htu`.
    - Skills: pm-documents:ref-asciidoc
    - Persona: documenter
26. **Nine Javadoc statements match the code** (VC-23, `code-review-validation.adoc`). `validateHtuHtm` says the check is
    skipped with a WARN (it refuses). The access token pipeline lists the cache as step 3 (it is first) and cites a stale line.
    `TokenClaimValidator` and `TokenSignatureValidator` say the header validator checks the issuer. `JWKSKeyLoader` says an
    argument may be null although it is required. `AccessTokenCacheConfig` names `createCache`. `TokenStringValidator` is wrong
    on the size limit with JWE. `AuthorizedPartyValidator` says a missing `azp` always fails. `JwsAlgorithm` names Ed25519 only.
    `DpopConfig` calls the `jti` store a nonce cache. Items an earlier plan of this epic already fixed are skipped.
    Done-when: each of the nine statements matches the code, and no code line changes in this deliverable.
    - Skills: pm-dev-java:javadoc
    - Persona: documenter
27. **Generated data can be repeated** (TA-15, `test-review-validation.adoc`). Fourteen classes use generators without
    `@EnableGeneratorController`; three generators call `Collections.shuffle` without a random source; one test draws its loop
    limit again in every round. Add the annotation, pick with framework generators, draw the limit once, and write the rule into
    `AGENTS.md`.
    Done-when: each class that uses a generator carries the annotation, no `Collections.shuffle` without a random source remains
    in the validation tests, and `AGENTS.md` states the rule.
    - Skills: pm-dev-java-cui:cui-testing
    - Persona: module-tester
28. **The token fixture shows common forms** (TA-16, `test-review-validation.adoc`). `TestTokenHolder` always writes `scope` and
    `aud` as arrays, has a fixed subject, writes "nested" claims as text, hands out its live claim map so that a later change
    returns the old token, and drops a claim without original text. Write `scope` as one string by default with the array as an
    option, create a real nested object, return a read-only map with a method that removes a claim, and fail on a claim it cannot
    write. Assert the size in the generator tests. Other modules use this fixture: build and test all of them.
    Done-when: a generated access token carries `scope` as a string, changing the returned map throws, and the builds of every
    module that uses the test artifact are green.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
    - Persona: module-tester
29. **A helper that does nothing says so** (TA-17, `test-review-validation.adoc`). The tamper helper returns the unchanged token
    on an error or for another algorithm than `RS256`; one strategy name no longer fits; `JweTestTokenFactory` signs with
    `RS256` for any unknown name; `TokenDispatcher` goes on after its gate times out. Throw in each case and rename the
    strategy. The RFC 7518 vector test of `ConcatKdf` stays, because the factory uses the production class.
    Done-when: each of the four cases throws, shown by a test or by reading, and no caller relied on the silent path.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester
30. **One copy of each helper** (TA-18, `test-review-validation.adoc`). JSON, Base64 and proof building helpers are copied
    across many classes, two logout fixtures repeat each other and two tests are doubled. Move the helpers into one support
    class of the `test` package and remove the doubles.
    Done-when: a search finds one definition of each named helper, and no test case is lost other than the two doubles.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester
31. **Validators are closed and time is injected** (TA-19, `test-review-validation.adoc`). Seven classes create a
    `TokenValidator` and never close it. `AccessTokenValidationPipelineTest` waits seconds of real time because the pipeline
    clock cannot be set. Close the validators and add a package-private way to set the clock of pipeline and cache.
    Done-when: the seven classes close every validator, and the pipeline test has no real-time wait for expiry or age.
    - Skills: pm-dev-java:junit-core, pm-dev-java:java-core
    - Persona: module-tester

Done-when for part A (deliverables 1 to 5): the build of `token-sheriff-validation` and of the modules that depend on it
is green, the integration tests run, the Sonar answer is read at the head, every review comment is answered and
resolved, and each finding id is named in the pull request.

Done-when for part B (deliverables 6 to 8): the build of `token-sheriff-validation` and of the modules that depend on it
is green, the Sonar answer is read at the head, every review comment is answered and resolved, and each finding id is
named in the pull request.

Done-when for part C (deliverables 9 to 13): the Maven build of `token-sheriff-validation` and its dependent modules
passes with the integration tests; coverage of the module does not fall; the open new-code Sonar findings are read at
the head (`unknown` for a failed read, never `0`); every review comment is answered and resolved, and the pull request
names every finding id.

Done-when for part D (deliverables 14 to 16): the build of `token-sheriff-validation` is green, the Sonar answer is read
at the head, every review comment is answered and resolved, and each finding id is named in the pull request.

Done-when for part E (deliverables 17 to 21): the Maven build of `token-sheriff-validation` passes with the new guards;
the documents render; the pull request's open new-code Sonar findings are read at the head (`unknown` for a failed read,
never `0`); every review comment is answered and resolved; the pull request names every finding id above.

Done-when for part F (deliverables 22 to 26): the documents render, the build of the changed modules is green including
Javadoc, the Sonar answer is read at the head, every review comment is answered and resolved, and each finding id is
named in the pull request.

Done-when for part G (deliverables 27 to 31): the build of `token-sheriff-validation` and of every module that uses its
test artifact is green, the Sonar answer is read at the head, every review comment is answered and resolved, and each
finding id is named in the pull request.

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
- Part C: Behaviour a consumer can notice: none, only tests change. Name any production change in the pull request and
  inbox message.
- Part D: No production code changes; a test that shows a production defect is reported in the inbox message.
- Part E: Behaviour a consumer can notice: none is expected, the part changes guards and documents. Name any production
  change.
- Part G: A change of the published test artifact is named in the inbox message.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main`. PLAN-04 and PLAN-06, on which this plan depends, have not landed.
- Part A, verify-first clause: SA-1 has landed (#1069, #1073, #1074, #1078). `TokenHeaderValidator.validateTokenType`
  now takes the request (line 160), and the second header method `validateWithoutTokenType` (line 178) does not call
  it, so the `crit` check belongs beside `validateNoEmbeddedJwk` in both methods. The header validator sees the inner
  header of a JWE; the outer JWE header is checked in the parser or in `JweDecryptor`.
- Refuted, deliverable 6: not every listed branch is without a test. An over-long key id (`JWKSKeyLoaderExtendedTest`
  line 186), a weak RSA key (`KeyInjectionAttackTest` line 277) and the array limit (`NonValidatingJwtParserTest` line
  1001) are reached and lack only the boundary pair (key id of 100 and 101, RSA 2047 bits, the array limit). The token
  size pair exists (`NonValidatingJwtParserTest` lines 748 to 752); the multi-byte case does not. No test was found
  for HS or `none` in a custom list, a blank `sub` or `sid`, a wrong audience type, the IV length, the size of a
  decoded proof part, a cache entry of another token, or brackets in strings.
- Deliverables 8 and 17: `UncheckedThrowBoundaryTest` has one more leg (lines 412 to 442) that refuses every
  construction of a `RuntimeException` in seven converted types, so "four types only" holds for the legs over the
  whole module only.
- Deliverable 25 was changed in place: the Java 21 part of VC-24 is overtaken by #1083 and needs no change; #1091 has
  corrected the `README.adoc` of the module.
- Refuted, deliverable 27: do not rely on fourteen classes. A search finds at least 16 test classes that call the
  token generators without `@EnableGeneratorController`, and 19 with those that use them through `@TestTokenSource`
  only. Require the annotation on every class that uses a generator, and count at the start.
- Deliverable 31: a search finds at least 12 test classes that build a `TokenValidator` and never close it, against
  "seven classes". Count at the start.
- `token-sheriff-validation` is Java 21 again (#1083): no unnamed variable `_` and no newer API in its main or test
  code.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done.
- Numbers taken: WARN 177 (next 178), TokenSheriff_Q-105 to 108 (next 109).
- Deliverable 21: the WARN heading in `doc/LogMessages.adoc` (line 53) says 100-176 while 177 exists, and row 132 stands
  before 176.
- Refuted, deliverable 23: the threat model has 47 threats, 44 of them covered (`threat-model.adoc` 404 to 421). E10 is new and
  covered by tests of the Quarkus extension only; E9 is partly covered.
- Deliverable 1: check `crit` of a proof after `DpopSchemeRule.judge` (near line 306 of `DpopProofValidator`).
- Deliverables 6 and 8: new inputs are `DPOP_SCHEME_MISMATCH` and `BearerCredentials.extractBearerOrDpop`.
- Deliverable 25: VALIDATION-8.7 still does not name `htm` and `htu`.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.


Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- `TokenSignatureValidator` moved with #1100; the record of a refused signature still carries the fixed text only.
- VALIDATION-12.5 is at line 895 and following of `doc/validation/requirements.adoc`. The client threat model changed with #1100
  and #1107; the claims on it cite the validation one.
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

Read again at `8696934d` (2026-12-31), after #1113 (PLAN-12) and #1114, #1115 (PLAN-04) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts. No deliverable is done; #1114 and
#1115 did parts of several. Do what is left of each, and do not redo the part that is there.

- Deliverable 2: the record of a refused signature is WARN-182 now (`TokenSignatureValidator` line 229), the next free
  identifier is 183, and the unknown issuer is sanitised (`IssuerConfigCache` line 378). Missing records and the shared text for
  the issuer remain.
- Deliverable 3: `DecodedJwt.toString` (lines 188 to 191) prints the claim count and the token length only, no part and no
  signature, but also no `alg`, `kid` or shortened token as this spec asks. `DecodedJwtTest` was turned round and
  `TokenContentTextFormTest` added. Left as well: `parts()` hands out the internal array (line 67).
- Deliverable 5: `AuthorizedPartyValidatorTest` (lines 314 to 335) refuses a foreign `client_id` with the fallback on, with event
  and record. Left: the counter, the path through `TokenValidator`, and the accepted case there.
- Deliverable 6: an audience that is neither text nor list is refused and tested (`ClaimMappingStrictnessTest`,
  `StrictStringListMapperTest`). Count the other items again.
- Deliverable 7: done are the merge of header names (`RequestHeaders` lines 52 to 62), the large date and the refusal of a
  `scope` object or array. Left: the Ed448 key and the cases of `JsonCollectionMapper`.
- Deliverable 11: `RFC7519JWTComplianceTest` no longer calls `sub` mandatory by RFC 7519. The section citations, the tests
  without a library call and the other two classes are untouched.
- Deliverable 17: the guard of the log level is there (`LogRecordLevelAgreementTest`, with a self-test) and `TokenSheriff-200`
  is gone. Left: the Javadoc of `UncheckedThrowBoundaryTest` and the least file count of `DocumentedPackagePatternTest`.
- Deliverable 21: the headings name 112, 156 and 200 as retired. Left: the records and prefixes of Q_D-1, the null-header text of
  row 103 (`doc/LogMessages.adoc` line 61) and the unused 5, 6 and 121.
- Deliverable 23: rows T3 and D4 of the threat model were rewritten and `CrossIssuerKeyIsolationTest` joined the wired tier; the
  totals still read 44 of 47 (`threat-model.adoc` lines 404 to 418).
- Deliverable 24: the `TokenSheriff-131` text no longer cites RFC 7519, so that exception is moot. Left: `keycloak.adoc` lines 26
  and 45, `security-reference.adoc` line 37.
- Deliverable 27: `CrossIssuerKeyIsolationTest` and `CustomRuleRefusalTest` are new classes that use the generators without
  `@EnableGeneratorController`; count the classes again at the start.

Read again at `947c391b` (2027-01-02), after #1121 (PLAN-09) and #1122 (PLAN-06) landed. Only the claims that cite a changed
file were read. Where a note below differs from one above, the note below counts.

- PLAN-04 and PLAN-06 have landed, so every order on them is met. The notes above that say otherwise are history.
- Numbers taken: WARN 183 to 185. The next free one is 186 (`JWTValidationLogMessages` lines 642 to 663). `TokenSheriff_Q-109` is
  free.
- Deliverable 1: the proof is checked in another order now: thumbprint, claims, signature, `jti` (VALIDATION-8.7 states it).
  `DpopSchemeRule.judge` is at line 187 of `DpopProofValidator`, the header checks start at line 392. Put `crit` there.
- Deliverable 2: a cache hit whose signing key is gone is a new refusal. It writes the `kid` and no issuer
  (`TokenSignatureValidator` lines 176 to 181 and 507 to 511).
- Deliverable 4: `validateSignature` returns `VerifiedSignature`. An RSA key that names an `alg` takes that `alg` only, so a test
  must match key and algorithm. The gap for ECDSA is open.
- Deliverable 6, partly done: brackets and escaped quotes in strings, and both sides of the array limit (`JsonStructureBoundsTest`).
  Still without a test, as far as a search shows: HS or `none` in a custom list, a blank `sub` or `sid`, the IV length, an oversized
  decoded proof part, a key id of 100 and 101, RSA 2047 bits, a multi-byte token at the size limit, a cache entry of another token.
- Deliverable 7, partly done: the Ed448 key (`JwkKeyHandlerTest`, `UnusableKeyRefusalTest`). Left: `JsonCollectionMapper`.
- Deliverable 8: the signature decode fix it reverts exists now (`StrictBase64Url` and the catch at line 786 of
  `DpopProofValidator`). `UncheckedThrowBoundaryTest` has one more exemption for it.
- Deliverable 21: the WARN heading reads 100-185. Row 176 now stands after 185. The rest of the deliverable is open.
- Deliverable 23: D5, DP1 and DP2 of the threat model were rewritten; the totals stay 44 of 47. The decompression limit is cited to
  `JweDecryptorRefusalTest`, a component test.
- Deliverable 25: VALIDATION-8.7 gained four points and still does not name `htm` and `htu`.
- Deliverable 26, partly done: `DpopConfig` no longer says "nonce cache"; one such wording is left in the Javadoc of
  `TokenValidator` (line 418). The other places stand.
- Deliverables 27, 29 and 30: `AccessTokenCacheTest` calls a generator without the annotation; `JweTestTokenFactory` keeps its silent
  RS256 default; `DpopProofRefusalTest` and `JweDecryptorRefusalTest` brought more private helpers for proofs and Base64.
- Deliverable 31: `DpopProofValidator` has a package-private constructor with a `Clock`: take its form. The clock of
  `AccessTokenCache` is still fixed, and its `get` and `put` have new parameters.

Read again at `16778015` (2027-01-02), after #1125, #1126 and #1120 (PLAN-15) landed. Only the claims that cite a changed file
were read; all of them hold.

- `dsl-json` is 2.2.0: a member name written with an escape is the same member as its plain form, in the JWT header too
  (`NonValidatingJwtParserTest`, `security-reference.adoc`). Deliverable 1: test `crit` with an escaped name as well.
- Deliverable 2, one more refusal that is recorded wrongly (L3-2 of `landings/PLAN-15.md`): `WellKnownConfigurationConverter`
  (lines 195 to 204) looks for "Digits buffer limit exceeded", but both library versions write "Too many digits detected in number". A
  discovery document with an over-long number is refused, but logged as a plain parse failure and not counted. Check the three texts
  against the library, correct them, and pin each with a test that reaches the limit.
- `NonValidatingJwtParserTest` grew by eleven lines above line 170; the line numbers after it have moved by that.

## Claim Labels

- OBSERVED: `JwtHeader` has the components `alg, typ, kid, jwk, cty, enc, zip, epk, apu, apv` and no `crit` — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/json/JwtHeader.java` § `JwtHeader`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwtHeader.java lines 76-87: components alg, typ, kid, jwk, cty, enc, zip, epk, apu, apv; no crit
- OBSERVED: the proof check throws without a log call when URL or method is missing — read at
  `.../validation/dpop/DpopProofValidator.java` § `validateHtuHtm` (lines 431-438)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:523-531: a missing URL or method counts DPOP_PROOF_INVALID and throws, no LOGGER call
- OBSERVED: the invalid signature record carries the fixed text only — read at
  `.../validation/pipeline/validator/TokenSignatureValidator.java` (lines 200-213)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSignatureValidator.java:254 logs WARN-182 with the fixed text only, no issuer or kid
- OBSERVED: both issuer cases end in `issuerNotFound` — read at `.../validation/IssuerConfigCache.java` § `resolveConfig`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: IssuerConfigCache.java:217-241 and 375-384 unknown and unhealthy issuer both end in issuerNotFound with NO_ISSUER_CONFIG and one text
- OBSERVED: the problem detail mapper writes no record — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/error/ProblemDetailExceptionMapper.java`
  § `toResponse`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ProblemDetailExceptionMapper.java:57-89
- OBSERVED: `DecodedJwt.toString` prints signature and parts — read at `.../validation/pipeline/DecodedJwt.java`
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: DecodedJwt.java:188-190 prints the claim count and the token length only; see the notes
- OBSERVED: the tamper test excludes the three ECDSA algorithms — read at
  `.../validation/pipeline/validator/TokenSignatureValidatorAlgorithmTest.java` § `shouldRejectTokenWithTamperedSignature`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSignatureValidatorAlgorithmTest.java:122: the tamper test names RS and PS only
- HYPOTHESIS: no code reads `crit` anywhere, including the client module — confirm by a search (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git grep -w crit over java, adoc and json outside .plan: no hit in any module, client included
- HYPOTHESIS: a `crit` array does not parse into a `String` component of the DSL-JSON record — confirm the type
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a run of the DSL-JSON converter; no test found that binds an array to a String header member (JwtHeader.java lines 76-87)
- Verify-first clause (part A): check whether PLAN-22 of `client-framework-aspects` has landed and re-read the header validator.
- OBSERVED: the header map stores by case-insensitive `put`, replacing the earlier values —
  `.../validation/domain/context/AccessTokenRequest.java` (line 71)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: RequestHeaders.java:52-62 merges the values of names that differ only in case; AccessTokenRequest.java:71 calls RequestHeaders.normalise
- OBSERVED: the guard's Javadoc claims the class of failure is removed by construction —
  `.../token/architecture/UncheckedThrowBoundaryTest.java` (line 43)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: UncheckedThrowBoundaryTest.java:43 still says the class of failure is removed by construction
- HYPOTHESIS: no test reaches the branches listed in deliverable 6 (report search) — search again per item (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: Some listed branches are tested (JsonStructureBoundsTest.java:36 and 52); the notes name what is left
- HYPOTHESIS: no caller relies on the later header value replacing the earlier one — confirm (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BearerTokenProducer.java:356
- Verify-first clause (part B): the earlier plans add tests for some of these items; drop each one they already cover.
- OBSERVED: the factory test starts loaders for `https://example.com` — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/JwksLoaderFactoryTest.java`
  § the two HTTP cases (lines 68 and 88)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwksLoaderFactoryTest.java lines 68 and 88 configure loaders for https://example.com
- OBSERVED: a metric test asserts a duration of zero or more — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/TokenValidatorMetricsTest.java` (line 194)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidatorMetricsTest.java line 194: assertTrue(issuerExtraction.toNanos() >= 0)
- OBSERVED: the test key pair is generated on first use — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/test/InMemoryKeyMaterialHandler.java` (line 159)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: InMemoryKeyMaterialHandler.java lines 98-99 and 158-159: a key pair is generated on first request by computeIfAbsent
- OBSERVED: the resource directory holds `KeyPair.keystore`, `.!9387!KeyPair.keystore` and seven JSON files — listed at
  `token-sheriff-validation/src/test/resources/token/`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git ls-files of src/test/resources/token: KeyPair.keystore, .!9387!KeyPair.keystore and seven JSON files
- HYPOTHESIS: nothing refers to a file of the resource directory — the report says so; confirm/refute with a search over all
  modules before deleting (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git grep over all modules outside .plan for the nine file names and for a token/ resource path finds no reference
- HYPOTHESIS: the rows of TB-11 to TB-13 still stand after the earlier plans changed these test classes — confirm/refute class
  by class (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Finding rows not among the inputs. Named cases still stand: ClientConfusionAttackTest 111-139 identical pair, HttpJwksLoaderGracePeriodTest 320 WILL FAIL
- Verify-first clause (part C): go through the finding lists against the current tree first and drop what an earlier plan has settled.
- OBSERVED: the embedded key test ends in a `>= 0` assertion — read at
  `.../validation/security/EmbeddedJwkAttackTest.java` (line 91)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: EmbeddedJwkAttackTest.java line 91: asserts the SIGNATURE_VALIDATION_FAILED count >= 0
- OBSERVED: the builder test asserts inside `executor.submit` — read at `.../validation/pipeline/TokenBuilderTest.java`
  (line 439)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenBuilderTest.java:439-467 executor.submit holds the assertions and its Future is never read
- OBSERVED: three tests only check that the event is not null — `.../validation/pipeline/NonValidatingJwtParserTest.java`
  (lines 224, 254, 895)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParserTest.java:235, 265 and 914: assertNotNull(exception.getEventType())
- HYPOTHESIS: the classes and lines listed in TA-14 are complete — search for further negative tests without an event
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The TA-14 list of classes and lines is in the source report, which is not among the inputs, so completeness cannot be compared
- Verify-first clause (part D): other plans of this epic add tests in these classes; re-read each class before editing it.
- OBSERVED: the layering test has two rules and its Javadoc leaves out `http` — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/CommonsLayeringTest.java`
  § the rules (lines 30 to 49)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CommonsLayeringTest.java lines 39-49: two rules; Javadoc lines 30-31 list transport, error, events, metrics and omit http
- OBSERVED: the document claims commons depends only on the JDK, `cui-http` and `cui-tooling` — read at
  `doc/commons/architecture.adoc` § dependency rules (lines 142 to 151)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/commons/architecture.adoc:142-143: commons may depend only on the JDK, cui-http, cui-tooling
- OBSERVED: the threat model names `wellknown` — read at `doc/commons/threat-model.adoc` § scope (line 33)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/commons/threat-model.adoc:33 still names validation-side wellknown and jwks.http transport code
- OBSERVED: the session document and the mapping cite the session rule — found at `doc/session/architecture.adoc` (line 807)
  and `doc/developer/test-impl-mapping.adoc` (line 813)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/session/architecture.adoc:807 and doc/developer/test-impl-mapping.adoc:927 cite SessionDependencyDirectionTest
- OBSERVED: the deployment processor defines a `TokenSheriff_Q_D` record — read at
  `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java`
  § the log record (line 124)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSheriffProcessor.java:144-148
- OBSERVED: the WARN heading names 156 as the only retired identifier — read at `doc/LogMessages.adoc` § `WARN Level`
  (line 53)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: doc/LogMessages.adoc:53 reads WARN Level (100-185) and names the retired identifiers; see the notes
- HYPOTHESIS: identifiers 5, 6 and 121 are unused — the report says so; confirm/refute in the log message classes
  (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Statement stands at 3d3ae043
- HYPOTHESIS: an allow-list rule has to name DSL-JSON, JSpecify and Lombok besides the three — confirm/refute by running the
  rule over `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/` (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: By reading; ArchUnit was not run
- Verify-first clause (part E): check each document statement against the tree after the earlier plans; drop what they corrected.
- OBSERVED: E4 says there is no public decode-without-verify API — read at `doc/validation/threat-model.adoc` (lines 274-277)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/threat-model.adoc:276-278: E4 still says there is no public decode-without-verify API
- OBSERVED: `createRefreshToken` returns claims without a signature check — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/TokenValidator.java` § `createRefreshToken`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidator.java:551 createRefreshToken; RefreshTokenValidationPipeline.java:98 uses decodeOpaqueToken, no signature check
- OBSERVED: the coverage table counts 44 of 46 threats — read at `doc/validation/threat-model.adoc` (lines 397-428)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: doc/validation/threat-model.adoc:404-418 counts 44 of 47 threats, not 44 of 46; see the notes
- OBSERVED: VALIDATION-12.5 gives a range of 20,000 to 22,000 operations per second — read at
  `doc/validation/requirements.adoc` § `VALIDATION-12.5`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/requirements.adoc:935: VALIDATION-12.5 still says 20,000-22,000 ops/s
- OBSERVED: statements on `sub` are in `doc/validation/faq/keycloak.adoc` (lines 26, 45) and
  `doc/validation/security-reference.adoc` (line 37)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/validation/faq/keycloak.adoc:26 and 45, doc/validation/security-reference.adoc:37 still tie sub to RFC 7519
- HYPOTHESIS: the list of weak rows in the report is complete — the verification says it is not; check every row
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Cannot be settled by reading
- HYPOTHESIS: no production code outside the validation module uses `NonValidatingJwtParser` — confirm by a search
  (verify-at-outline)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParser occurs in main sources of token-sheriff-validation only
- Verify-first clause (part F): re-read each of the nine Javadoc places after the code plans have landed.
- OBSERVED: three generators shuffle without a random source — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/test/generator/ScopeGenerator.java` (line 77),
  `RoleGenerator.java` (line 72), `GroupGenerator.java` (line 73)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Collections.shuffle without Random: ScopeGenerator.java line 77, RoleGenerator.java line 72, GroupGenerator.java line 73
- OBSERVED: the fixture has a fixed subject and writes `scope` as a list — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/test/TestTokenHolder.java`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TestTokenHolder.java line 526 fixed test-subject; lines 602-603 store scope as a list, written as a list at line 184
- OBSERVED: the module publishes a test artifact — read at `token-sheriff-validation/pom.xml` (from line 155)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-validation/pom.xml:166-187 builds a test-jar with classifier generators
- OBSERVED: the dispatcher gate goes on silently after ten seconds — read at
  `.../validation/test/dispatcher/TokenDispatcher.java` § `awaitGate`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenDispatcher.java lines 229-238: gate.await(10, SECONDS) result ignored
- OBSERVED: the pipeline holds a fixed system clock field — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenValidationPipeline.java:111: private final Clock clock = Clock.systemDefaultZone()
- HYPOTHESIS: the counts of classes and copied helpers in TA-15 and TA-18 — recount at the start (verify-at-outline)
  - verdict: contradicted | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 27). Read: Search finds 16 test classes calling token generators without @EnableGeneratorController, 19 with @TestTokenSource-only users; TA-15 says 14
- Verify-first clause (part G): list every user of `TestTokenHolder` outside the module before its defaults change.

## Expected Surface

- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/json/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/DpopProofValidator.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwe/JweDecryptor.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfigCache.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/WellKnownConfigurationConverter.java` (deliverable 2, note at `16778015`)
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/events/SecurityEventCounter.java` (new event)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/error/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/ClientExceptionMapper.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/domain/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/dpop/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwe/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/error/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/`
- OBSERVED: `doc/validation/threat-model.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/security/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/logout/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/cache/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/UncheckedThrowBoundaryTest.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/context/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/transport/`
- OBSERVED: `token-sheriff-validation/src/test/resources/token/`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/test/` (`TokenSecurityPropertiesTest`)
- OBSERVED: `doc/validation/security-reference.adoc`
- OBSERVED: `doc/validation/cve-lessons-register.adoc`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/LogMessageIdentifierUniquenessTest.java`
- OBSERVED: `doc/commons/`
- OBSERVED: `doc/session/architecture.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `doc/validation/faq/keycloak.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/doc/integration/metrics-integration.adoc`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/cache/AccessTokenCacheConfig.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/key/JWKSKeyLoader.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/security/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/cache/AccessTokenCache.java`
- OBSERVED: `AGENTS.md` [append]
- HYPOTHESIS: `token-sheriff-client/src/test/java/` (users of the fixture and the tamper helper)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/` (users of the fixture)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/TokenSheriffQuarkusLogMessages.java` (deliverable 2: the new record of `ProblemDetailExceptionMapper`) [append]
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java` (deliverable 2: the client extension has no log message class, so the record of `ClientExceptionMapper` goes here or into a new class there) [append]

## Dependencies and Sequencing

- Depends on: PLAN-04, PLAN-06
- Order inside the plan: part F follows part A; part G follows parts B and D. The order of the deliverables keeps this.
- Order (part A): after PLAN-06 (part B).
- Sequencing (part A): `crit` is checked in `validateDpopProofHeaderAndSignature`, which that plan reorders.
- Overlaps with (part A): `PLAN-06 (part D)`, `PLAN-06 (part E)`, `PLAN-06 (part C)` (same classes, other methods),
  `part D of this plan`, `part B of this plan` (pipeline tests) and `part F of this plan`, which starts after this part.
- Adjacent to (part A): SA-1 / PLAN-22 of `client-framework-aspects` (`TokenHeaderValidator`, `expected-token-type`);
  the key loading and configuration work (PLAN-04, PLAN-08) (VS-15, `IssuerConfigCache`, log catalogue).
- Order (part B): after PLAN-06 (part A) and PLAN-06 (part B).
- Sequencing (part B): the mutation test stays red until their refusals exist, and the OKP length case tests the first.
- Overlaps with (part B): `part D of this plan` (`TokenStringValidatorTest`, `NonValidatingJwtParserTest`, other
  methods); `part G of this plan` starts after this part.
- Adjacent to (part B): The key loading and configuration work (PLAN-04, PLAN-08) (VS-16, VS-30, TB findings).
- Order (part C): after PLAN-04 (part D).
- Sequencing (part C): that plan, and the loader and issuer plans before it, change loader, issuer and parser limit
  tests first.
- Overlaps with (part C): the other parts of this topic area in the test tree. The token pipeline workstream changes
  `TokenValidatorTest` and `TokenValidatorJweTest` too.
- Adjacent to (part C): SA-1 / PLAN-22 of `client-framework-aspects`; its pair matrix test stays as that plan left it.
- Overlaps with (part D): the same test classes or documents are touched by `PLAN-06 (part F)`, `PLAN-06 (part C)`,
  `PLAN-06 (part A)`, `PLAN-06 (part E)`, `PLAN-06 (part D)`, `part A of this plan`, `part B of this plan` and `part F
  of this plan`, each in other methods or rows; `part G of this plan` starts after this part.
- Adjacent to (part D): SA-1 / PLAN-22 of `client-framework-aspects` (`TokenHeaderValidatorTest`); TB findings of the
  key loading and configuration work (PLAN-04, PLAN-08).
- Order (part E): after PLAN-04 (part H).
- Sequencing (part E): the level guard fails until that plan has settled TokenSheriff-200, and both edit
  `doc/LogMessages.adoc`.
- Overlaps with (part E): PLAN-04 (part B) and PLAN-04 (part D) (commons documents), not ordered.
- Adjacent to (part E): the client, session and BFF workstreams, which change `doc/session/architecture.adoc` and the
  module guards of their own modules; not adjacent to PLAN-22 of `client-framework-aspects`.
- Order (part F): after PLAN-06 (part A), PLAN-06 (part B), PLAN-06 (part C), PLAN-06 (part F) and part A of this plan.
- Sequencing (part F): the Javadoc statements and the threat model have to describe the code those plans leave.
- Overlaps with (part F): `part D of this plan` (security reference, CVE register, other rows) and `PLAN-06 (part E)`
  (requirements).
- Adjacent to (part F): the key loading and configuration work (PLAN-04, PLAN-08) for VS-29 (`IssuerConfig` Javadoc,
  TokenSheriff-131); SA-1 / PLAN-22 of `client-framework-aspects` on threat row S5 and VALIDATION-8.6.
- Order (part G): after part D of this plan, part B of this plan and PLAN-06 (part F).
- Sequencing (part G): helpers and doubled tests move in classes the two test plans edit; the clock goes into classes
  the cache plan changes.
- Overlaps with (part G): every other part of this topic area that adds tests with the shared fixtures; best run last.
- Adjacent to (part G): every test plan of the key loading and configuration work (PLAN-04, PLAN-08) and of the client
  and Quarkus workstreams, because they use the same fixtures.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-08-validation-refusals-tests-documents.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
