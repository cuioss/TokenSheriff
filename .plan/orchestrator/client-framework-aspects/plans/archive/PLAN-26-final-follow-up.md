# PLAN-26: Final follow-up — the injected principal and the last small findings

epic: client-framework-aspects
workstream: WS-12

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Staged on 2026-12-27 on the operator's word ("make a final followup plan for the medium and other remaining issues, so we can close
> this orchestrator"). It is the last plan of this epic: the epic closes and 0.9.11 is cut after it.
>
> **Grounding.** The OBSERVED claims were read at `dff24222` (2026-12-27; code as of #1078). Landing to read first: `landings/PLAN-25.md`
> in the epic directory of this spec.

## Objective

PLAN-25 stops a BFF application whose bearer endpoints cannot tell an access token from the ID token of a login. The check does not see
an injected `JsonWebToken` or `Principal`, which take a bearer token as well. This plan closes that gap, makes the check precise where it
refuses too much, and settles the last small findings and the documents for Java 25.

## Deliverables

1. **The start check sees an injected `JsonWebToken` and `Principal`.** An injection point of one of the two types, direct or through
   `Provider` or `Instance`, that resolves to the producer of this extension (`BearerTokenProducer`) is a place that takes a bearer token
   without a scope, and joins the list `BearerEndpointsWithoutScope` carries. All else stays as in PLAN-25: the settings that separate the
   kinds, the refusal, the switch `shared-token-audience-allowed`, the WARN `TokenSheriffBff-113`.
   - **Not listed:** an injection point in a bean class whose intercepted methods all require a scope (class level or method level),
     because the interceptor refuses the ID token first; the extension's own injection points; one that resolves to a producer of the
     application.
   - The entry names the type, the class and the member. For these places the refusal and the WARN name one more way out: inject
     `@BearerToken(requiredScopes = …)`; and for `Principal` in an application that only logs users in: inject Quarkus'
     `SecurityIdentity`, because an injected `Principal` is the bearer token's and not the logged-in user's.
   - **Documents:** the guide ("Protect a route and read the identity", "When the start fails", the bullets on the audience) says the
     latter in one sentence and drops the two types from the limits; so do BFF-12, the threat model, the configuration reference and the
     Javadoc. A lookup with a `BearerToken` literal and a direct call of `BearerTokenProducer` or a `TokenValidator` stay documented
     limits.
   Done-when: a boot test each for refused with an injected `JsonWebToken` (starts at `dff24222`), refused with an injected `Principal`
   (starts at `dff24222`), accepted with the switch (WARN asserted), started with a required scope on every method of the injecting
   class, and started with neither type injected; a test for `Provider` and constructor injection.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
   - Persona: implementer
2. **The start check lists no place that needs no scope.** Today it refuses too much in these cases: (a) the default method of an
   interface with `@BearerAuth` and no scope, although every bean class that implements it requires one at class level; (b) a
   `@BearerToken` on a parameter that is no injection point; (c) a lifecycle callback (`@PostConstruct`, `@PreDestroy`) under a
   class-level `@BearerAuth`, which the interceptor does not guard; (d) the default methods an application class inherits from a `java.`
   interface, such as `Iterable.forEach`, if the interceptor is not bound to them. Settle (c) and (d) by a test of what ArC does; where the
   method IS intercepted, the place stays. When in doubt a place stays listed. The scope check at deployment (`checkMethodLevel`,
   `findScopeViolations`) keeps its behaviour: ADR-0031 records its limit on default methods as accepted by the operator.
   Done-when: a test per case that changes, failing at `dff24222`, each with a control that a real place without a scope is still listed;
   the tests of `findScopeViolations` pass unchanged; the guide's remark on interface default methods is removed if (a) holds.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:junit-core
   - Persona: implementer
3. **`IssuerConfig`: the last two settings that fail without a clear message.** (a) An `expectedTokenType` with whitespace in it
   (`application/ at+jwt`, ` at+jwt`) builds and matches no token; refuse it as the media type parameter is refused, naming the issuer and
   the setting. A blank value stays "not set". (b) A `null` element in a list of a DISABLED issuer ends in a bare
   `NullPointerException`; refuse it with the message the enabled issuer gives. No other check starts to run for a disabled issuer.
   Done-when: a test per case that fails at `dff24222`; `at+jwt`, `application/at+jwt`, `JWT`, blank and unset build as before; a disabled
   issuer with otherwise incomplete settings builds as before.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
4. **Three small corrections.** (a) `BffRequest.Proof` keeps the generated `toString()`, which prints the CSRF token, while `BffRequest`
   itself hides all content: print whether each header is present, never its value. (b) `LogoutEventValidator.labelOf` names a refresh token
   no caller passes and repeats the labels of `TokenHeaderValidator`: use one source for the labels. (c) `AGENTS.md` names
   `TokenEndpointClient` for two broad catches that moved to `OAuthErrorReader`: correct both passages.
   Done-when: a test that the text of a `Proof` holds none of its three values (fails at `dff24222`); (b) by the existing tests; (c) every
   class the two passages name holds such a catch.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
5. **The documents say which Java a consumer needs.** Since #1012 the artifacts are Java 25 bytecode, `cui-http` included; 0.9.10 is the
   last release for Java 21. The operator accepted on 2026-12-27 that nifi-extensions stays on 0.9.10 until NiFi runs on Java 25. Say so
   once, in two or three sentences, where a consumer looks first (`README.md`), and link there from the two documents that name
   `nifi-extensions` as a consumer. No back-port and no build change.
   Done-when: `README.md` names Java 25 as required at run time and 0.9.10 as the last release for Java 21; no document says or implies
   that a NiFi extension can take a later release today.
   - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc
   - Persona: documenter

Documents belong to the deliverable they describe, brief and precise, with the reference linked where a rule comes from one;
`doc/developer/test-impl-mapping.adoc` for all.

Done-when for the plan: the Maven build with the integration tests passes; every link in a changed document resolves; the pull
request's open new-code Sonar findings are read at the head (`unknown` for a failed read, never `0`); every review comment is answered
and resolved.

## Standing Constraints

- Secure by default; the only relaxation is the existing switch, logged at start. No new property, no new event type, no new log record.
- **Hand-over to the consumers.** The pull request and the inbox message carry a section "Configuration surface": what now fails at
  build or at start and with which message, what no longer fails, and the Java level. The orchestrator writes the hand-over from it.
- Main code outside the listed deliverables is not changed. Report anything else found; do not fix it here.
- Do not touch `.github/project.yml`: a merged pull request that changes it starts the Release workflow.
- Left to the epic `quality-report-2026-12`, do not fix here: duplicate issuer identifiers, `expected-client-id` of separators only,
  the dead `MISSING_RECOMMENDED_ELEMENT` branch, dotted anchors, the published integration-test module, `@DefaultBean`, the
  one-argument `IdTokenValidationBridge`, the `toString()` of `AuthorizationRedirect` and `StepUpRequest`, the Java version in
  `security-reference.adoc`.
- Settled, no work: an `ECDSA` key whose provider names a format and withholds the value (no such provider known); a metrics ticker for
  the logout check (a map lookup); the owner check of the integration stack, which sees running containers only (a stopped one holds
  nothing another worktree needs).
- A security-expert review of the changed lines runs before the merge.
- Merge `main` before the pull request and again before the merge; name every conflict in the inbox message.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. The integration-test stack is one per
  machine. One heavy build at a time, no other Maven run beside a native build; a native build runs with
  `QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g` and `MAVEN_OPTS=-Xmx1g`.
- The Node version of `cui-quarkus-parent` 2.2.1 needs `libatomic.so.1`. If the machine still lacks it, `npm install` of
  `token-sheriff-validation-quarkus-deployment` fails with exit code 127; PLAN-25's message says how its run got around that.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: the producers of `JsonWebToken` and `Principal` validate the bearer token without a required scope — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenProducer.java` § `produceJsonWebToken`, `producePrincipal`, `getAccessTokenContent`
- OBSERVED: that producer's constructor injects a `Provider<JsonWebToken>` itself, so the extension has an injection point of its own — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/producer/BearerTokenProducer.java` § constructor
- OBSERVED: Quarkus' own producer of `Principal` is a `@DefaultBean`, which the producer of this extension replaces — read with `javap` in `quarkus-security-4.0.2.1.jar` § `io.quarkus.security.runtime.PrincipalProducer`
  - verdict: contradicted | checked_at: 2a1c4868d835772433ee951916fd36c9c6c9a326 | by: client-framework-aspects/analyze | rescoped: yes | evidence: An injected Principal was ambiguous: JsonWebToken is a Principal, so two producers of the extension matched and the application did not build; fixed with @Typed in #1087
- OBSERVED: the list of places is read from the Jandex index and from the two annotations only — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java` § `findBearerEndpointsWithoutScope` (line 535)
- OBSERVED: for a method an interface declares, no bean class is read, and `checkMethodLevel` shares that helper — read at `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/quarkus/deployment/TokenSheriffProcessor.java` § `beanClassesRunning` (line 747)
- OBSERVED: the expected type is compared after lower case and prefix only, while a foreign type is compared without blanks — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenHeaderValidator.java` § `shortForm`, `mediaType`, `validateTokenType`
- OBSERVED: the lists of every issuer end in `Set.copyOf`, and the check for `null` elements runs for an enabled one only — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/IssuerConfig.java` § `build`, constructor (lines 1670 to 1676)
- OBSERVED: `Proof` is a record without a `toString()` of its own — read at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/BffRequest.java` § `Proof` (line 169)
- OBSERVED: `AGENTS.md` names `TokenEndpointClient` for the two catches, and they stand in `OAuthErrorReader` — read at `AGENTS.md` (lines 360 and 434) and `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/OAuthErrorReader.java` (lines 260 and 290)
- OBSERVED: the start check runs before the application accepts a request, so a refusal leaves no open window: the build step that opens the socket consumes the item the start event produces — read with `javap` in `quarkus-vertx-http-deployment-4.0.2.1.jar` § `VertxHttpProcessor.openSocket`
- HYPOTHESIS: the build can read resolved injection points (`BeanDiscoveryFinishedBuildItem`) and still register the synthetic bean from them without a build cycle — confirm/refute at `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/src/main/java/de/cuioss/sheriff/token/bff/quarkus/deployment/TokenSheriffBffProcessor.java` with a boot test (verify-at-outline)
  - verdict: corroborated | checked_at: 2a1c4868d835772433ee951916fd36c9c6c9a326 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: bearerEndpointsWithoutScope consumes BeanDiscoveryFinishedBuildItem; boot tests of #1087 pass
- HYPOTHESIS: in an application with the BFF extension an injected `Principal` is empty for a logged-in user without a bearer token — confirm/refute with a boot test (verify-at-outline)
  - verdict: corroborated | checked_at: 2a1c4868d835772433ee951916fd36c9c6c9a326 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: BffInjectedPrincipalOfSessionBootTest: principal=null, identity=sub-alice
- HYPOTHESIS: ArC does not run the class-level interceptor for lifecycle callbacks — confirm/refute with a test (verify-at-outline)
  - verdict: corroborated | checked_at: 2a1c4868d835772433ee951916fd36c9c6c9a326 | by: client-framework-aspects/analyze | rescoped: n/a | evidence: BearerAuthInterceptionReachBootTest for @PostConstruct; @PreDestroy by the lane's reading of ArC
- Verify-first clause: settle the three hypotheses before scoping. If the first is refuted, read the injection points from the index and say which kinds are then missed. If the second is refuted, drop the sentence on `Principal` from the guide and the message, and report what is injected. If the third is refuted, drop case (c) of deliverable 2.

## Expected Surface

- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus-deployment/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus-deployment/`
- OBSERVED: `token-sheriff-validation/`
- OBSERVED: `doc/bff/`
- OBSERVED: `doc/validation/`
- OBSERVED: `doc/commons/architecture.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `README.md`
- OBSERVED: `AGENTS.md`

## Dependencies and Sequencing

- Depends on: PLAN-25
- Overlaps with: staged plans of the epic `quality-report-2026-12`; none of them starts before this epic is closed (operator, 2026-12-26).
- Not in this plan: every finding named under "Left to the epic" and "Settled" in Standing Constraints.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/client-framework-aspects/plans/PLAN-26-final-follow-up.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
