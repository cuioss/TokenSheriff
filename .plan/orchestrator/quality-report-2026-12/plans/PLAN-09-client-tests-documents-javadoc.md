# PLAN-09: Client: test gaps, refusal tests, texts and Javadoc references

epic: quality-report-2026-12
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 12 deliverables in 4 parts, one part per topic. Each part names the findings of the quality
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

After the two code plans of `token-sheriff-client`, tests of the lifecycle and of the refusals are missing, texts about
tests and refresh are out of date, and Javadoc references point to nothing. This plan closes these findings; it changes
tests, documents and Javadoc.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 5: Client test gaps of the refresh path and of the refusals.** A change that breaks a
  refresh rule, a revocation, a lock or a refusal turns the build red. Scope: TL-4, TL-6, TL-7, TL-8, TL-11, TL-17,
  TL-18, TL-14 and TL-16 of the quality report of December 2026. It changes tests and one coverage gate. It leaves out
  the Javadoc references (CL-18, part C of this plan) and the test findings that belong to a code fix of another plan.
- **Part B, deliverables 6 to 8: Make the test claims and the refresh texts of the client true.** The test strategy and
  the threat model cite tests that do not exist or do something else, planning leftovers and a table kept twice remain,
  and the Javadoc of the refresh classification contradicts itself. This part makes each of these texts true. Scope:
  This part closes DC-5, TF-6, DC-22 and CF-20 of the quality report of December 2026. It changes documents and Javadoc
  only. The mix-up documents are with PLAN-01 (part A); storage, pending logins and DPoP with PLAN-05 (part C).
- **Part C, deliverable 9: Javadoc and comment references of the client module.** The published Javadoc points at the
  right requirements and sections, promises only what the code does, and carries no label that nobody can look up.
  Scope: CL-18 of the quality report of December 2026. It changes Javadoc and comments only. It leaves out every Javadoc
  statement that belongs to a code change of another plan.
- **Part D, deliverables 10 to 12: Make the client refusal and attack tests able to fail (TF-10, CF-18, TF-13).** The
  client credentials request is not compared, its sender constraint is never exercised, some attack sweeps never reach a
  parser, and several refusals are asserted by exception type only. This part adds the missing assertions. Scope: This
  part closes TF-10, CF-18, TF-13 and TF-14 of the quality report of December 2026. It changes tests only. TF-4, TF-8,
  TF-15 and TF-16 belong to PLAN-01 (part B), which edits other test classes.

## Deliverables

1. **The coverage gate measures the classes that decide about a refresh.** TL-4, `test-review-client.adoc` § TL-4. The list of
   the execution `refresh-path-coverage-check` lacks `TokenLifecycleManager`, `StoredToken`, `RevocationClient` and
   `RefreshDisposition.WriteOutcome`. `RefreshPathCoverageGuardTest` must change in the same step: it reads top-level classes
   only, and an entry starting with `Token` makes it demand further classes. Run the negative control the build file demands.
   Ask the operator: add the four classes to the gate (recommended), or state in ADR-0003 why they are not covered?
   Done-when: the four classes are in the gate, the gate and the guard pass, and the gate fails when the tests of one of them are
   left out locally.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
2. **Revocation is checked in full, also when it fails or is not offered.** TL-6, TL-7 and TL-8, `test-review-client.adoc`
   § TL-6, § TL-7, § TL-8. The doubles record the token only. Record all four arguments and check them in a reuse case and an
   orphaned-successor case. Repeat the reseed case with a revocation that throws, and expect the newer grant to stay. Run both
   cases with provider metadata without a revocation endpoint. Assert a failure count of 0 in the reuse case of
   `RefreshLifecycleSpecIT`.
   Done-when: the new cases pass; a changed hint or endpoint makes one fail, and so does a removed endpoint check.
   - Skills: pm-dev-java:junit-core, pm-dev-java:junit-integration
   - Persona: module-tester
3. **The thread safety promises have tests.** TL-11 and TL-17, `test-review-client.adoc` § TL-11, § TL-17. Repeat the body of
   `RefreshConcurrencyTest` about 20 times with fresh families. Add many sessions on one manager with a small family bound, and
   several threads on one proof generator. Let `StorageIsolationTest` read its futures and also retrieve and remove. Move
   `shouldNotMisclassifyBenignRaceAsReuse` to the join hook of the single flight.
   Done-when: the tests pass repeatedly; with a synchronisation wrapper or the lock removed locally, the matching test fails.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
4. **Identity comparisons are pinned as exact.** TL-18, `test-review-client.adoc` § TL-18. Add to every mismatch test of `state`,
   `nonce`, `sub` and `jkt` two near misses: the right value with one letter in the other case, and with a trailing space. The
   places are `CallbackHandler`, `IdTokenValidationBridge`, `SubBindingValidator`, `StoredToken`, `RefreshResultVerifier`,
   `StepUpResultVerifier` and `TokenEndpointClient`.
   Done-when: all near misses are refused, which holds at `04ecda64`; with any one of these comparisons made case-insensitive
   locally, a test fails.
   - Skills: pm-dev-java:junit-core
   - Persona: module-tester
5. **The refusal tests check why.** TL-14 and TL-16, `test-review-client.adoc` § TL-14, § TL-16. Check the cause text for the
   host name and for the chain in the two TLS tests, and add a refusal by a configured `SSLContext` that trusts another
   certificate. `PostLogoutRedirectAttackDatabaseTest` sends attack strings to an exact set lookup and expects any
   `RuntimeException`: put the strings onto the registered address, or remove the class, and expect the documented exception.
   Done-when: each TLS test names its cause and fails on a timeout; the redirect test expects one exception type or is gone.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
6. **Say what each named test proves** (`documentation-review.adoc` § DC-5, `test-review-client.adoc` § TF-6). In
   `test-strategy.adoc` and `threat-model.adoc`: `TokenDispatcher` never reads the request, so it neither rejects a wrong
   verifier nor asserts the client authentication method; no dispatcher emits tampered claims; no client integration test runs
   against Dex or Zitadel; the mix-up test uses two realms of one Keycloak; no integration test calls `verifyResult`; the
   dispatcher case for a missing `S256` checks a warning; the `request_uri` leak claim rests on the push test of the flow; the
   attack corpora do not reject every variant; not all mock endpoints use TLS; the simulators are partly the tests' own; two
   named test utilities are unused; the step-up row is not a connected test. Correct each row from the test as it then is and
   name the test method behind it. For CLIENT-9 name the comparison of the whole token request in
   `ResourceIndicatorWireFormatTest`. Write no new test.
   Done-when: every test class and method named in the two documents exists, and no statement above remains.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
7. **Remove planning leftovers and the double table** (`documentation-review.adoc` § DC-22). Remove "Plans 01-06" from
   `architecture.adoc` and `references.adoc`; explain or drop the increment column of the traceability matrix; turn the
   `Refresh` cell of the lifecycle table in `token-handling.adoc` into a section and fix the references to "the row above"; keep
   the refresh disposition table in one place, linked from the other; bring the layer diagram of the client tests up to the
   current requirements. Change no rule while moving text.
   Done-when: the two documents name no plan number, the matrix has no unexplained column, and the table exists once.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
8. **Describe the refresh kinds once** (`code-review-client.adoc` § CF-20). `RefreshFailureClassification` says that a
   `PRE_REDEMPTION` request never reached processing and, lines later, that the server may have rotated. `RefreshFlow`,
   `RedeemedRefreshFailure` and `RedeemedResponseException` say the same or "untouched". The counts are wrong ("not a fourth
   situation" beside four kinds, "all three", "splits into two" with three, "four cases" with five). Describe the kinds in
   `RefreshFailureClassification`, link to it, and say "no evidence that the server processed the grant" everywhere.
   Done-when: a read of the five files finds none of these sentences and one description of the kinds.
   - Skills: pm-dev-java:javadoc
   - Persona: documenter
9. **Javadoc references are right and undefined labels are gone.** CL-18, `code-review-client.adoc` § CL-18. Reuse detection is
   `CLIENT-22`, not `CLIENT-5` (`TokenLifecycleManager`, `RefreshAdversarialTest`); `FlowContext` cites `CLIENT-5` for `state`,
   which is right. `DpopProofGenerator` remembers the last 10,000 `jti` only. The subject hash of `StoredToken` is 32 bits of
   SHA-256, not "non-reversible". `RefreshTokenFamily` points to section 4.13 of the security BCP, not 4.14.2. Remove the labels
   of old reviews (`H8`, `L11`, `M7`, "design fork 2" and the like) from the main code of the client, keeping the sentences.
   Done-when: a search of the client main tree finds none of these labels and `CLIENT-5` only where `state` is meant; the diff
   changes no code.
   - Skills: pm-dev-java:javadoc
   - Persona: documenter
10. **Compare the client credentials request and cover its constraint** (`test-review-client.adoc` § TF-10,
    `code-review-client.adoc` § CF-18). The `scope` value is never compared. No test builds `ClientCredentialsFlow` with a sender
    constraint. Compare the whole set of name and value pairs for no scope, one and two scopes. Add a test that expects a DPoP
    proof on the request, one that expects a refusal of a `Bearer` answer, and one for a missing token endpoint.
    Done-when: with another scope value sent, and with the constraint dropped in the flow, a test fails.
    - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
    - Persona: module-tester
11. **Give the attack sweeps a parser to reach** (`test-review-client.adoc` § TF-13). `FetchPathAttackDatabaseTest` and
    `RetrievalParsingAttackDatabaseTest` serve payloads that are not JSON and assert no reason. The raw-header sweeps of
    `StepUpChallengeAttackDatabaseTest` and `InsufficientScopeChallengeAttackDatabaseTest` fail at the word `Bearer`. The
    `acr_values` case counts text in the address. `CallbackParametersAttackDatabaseTest` compares each payload with a random
    `state` it can never match. Embed payloads as a JSON string value and as an `auth-param` value of a valid challenge, assert
    the stored value or the reason, and drop the raw sweeps or name them for what they check. Cover the userinfo answer too.
    Done-when: each sweep asserts a stored value or a named reason, and `FetchPathAttackDatabaseTest` has a positive case.
    - Skills: pm-dev-java:junit-core, pm-dev-java:java-security, pm-dev-java-cui:cui-http-testing
    - Persona: security-expert
12. **Assert why a call was refused** (`test-review-client.adoc` § TF-14). Assert the fixed message part, and for the cleartext
    token endpoint also that the server was not called, in: `DiscoveryAdversarialTest` (server error, invalid JSON),
    `TokenEndpointTransportControlTest`, `TokenResponseAdversarialTest` (missing token, size, token type, not-a-scope refusal),
    `EndpointSchemePolicyTest`, the issuer refusals of `ClientConfigurationTest`, the OAuth error cases of
    `ClientCredentialsFlowTest` and `RefreshFlowTest`, and the absent `auth_time` case of
    `StepUpResultVerifierStoredSessionTest`. A case an earlier plan already gave a message is left as it is.
    Done-when: none of the named cases asserts the exception type alone.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester

Done-when for part A (deliverables 1 to 5): the build of `token-sheriff-client` and of the modules that depend on it
passes; the integration tests pass where the change can reach them; Sonar open new-code findings are read at head
(`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding ids are named in
the PR.

Done-when for part B (deliverables 6 to 8): the Maven build of `token-sheriff-client` passes with Javadoc generation,
the changed documents render and their cross-references resolve; new-code Sonar findings are read at the head (`unknown`
if unread, never `0`); every review comment is answered and resolved; the PR names every finding id.

Done-when for part C (deliverable 9): the build of `token-sheriff-client` passes; Sonar open new-code findings are read
at head (`unknown` for a failed read, never `0`); every review comment is answered and resolved; the finding id is named
in the PR.

Done-when for part D (deliverables 10 to 12): the Maven build of `token-sheriff-client` passes and its coverage does not
fall; new-code Sonar findings are read at the head (`unknown` if unread, never `0`); every review comment is answered
and resolved; the PR names every finding id.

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
- A finding of this plan that turns out fixed or wrong at the start is dropped and named in the inbox message.
- Size: the pull request changes at most 100 files, the review limit of CodeRabbit. Count the changed files against
  `main` before each push. When the next deliverable would pass the limit, stop at a deliverable boundary, land what is
  complete, and name every deliverable left out in the pull request and in the inbox message; the orchestrator stages
  them as a follow-up plan. Do not cut a deliverable short to save files.
- Work the parts in the order of the deliverables and commit per part, so that a part left out for the size limit takes
  no other part with it.
- Part A: A test that shows a production defect is not weakened: report the defect in the inbox message.
- Part B: Documents and Javadoc only. A statement that turns out to need a code change is reported in the inbox message.
- Part C: No new dependency, no new public API and no new setting.
- Part D: Tests only. A test that shows a defect in the code is reported in the inbox message, not fixed in silence; a
  fix that is needed to keep the build green is named in the pull request.
- Part D: A test class that is new or grows stays at or below 500 lines where possible.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No deliverable is done on `main`. Since `04ecda64` the client changed only in `PrivateKeyJwtAuth`, its key-fit test
  and the flood test of #1086 (a log level); of the client documents only one paragraph of `requirements.adoc`.
- Refuted, deliverables 6, 7 and 9: tests do read these documents. `RequirementIdIntegrityTest` (line 78) and
  `DocumentedPackagePatternTest` in `token-sheriff-validation` read every `.adoc`, `.md`, `.java` and `.svg` file for
  requirement ids, ranges, links into `requirements.adoc` and package patterns. Run the tests of that module after
  editing a document, the diagram or the client Javadoc, not only the client build.
- Refuted, deliverable 9: the labels are in more files than Expected Surface listed. `CallbackHandler` carries `C-7`
  and `EndpointQuery` carries `C-4`; no document defines these labels, so they belong to the labels to remove.
  `TokenLifecycleManager` (line 1683) uses the wording that the deliverable corrects in `StoredToken`. The three files
  are now in Expected Surface.
- Deliverable 1: leg (a) of `RefreshPathCoverageGuardTest` resolves includes against top-level types only (lines 92 to
  96 and 127 to 129). An include for `RefreshDisposition.WriteOutcome` fails it until the guard accepts nested types.
- Deliverable 3: the constructor bound to a family is package-private in the `lifecycle` package, so the case with
  many sessions cannot live in `RefreshConcurrencyTest` (package `token`). Put it in a test of the `lifecycle`
  package.
- Deliverable 7: the copy of the disposition table in `doc/client/requirements.adoc` (lines 1219 to 1235) is the text
  of CLIENT-38 ("MUST hold exactly these rows"). Keep that copy and replace the one in `token-handling.adoc` (from
  line 244) by a link, so that no rule changes.
- Claim on RFC 9700 (deliverable 9): the repository cites section 4.14 in `requirements.adoc` (line 612) and 4.14.2 in
  ADR-0010 and `TokenLifecycleManager`, while `RefreshTokenFamily` (line 61) says 4.13. Check the section in the RFC
  itself before changing it.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done; 9 and 12 have small parts done by #1095.
- It follows PLAN-05, which now holds the former part F of PLAN-01 as its part G. The sweep of TF-13 follows the strict mode
  of that part.
- Deliverable 4: new exact comparisons are `ProviderBinding` (62, 85), `IdTokenValidationBridge` (107, 117) and `IssValidator`
  (82). A `state` mismatch logs WARN 123 with a static rate limit; reset it in tests.
- Deliverables 2 and 10: revocation and client credentials compare the issuer of the provider document first; fixtures
  need `ClientFixtures`.
- Deliverable 7: the CLIENT-38 table is at `requirements.adoc` 1284 to 1297; the diagram has to consider ids up to CLIENT-41.
- Deliverable 11: a payload that is no JSON is refused by `JsonShapeScan` before the parser, with fixed texts. An attack
  string must be a valid JSON string to reach the parser. The callback is checked for single use, `state`, then `iss`.
- Deliverable 6: the rows of `threat-model.adoc` are at 528 and 538.

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.


Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- PLAN-05 has landed (#1100, #1107), so this plan can start. It changed most client classes and documents cited here: search by
  symbol, not by line.
- Refuted, the claim that no client credentials test passes a constraint: `TokenEndpointAssertionRetryTest` runs that flow with a
  DPoP constraint. Still open: no such test compares the `scope` value.
- The refresh sentences of CF-20: `RedeemedResponseException` and `RedeemedRefreshFailure` were reworded by #1100. Read them
  first; correct only what is still wrong.
- Added from the landing of PLAN-05, all in files of this plan: `TokenLifecycleManager.needsRefresh` says `false` only when no
  token is held, but a held token far from its expiry gives `false` too; the class comment (line 106) and
  `RefreshRedemption.rotationUnknown` name an unparseable answer as the only case with unknown rotation, but a parsed and refused
  answer without a refresh token is one too; CLIENT-12 says a leading minus sign is refused, but `max_age=-0` reads as 0.
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

## Claim Labels

- OBSERVED: the gate names fifteen classes and not these four — read at `token-sheriff-client/pom.xml` (lines 354-389)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-client/pom.xml:364-378 lists 15 classes; TokenLifecycleManager, StoredToken, RevocationClient and RefreshDisposition.WriteOutcome are not among them
- OBSERVED: the guard judges top-level classes and the first word of a name per guarded package — read at
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/RefreshPathCoverageGuardTest.java` (lines 88-183)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshPathCoverageGuardTest.java:154-174,300-305: top-level types only; first camel word, matched against all guarded packages (packages and words are pooled)
- OBSERVED: the seven comparisons are exact — read at, under `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/`,
  `flow/CallbackHandler.java` (96), `token/IdTokenValidationBridge.java` (256), `token/SubBindingValidator.java` (65),
  `lifecycle/StoredToken.java` (222), `flow/RefreshResultVerifier.java` (169), `flow/StepUpResultVerifier.java` (438) and
  `flow/TokenEndpointClient.java` (391)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: MessageDigest.isEqual in CallbackHandler:155, IdTokenValidationBridge:220, SubBindingValidator:65, StoredToken:224, RefreshResultVerifier:184, StepUpResultVerifier:524
- OBSERVED: the redirect test expects any `RuntimeException` — read at
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/PostLogoutRedirectAttackDatabaseTest.java` (73-81)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: PostLogoutRedirectAttackDatabaseTest.java:79 is assertThrows(RuntimeException.class, () -> validator.validate(attackPayload))
- HYPOTHESIS: the four classes meet the gate's floors without new tests — confirm/refute at `token-sheriff-client/pom.xml`
  with the coverage run (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: token-sheriff-client/pom.xml:380-390 sets BRANCH 0.80 and INSTRUCTION 0.90; whether the four classes meet them needs a coverage run
- HYPOTHESIS: the gaps of TL-6, TL-7, TL-8, TL-11 and TL-14 are as the report's mutants showed — confirm by the same mutant
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs mutants; RefreshTestSupport.java:145-147 still records the token only
- HYPOTHESIS: the manager has a way to set a small family bound in a test — confirm/refute at
  `TokenLifecycleManagerFamilyEvictionTest` (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Package-private constructor with maxTrackedFamilies at TokenLifecycleManager.java:349; TokenLifecycleManagerFamilyEvictionTest.java:47 passes SMALL_CAP
- Verify-first clause (part A): the earlier plans change classes named here; re-read each target before writing its test.
- OBSERVED: the threat model says `TokenDispatcher` asserts the client authentication method and two dispatchers emit tampered claims — read at `doc/client/threat-model.adoc` (lines 522, 532)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/client/threat-model.adoc:541 says TokenDispatcher asserts the client-auth method; line 551 says TokenDispatcher and UserInfoDispatcher emit tampered claims (was 522, 532)
- OBSERVED: only two integration test classes use `TestProviders`, both outside the client, and none calls `verifyResult` — read by search under `token-sheriff-quarkus-parent/` for `*IT.java`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Only BearerAuthSpecIT and TokenValidationSpecIT use TestProviders; no integration test calls verifyResult
- OBSERVED: the part numbers stand — read at `doc/client/architecture.adoc` (line 330) and `doc/client/references.adoc` (line 162)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/client/architecture.adoc:330 and doc/client/references.adoc:167 still say future work beyond Plans 01-06
- OBSERVED: the diagram groups end at `CLIENT-20..25` beside `CLIENT-28` — read at `doc/resources/diagrams/client-test-layers.svg`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: client-test-layers.svg:65-74 unchanged; the requirements reach CLIENT-41
- OBSERVED: the refresh sentences of CF-20 stand — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFailureClassification.java` (lines 27-68), `RedeemedRefreshFailure.java` (lines 36-48), `RefreshRedemption.java` (lines 33-44), `RefreshFlow.java` (lines 89, 373, 429), `RedeemedResponseException.java` (lines 28-29)
  - verdict: contradicted | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: RedeemedResponseException and RedeemedRefreshFailure reworded by #1100; the other files keep their sentences
- HYPOTHESIS: the line numbers above and the rows of the two documents have moved by the time the earlier plans have landed — confirm/refute by symbol and row id at the start (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: doc/client/threat-model.adoc:541,551 hold the rows the claims cite at 522, 532; references.adoc:167 holds the line cited at 162, so the numbers have moved
- HYPOTHESIS: no test or script reads the text of these documents — confirm/refute with a content search for the file names (verify-at-outline)
  - verdict: contradicted | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: run the validation module tests after document edits. Read: RequirementIdIntegrityTest.java:78 scans .adoc, .md, .java, .svg
- Verify-first clause (part B): for each corrected test claim, open the named test and read what it asserts before writing the row.
- OBSERVED: the `CLIENT-5` citations for reuse — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java` (lines 173, 638)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CLIENT-5 cited for reuse at TokenLifecycleManager.java:173 and :647
- OBSERVED: the `jti` promise — read at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/DpopProofGenerator.java` (lines 73-76)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofGenerator.java:86-88 promises it never emits two proofs with one jti; MAX_TRACKED_JTIS at :109 bounds the memory
- OBSERVED: the labels are in the main files listed under Expected Surface — read across
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: 28 files of the client hold labels, all in Expected Surface
- HYPOTHESIS: section 4.14.2 is the right one for reuse detection — confirm/refute at
  `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RefreshTokenFamily.java` (line 61) (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs the RFC; RefreshTokenFamily.java:61 says 4.13, ADR-0010 says 4.14.2
- Verify-first clause (part C): search again at the start; the earlier plans move lines and may add or remove labels.
- OBSERVED: no client credentials test compares the `scope` value or passes a constraint — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlowTest.java` and `ResourceIndicatorWireFormatTest.java` (lines 529-541), and a search for `new ClientCredentialsFlow(`
  - verdict: contradicted | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes: TokenEndpointAssertionRetryTest runs client credentials with a DPoP constraint; no test compares scope
- OBSERVED: the hardening and challenge sweep files have not changed since the reviewed revision — read with `git diff --stat ea244474 04ecda64` over those files
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: git diff --stat ea244474 a0e00357 over hardening/ and the three flow sweep test files prints nothing
- OBSERVED: the server error and invalid JSON cases of discovery assert the type only — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/DiscoveryAdversarialTest.java` (lines 87-103)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DiscoveryAdversarialTest.java:93, 102 assert the type only
- HYPOTHESIS: the mutants of the report leave the suite green and its TF-13 and TF-14 cases read as it says; they were not rerun — confirm/refute by applying each mutant locally and never committing it (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs mutants; FetchPathAttackDatabaseTest.java:98 and RetrievalParsingAttackDatabaseTest.java:117 assert the type only
- HYPOTHESIS: no JSON attack set exists for the userinfo answer — confirm/refute with a content search at `token-sheriff-client/src/test/java/` (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RetrievalParsingAttackDatabaseTest serves raw corpora; no attack database on userinfo
- Verify-first clause (part D): for each new assertion, show once that it fails with the defect it names; drop an assertion that cannot.

## Expected Surface

- OBSERVED: `token-sheriff-client/pom.xml`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/RefreshPathCoverageGuardTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/RefreshTestSupport.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/RefreshSessionRemovedCleanupTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/RefreshFamilyReseedTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/RefreshConcurrencyTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/RefreshAdversarialTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridgeTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/SubBindingValidatorTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManagerApplyRefreshTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManagerFamilyEvictionTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/StorageIsolationTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/StoredTokenTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/CallbackHandlerTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshResultVerifierTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierSubjectBindingTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClientDpopBindingTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WiredFlowHttpsTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/dpop/DpopProofGeneratorTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/internal/BackChannelHostnameVerificationTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/PostLogoutRedirectAttackDatabaseTest.java`
- OBSERVED: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/SessionRefreshDispositionTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/RefreshLifecycleSpecIT.java`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- HYPOTHESIS: `doc/adr/0003-Scope_refresh-path_coverage_gates_by_class_granularity_not_module-wide_threshold.adoc` (guard rule)
- OBSERVED: `doc/client/specification/test-strategy.adoc`
- OBSERVED: `doc/client/specification/token-handling.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/architecture.adoc`
- OBSERVED: `doc/client/references.adoc`
- HYPOTHESIS: `doc/client/README.adoc` (only if a link to a moved section is in it)
- OBSERVED: `doc/resources/diagrams/client-test-layers.svg`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFailureClassification.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RedeemedRefreshFailure.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RedeemedResponseException.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationRequestBuilder.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackParameters.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/FlowContext.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/package-info.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/ClientAuthenticationSelector.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/auth/MtlsClientAuth.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/ClientConfiguration.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/config/EndpointSchemePolicy.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/ProviderMetadata.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/dpop/DpopProofGenerator.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/LogSanitizer.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RefreshScheduler.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/StoredToken.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenStore.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RefreshTokenFamily.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoClient.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ClientCredentialsFlowTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ResourceIndicatorWireFormatTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeAttackDatabaseTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeAttackDatabaseTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/CallbackParametersAttackDatabaseTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshFlowTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifierStoredSessionTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/DiscoveryAdversarialTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/config/ClientConfigurationTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/config/EndpointSchemePolicyTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/hardening/`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackHandler.java` (deliverable 9: label `C-7`, line 35)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/EndpointQuery.java` (deliverable 9: label `C-4`, line 20)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/internal/BackChannelHttpTlsTrustTest.java` (deliverable 5)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/config/ClientConfigurationUrlAndSecretTest.java` (deliverable 12)

## Dependencies and Sequencing

- Depends on: PLAN-01, PLAN-05
- Order inside the plan: part C follows part A. The order of the deliverables keeps this.
- Order (part A): after PLAN-05 (part A), PLAN-05 (part D), PLAN-05 (part E) and PLAN-05 (part B).
- Overlaps with (part A): the four plans above (their test classes), part C of this plan (`RefreshAdversarialTest`)
- Adjacent to (part A): the client flow work (PLAN-01, PLAN-05, PLAN-09) on `CallbackHandler`, `StepUpResultVerifier`
  and `WiredFlowHttpsTest` (TF-15 changes its class comment)
- Order (part B): after PLAN-01 (part D), PLAN-01 (part C) and PLAN-05 (part C).
- Sequencing (part B): they change the refusal table and the lifecycle table of `token-handling.adoc` and the Javadoc of
  `RefreshFlow`.
- Overlaps with (part B): the test parts of this topic area change tests that the rows describe. The client lifecycle
  work (PLAN-05, PLAN-09, PLAN-10) is expected to change the refresh classes and `token-handling.adoc`.
- Adjacent to (part B): `doc/validation/` and `doc/commons/` (not changed). PLAN-22 of `client-framework-aspects` (SA-1)
  changes validation documents, not these.
- Order (part C): after PLAN-05 (part A), PLAN-05 (part F), PLAN-05 (part D), PLAN-05 (part E), PLAN-05 (part B) and
  part A of this plan.
- Overlaps with (part C): the six plans above, each in at least one file listed here
- Adjacent to (part C): the client flow work (PLAN-01, PLAN-05, PLAN-09) that change the flow, discovery and config
  classes; comment edits can conflict there
- Order (part D): after PLAN-01 (part D), PLAN-01 (part E) and PLAN-05 (part G), which was part F of PLAN-01.
- Sequencing (part D): they change `DiscoveryAdversarialTest`, `TokenResponseAdversarialTest`, `ClientConfigurationTest`
  and the stored-session test, and the behaviour the sweeps assert.
- Overlaps with (part D): The client lifecycle work (PLAN-05, PLAN-09, PLAN-10) is expected to change `RefreshFlowTest`
  and tests of the token endpoint.
- Adjacent to (part D): `token-sheriff-client/src/main/java/` (read, not changed). PLAN-22 of `client-framework-aspects`
  (SA-1) is not near.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-09-client-tests-documents-javadoc.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
