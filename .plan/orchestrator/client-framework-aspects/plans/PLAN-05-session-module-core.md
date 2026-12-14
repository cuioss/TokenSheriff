# PLAN-05: `token-sheriff-session` — module, record, store, deadlines (SESSION-1 to SESSION-3)

epic: client-framework-aspects
workstream: WS-03

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the hand-off contract.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). Wherever the ADR decides differently from this
> spec, the ADR wins.

## Objective

Create the new pure-Java module `token-sheriff-session`, with the core of a server-side session
lifecycle and no HTTP and no Quarkus:

- **SESSION-1, the session record and a bounded store.** The cookie holds a re-issuable random handle,
  never the internal identity. Sessions are indexed by `(iss, sid)` and by `(iss, sub)`, as the shipped
  `LogoutSessionSelector` selects them, and bounded in total and per subject; on per-subject overflow
  the subject's oldest session ends. All limits are configurable and default to ADR-0033 Q4: lifetime
  1 h, idle 30 min, 10,000 sessions in total, 10 per subject.
- **SESSION-2, deadlines.** A session has an absolute lifetime and an idle time. Only an explicit
  `recordAccess` moves the idle deadline. An expired session is evicted lazily, plus by a sweep the
  caller schedules.
- **SESSION-3, create versus update.** `bind` creates a session and is refused at the bound. `persist`
  only replaces an existing session and reports one that is gone, so a logout always wins over an
  in-flight refresh or step-up.

Extract rather than invent. API Sheriff's `bff/session/` (`SessionBinding`, `SessionStore`,
`InMemorySessionStore`, `ServerSessionBinding`, `SessionRecord`, `SessionCookieCodec`; about 1,600 lines)
already implements this and is Quarkus-free. Drop its gateway-only fields (`activeScopes`,
`grantedScopes`). Token custody follows ADR-0033 Q5: the record holds no raw tokens; they are held
through `TokenLifecycleManager` and `TokenStore`, keyed by the internal session id. Every way a session
ends, expiry and bound eviction included, also removes its `TokenStore` entry.

## Deliverables

1. **Module scaffold.**
   - `token-sheriff-session/pom.xml`, with parent `token-sheriff-parent`, modelled on
     `token-sheriff-client/pom.xml` including its coverage settings.
   - A `<module>` entry in the root `pom.xml` after `token-sheriff-client`, and a `dependencyManagement`
     entry in `bom/pom.xml`.
   - The package root, and `META-INF/native-image` metadata if any type needs it (the CLIENT-30 pattern).
   - Skills: pm-dev-java:java-core, pm-dev-java:manage-maven-profiles
   - Persona: implementer
2. **SESSION-1 record and store.**
   - An immutable record holding `iss`, `sub`, `sid`, `acr`, `amr`, `auth_time`, the groups as a list,
     and no raw tokens (they stay in `TokenStore`, ADR-0033 Q5).
   - A handle that can be re-issued while the session keeps its identity. Handles are at least 128 bits
     from `SecureRandom`, compared in constant time.
   - An in-memory, per-process session store with the two indexes, the total bound and the per-subject
     bound. It is not published as a plug-in SPI: the first release has no shared-store SPI (ADR-0033
     Q7), and `TokenStore` stays the extension point for tokens.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:java-lombok, pm-dev-java-cui:cui-logging, pm-dev-java:javadoc
   - Persona: implementer
3. **SESSION-2 deadlines and SESSION-3 bind/persist semantics.**
   - An injectable clock. Resolving a session renews nothing; only `recordAccess` does. Lazy eviction,
     plus a `sweep()` the caller schedules.
   - `bind` is refused at the bound. `persist` replaces only the record it was derived from and reports
     one of written, gone or superseded; it never creates a session. API Sheriff already does this, so a
     presence-only replace would be a regression. Record it in the module docs.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety
   - Persona: implementer
4. **Tests.** Port the behavioural pins of API Sheriff's `InMemorySessionStoreTest` and
   `ServerSessionBindingTest`; re-author them, never copy their gateway fixtures. Cover:
   - the bounds and per-subject eviction order;
   - a re-issued handle keeping its identity;
   - idle versus absolute expiry with the injected clock;
   - `persist` on a gone session;
   - concurrent `bind` at the bound.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
5. **Documentation set** in `doc/session/`:
   - `requirements.adoc` with SESSION-1 to SESSION-3;
   - `architecture.adoc`, and the module's own threat model (session id, lifetime), cross-linked to the
     client threat model. API Sheriff's BFF-21 itself moves to `doc/bff/` (ADR-0033 Q10); cite it, do
     not move it here;
   - a link from `doc/README.adoc`, rows in `doc/developer/test-impl-mapping.adoc`, this module's new
     log-message range in `doc/LogMessages.adoc`, and the "decided but not yet built" wording in
     `doc/client/architecture.adoc` and `doc/client/threat-model.adoc`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- `./mvnw verify` is green across the reactor, including the new module's JaCoCo gate.
- The new module's tests cover SESSION-1 to SESSION-3. All of them are new behaviour that fails at
  `9c242518`, since the module is absent there.
- `token-sheriff-bom` exports the artifact.
- The documentation set exists and is linked.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- No dependency on Quarkus, Vert.x, CDI or Jakarta Servlet: the module is framework-neutral. Its
  allowed dependencies are `token-sheriff-client`, `token-sheriff-validation`, `cui-java-tools`, Lombok
  and JSpecify.
- ⛔ **Repository-placement mitigations (operator decision, 2026-11-23: same repository with split-out
  triggers; ADR-0033 question 12).** Deliverable 4 includes a `SessionArchitectureTest` modelled on
  `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/ClientArchitectureTest.java`.
  It enforces:
  - the module is framework-agnostic;
  - it uses only published `client` and `validation` packages, never `..internal..`;
  - its slices are free of cycles.

  Two more mitigations:
  - **Client and validation never depend on session** (binding, ADR-0033). This holds through the Maven
    dependency direction; also add the ArchUnit package rule to `ClientArchitectureTest` and to the
    validation module's architecture tests.
  - **Shared versioning, opt-in artifact.** The module stays on the reactor's one version, by
    deliberate choice. The BOM docs state that `token-sheriff-session` is opt-in.
- Each PR stays at 100 files or fewer. If the extraction needs more, split it.
- **Java 21 baseline** (`maven.compiler.release` 21, unchanged). API Sheriff compiles for 25, so code
  extracted from its `bff` package that uses the unnamed variable `_` (or any other post-21 feature)
  is rewritten for 21. The baseline stays 21 while nifi-extensions runs inside NiFi on JDK 21 (epic
  Watch). This applies equally to PLAN-06 and PLAN-07.
- Log records use the module's own message prefix and range, never `ApiSheriff-*` ids. ADR-0033 gives
  the rule and no number: allocate here, consistent with `doc/LogMessages.adoc`.
- Do not edit API Sheriff or Audit Notary: this plan only adds the module.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: API Sheriff's `bff` package is Quarkus-free except `jakarta.inject.Singleton` in `bff/runtime/GatewayJson.java` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/` § imports (orchestrator grep 2026-11-23).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: API Sheriff bff jakarta import confined to GatewayJson (carried from cedbcc06, no source change)
- OBSERVED: API Sheriff's defaults are TTL 3600 s, idle 1800 s, total 10,000, per subject 10 — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/config/model/OidcConfig.java` § lines 347-369 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: OidcConfig 3600/1800/10000/10
- OBSERVED: API Sheriff's `SessionRecord` holds raw tokens and gateway scope fields, not `TokenLifecycleManager` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/session/SessionRecord.java` § fields (leaf report; 0 `TokenLifecycleManager` matches by orchestrator grep).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: SessionRecord holds raw tokens and scope sets
- OBSERVED: Audit Notary puts the internal session id into the cookie and renews it on refused requests — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/web/RequestGate.java` § `api` / `session()` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: Audit-Notary puts the internal id in the cookie and renews before the CSRF refusal
- OBSERVED: a new top-level module needs a root `<module>`, a BOM entry and a parent of `token-sheriff-parent` — read at `pom.xml` § `<modules>` and `bom/pom.xml` § `dependencyManagement` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: root pom modules and bom dependencyManagement
- HYPOTHESIS: "tokens through `TokenLifecycleManager`" is feasible without a second store, because `TokenStore` is an SPI keyed by session id — confirm/refute at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenStore.java` § interface methods (verify-at-outline; moot if ADR-0033 chose a session-owned record).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenStore SPI keyed by sessionId; ADR-0033 Q5 chose it
- Verify-first clause: re-ground the whole spec against the merged ADR-0033 before scoping.
  - verdict: unverifiable | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: instruction, not a code claim

## Expected Surface

- HYPOTHESIS: `token-sheriff-session/` — new module; unresolvable by the reader until it exists (verify-at-outline)
- OBSERVED: `pom.xml`
- OBSERVED: `bom/pom.xml`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/boundary/ClientArchitectureTest.java` — only if the "client never depends on session" guard is expressible there (verify-at-outline)
- HYPOTHESIS: `doc/session/` — new documentation set (verify-at-outline)
- OBSERVED: `doc/README.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/client/architecture.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/` — the dependency-direction guard (verify-at-outline)

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-01
- Sequencing note: PLAN-14 is the documentation baseline and runs first; PLAN-01 is ADR-0033.
- Overlaps with: PLAN-06 and PLAN-07, inside the new module, which the gate cannot see; run strictly
  before them. Also PLAN-08 on `bom/pom.xml`.
- Adjacent to: `token-sheriff-client/.../lifecycle/` (used, not changed); API Sheriff `bff/session/`
  (the extraction source, read-only).

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-05-session-module-core.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
