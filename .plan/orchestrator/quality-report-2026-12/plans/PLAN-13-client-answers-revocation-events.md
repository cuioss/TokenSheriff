# PLAN-13: Client: answers read by name, revocation after a refused login, and counted security events

epic: quality-report-2026-12
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Eight deliverables: the residue of PLAN-05 (#1100, #1107), SD-7, a rename, and a gap in the coverage gate that PLAN-09 left
> (#1121), the last three as decided by the operator. `landings/PLAN-05.md` and `landings/PLAN-09.md` are in this epic.
>
> **Size.** One pull request, about 52 files. If it grows past the limit, deliverables 5 and 6 are the second one.
>
> **Grounding.** Every OBSERVED claim was read at `239e656c` (2026-12-30), and again at `947c391b` (2027-01-02) where a cited file
> had changed. No defect was reproduced by a run.

## Objective

The client engine trusts the name of a member too easily, leaves a refresh token alive after a login it refused, and does not
count the attacks it stops. This plan closes the three and two smaller gaps beside them.

## Deliverables

1. **Members are read by their name** (residue of PLAN-05). DSL-JSON binds a member of an answer by a hash of its name. A single
   member with another name and the same hash is bound as if it were the real one. The check for repeated members does not see
   it, because there is only one. This holds for the token answer, the error answer, the userinfo answer, the PAR answer, the
   provider document and `cnf`. Read by name with `@JsonAttribute(hashMatch = false)` on every mapped member of the client. The
   mapped types of the validation module (`WellKnownResult`, `JwkKey`, `Jwks`, `JwtHeader`) have the same mapping: find out
   whether they are affected and report it in the inbox message; do not change them here.
   Done-when: for each of the six answers a test with one member of a colliding name binds it at `239e656c` and leaves the field
   empty or refuses the answer after the change; a guard test fails when a mapped member of the client lacks the setting.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
2. **A refused login leaves no live refresh token** (residue of PLAN-05). When the code exchange succeeds at the provider and the
   client then refuses the answer, the refresh token in it stays valid at the provider until it expires. Two ways lead there:
   the token endpoint client refuses the answer (`RedeemedResponseException` carries the token, and only the refresh flow reads
   it), and `AuthorizationCodeFlow` refuses the access token, the ID token, its `nonce` or its `at_hash` after the answer was
   accepted. Revoke the token in both, best effort, in the form the refresh path uses. The refusal the caller sees stays the
   same, and a failed revocation is logged and changes nothing.
   Done-when: for each of the two ways a test against a server with a revocation endpoint sees no request at `239e656c` and one
   revocation with the issued refresh token after the change; without a revocation endpoint, and with one that fails, the caller
   gets the same exception as before; no token is in a log or an exception.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
   - Persona: implementer
3. **The session layer checks `at_hash` too** (residue of PLAN-05). `SessionRefreshCoordinator.writeRecord` validates the
   refreshed ID token with `validateRefreshedIdToken`, whose Javadoc says that a caller without `RefreshResultVerifier` owes the
   `at_hash` check. The engine has checked the pair for its own exchange, but the token may be that of a newer grant. Settle first
   whether a pair that no verifier has seen can arrive here. If so, check it against the access token of the same stored token,
   and end the session as for other claims that cannot be read. If not, say so in the Javadoc with the reason and pin it.
   Done-when: a test hands the coordinator a stored token whose ID token names the hash of another access token; it is refused
   after the change, or a test shows that the store never holds such a pair.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
4. **No raw provider URL in a log** (`landings/PLAN-05.md` L3-2). For a malformed endpoint URL `BackChannelHttp.applyEgressControl`
   chains the exception of the JDK, whose message quotes the whole URL; the handler creation puts such a message into its own
   text. A discovery document can so bring control characters or a secret of the query into a log. Give both a fixed text with
   the kind of endpoint and do not chain the cause, as `applyHostEgressPolicy` does. Look for the same form in the rest of the
   client.
   Done-when: a provider document with a line break and a query in an endpoint URL puts neither into the message, the cause
   chain or a log record; at `239e656c` it does.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
5. **The client counts its security events** (SD-7, decision of the operator of 2026-12-29). The warnings exist since #1095. Missing
   is the count: COMMONS-15 says that validation and client share one surface, but the client engine takes no
   `SecurityEventCounter`. Give the engine a public way to receive one, and count a refused address or path, and a login callback
   with a wrong `state`. The `state` warning is written at most once per interval; the count takes every case. Count a wrong
   `nonce` and `at_hash` as well, because SD-7 names them and they have the same warnings. The event types belong to the shared
   enum. Without a counter the engine behaves as today. A failing count never changes the outcome of a check.
   Done-when: one test per case shows the count, and one shows that a flood of wrong callbacks is counted in full while the log
   stays limited; a build without a counter passes unchanged; the public signature and the new requirement (from CLIENT-42) are
   in the documents.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
6. **The counts are metrics of the client extension** (SD-7). `TokenSheriffClientProducer` hands a counter to the engine, and the
   client extension publishes the events with Micrometer, in the form of `JwtMetricsCollector`. Settle at the start how one
   application with both extensions avoids two series for one event: `JwtMetricsCollector` registers every value of the shared
   enum. Default: each extension publishes the events of its own side only. If the client extension has no Micrometer dependency
   today, **ask the operator** before adding it; take the form the validation extension uses. Correct COMMONS-15, the metrics
   guide with its test, and the threat models that name the gap.
   Done-when: a Quarkus test of the client extension reads the count of a refused callback from the registry; an application with
   both extensions has one series per event; `MetricsGuideEventListTest` passes with the new list and fails when an event is
   missing.
   - Skills: pm-dev-java:java-quarkus, pm-dev-java:java-cdi, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: implementer
7. **`ParsedBearerChallenge` becomes `ParsedChallenge`** (decision of the operator of 2026-12-31). The public record also holds
   `DPoP` challenges since #1107, so its name is wrong. Rename the type, its file and every use in code, tests and documents. No
   alias and no deprecated copy stays. Name the rename in the pull request and in the inbox message as a change for consumers.
   Done-when: a search for `ParsedBearerChallenge` outside `.plan/` finds nothing, and
   the tests of the challenge parsers pass with no assertion changed.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc
   - Persona: implementer
8. **`TokenEndpointClient` is under the gate of the refresh path** (`landings/PLAN-09.md` L3-1, decision of the operator of 2027-01-02). The
   guard exempts the class because it "decides nothing about a refresh". It decides whether an answer is a rejected credential, a
   refused scope, sent again with a nonce, or already redeemed, and `RefreshFlow` sorts a failed refresh by these types. Add the class to
   the includes of the execution `refresh-path-coverage-check` in the client `pom.xml`, take it out of `NOT_REFRESH_PATH` in
   `RefreshPathCoverageGuardTest`, and correct the comment in the `pom.xml` that says four `Token*` classes decide nothing. Measure first
   whether the class meets the floors (0.90 instructions, 0.80 branches); write the missing tests for the refresh answers, never lower a floor.
   Done-when: the gate passes with the class in the list; a run of the gate without the tests that reach `TokenEndpointClient` fails and
   names the class; no text says that it decides nothing about a refresh.
   - Skills: pm-dev-java:junit-core, pm-dev-java:java-core
   - Persona: module-tester

Done-when for the plan: every deliverable above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the integration tests pass; the pull request changes at most 100 files; the
Sonar read at the head shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered
and resolved; the pull request names every id.

## Standing Constraints

- Every check keeps failing closed. A revocation or a count that fails never turns a refusal into a success and never replaces
  its exception.
- Next free numbers at `947c391b`: client WARN 127, CLIENT-42. PLAN-10 names the same; whichever lands second takes the next ones.
- A new overload that production code prefers must not bypass an override of a consumer (ADR-0006).
- The refresh-path coverage gate of `token-sheriff-client` holds for 19 entries since #1121, and its guard refuses a new class of the
  refresh path that is neither gated nor exempted with a reason; run a full `./mvnw clean verify`.
- A security-expert review of the changed lines runs before the merge.
- Write the failing test of a defect first. A defect that does not reproduce is dropped and named in the inbox message.
- Behaviour a consumer can notice is named in the pull request and in the inbox message, so the orchestrator can write the
  hand-off notes for API Sheriff, Audit Notary and the NiFi extensions.
- Pre-1.0: no deprecation; change or remove. No new dependency without the operator's word.
- Size: at most 100 changed files. When the next deliverable would pass the limit, stop at a deliverable boundary and name what
  is left out in the pull request and in the inbox message.
- Start the integration-test command with `maven run --env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel
  --timeout 1800`, as a background command. One integration stack per machine. Before the first run, check that the host port
  answers (`AGENTS.md`, One Integration Stack per Machine).
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.
- `dsl-json` 2.2.0 is on `main` since PLAN-15 (#1120, `16778015`). It hashes the name with its escapes resolved and still binds by that hash
  alone, so deliverable 1 stays needed. Three things follow for it:
  - A name written with an escape (`\u0073ub`) is read as its plain form today, with tests. Check that `hashMatch = false` keeps that.
  - `ProviderAnswerLimits.duplicateTopLevelMember` compares the hash only, "the one function the converters select by". Once members are
    read by name, that reason is gone: let the check compare the resolved names, and correct its Javadoc, `token-handling.adoc` (lines 66
    to 70) and the tests on colliding names (`UserInfoClientDocumentTest`, `TokenResponseAdversarialTest`).
  - The pushed authorization answer (`ParClient`, `parse`) has no check for repeated members, unlike the token, the error and the
    userinfo answer. Add the same check with a test (L3-3 of `landings/PLAN-15.md`).
- #1127 (open on 2027-01-02, outside this epic) changes `TlsRefusals`, `WiredFlowHttpsTest` and `BackChannelHostnameVerificationTest`. Start from a `main`
  that has it, or take it in.

## Claim Labels

- OBSERVED: no mapped type of the repository reads its members by name — a search for `hashMatch` at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/` found nothing
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No hashMatch in any Java file of main
- HYPOTHESIS: DSL-JSON binds a single member of a colliding name — confirm/refute with the test of deliverable 1 at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/TokenResponse.java` (verify-at-outline)
  - verdict: unverifiable | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Reported by the session that built PLAN-05; not run here
- OBSERVED: the code flow reads no refresh token of a refused answer and calls no revocation — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java` (lines 500 to 560)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: No catch and no revocation in the exchange; issuedRefreshToken() is read in RefreshFlow.java:488 only
- OBSERVED: the coordinator validates without `at_hash` — read at `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionRefreshCoordinator.java` § `writeRecord` (line 336)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: validateRefreshedIdToken(newIdToken); IdTokenValidationBridge says the caller owes the check
- OBSERVED: a malformed endpoint URL is chained with the message of the JDK — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java` § `applyEgressControl` (line 348)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: BackChannelHttp.java:348 chains the cause; the handler creation adds e.getMessage() at 336
- OBSERVED: the client engine counts nothing — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java` (line 266) and `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackHandler.java`
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: The only counter is the one of cui-http, created and thrown away; the shared counter is imported for EventType only
- OBSERVED: the collector of the validation extension registers every event type — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/metrics/JwtMetricsCollector.java` (lines 133 and 231)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Loops over EventType.values()
- OBSERVED: the gate leaves out `TokenEndpointClient`, which decides what a failed refresh is — read at `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/RefreshPathCoverageGuardTest.java` (lines 88 to 90) and `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java` (lines 311 to 330 and 574 to 597)
  - verdict: corroborated | checked_at: 16778015 | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: RefreshPathCoverageGuardTest.java:88-90 exempts it; TokenEndpointClient.java:311-330, 574-597 decide; RefreshFlow.java:485-492 sorts by the types

## Expected Surface

- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/DiscoveryResolver.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/discovery/ProviderMetadata.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/AuthorizationCodeFlow.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/CallbackHandler.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParClient.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParResponse.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RedeemedResponseException.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/AccessTokenConfirmation.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/BackChannelHttp.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ProviderAnswerLimits.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/IdTokenValidationBridge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/TokenErrorResponse.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/TokenResponse.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoResponse.java`
- OBSERVED: `token-sheriff-session/src/main/java/de/cuioss/sheriff/token/session/SessionRefreshCoordinator.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/events/SecurityEventCounter.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/events/EventCategory.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/TokenSheriffClientProducer.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/pom.xml`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/metrics/JwtMetricsCollector.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/metrics/JwtMetricsCollectorTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/metrics/MetricsGuideEventListTest.java`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- OBSERVED: `doc/commons/requirements.adoc`
- OBSERVED: `doc/commons/specification/observability.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/` (new and changed tests)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/discovery/` (new and changed tests)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/internal/` (new and changed tests)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/` (new and changed tests)
- HYPOTHESIS: `token-sheriff-session/src/test/java/de/cuioss/sheriff/token/session/` (test of deliverable 3)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/main/java/de/cuioss/sheriff/token/client/quarkus/metrics/` (new collector)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus/src/test/java/de/cuioss/sheriff/token/client/quarkus/` (tests of deliverable 6)
- HYPOTHESIS: `token-sheriff-quarkus-parent/token-sheriff-client-quarkus-deployment/` (registration of the collector)
- HYPOTHESIS: `doc/developer/test-impl-mapping.adoc` (new test classes)
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`
- OBSERVED: `doc/client/specification/token-handling.adoc`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/hardening/TokenResponseAdversarialTest.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/InsufficientScopeChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParsedBearerChallenge.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeParser.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParser.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/MultiChallengeStepUpAcceptanceTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/ParsedChallengeParserMethodsTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/StepUpChallengeRoundTripTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/WwwAuthenticateParserTest.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/ParsedChallenge.java` (the new name of `ParsedBearerChallenge.java`, does not exist yet)
- OBSERVED: `token-sheriff-client/pom.xml`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/RefreshPathCoverageGuardTest.java`

## Dependencies and Sequencing

- Depends on: PLAN-15
- Overlaps with: PLAN-10 (session layer and client extension); never beside it. PLAN-08 shares `doc/LogMessages.adoc` or the shared event types
- Adjacent to: PLAN-09, which has landed (#1121) and corrected the Javadoc on unknown rotation

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-13-client-answers-revocation-events.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
