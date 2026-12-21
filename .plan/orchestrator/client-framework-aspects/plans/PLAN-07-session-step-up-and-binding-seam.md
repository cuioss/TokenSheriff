# PLAN-07: `token-sheriff-session` — step-up, binding seam, session-info view (SESSION-8, SESSION-9, SESSION-10)

epic: client-framework-aspects
workstream: WS-03

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). Wherever the ADR decides differently from this
> spec, the ADR wins.
>
> **Re-grounded 2026-12-15 at `16c6d8c7`, after PLAN-04 and PLAN-05 shipped** (`landings/PLAN-05.md`). The module already
> ships a type named `SessionBinding` and a `ServerSessionBinding`, and they are NOT the seam this plan describes:
> - PLAN-05's `SessionBinding` is a HANDLE-level seam (`resolve`, `recordAccess`, `persist`, `reissue`, `end(handle)`,
>   `endAll(LogoutSessionSelector)`, `sweep`), with no cookie in it. SESSION-9's "raw `Cookie` header in, `Set-Cookie` out"
>   seam is still unbuilt, and it must not reuse the name `SessionBinding`: pick the name at outline and layer it over the
>   shipped seam.
> - Deliverable 2's bullets "handle re-issue keeps the identity" and "destroys by the CLIENT-35 `LogoutSessionSelector`" are
>   already `reissue` and `endAll(selector)`; consume them.
> - Deliverable 1's "update never creates a session and re-issues the handle" is `reissue`, shipped in SESSION-3. **Corrected
>   2026-12-20 after PLAN-06 (#1009, `landings/PLAN-06.md`):** `reissue` is now a compare-and-set on the record and the handle
>   generation (`InMemorySessionStore.java:348-349`), so a step-up resolved before a refresh or another re-issue writes nothing
>   and returns empty, and a replacement with another `iss` or `sub` throws `IllegalArgumentException` (PLAN-05 L3-1 to L3-3 are
>   fixed). SESSION-8 consumes that: it must handle the empty result, not compare first. PLAN-06 also added
>   `SessionBinding.bindReplacing`, `SessionEndedListener` with `SessionEndCause`, `SessionLogout` and
>   `SessionRefreshCoordinator`; consume them, add no second path. The declared surface is unchanged (no file surface added).
> - `end(handle)` can throw a failed token clear after the session is gone (lesson `2026-12-15-17-008`).
>
> **Security audit forced in (operator decision 2026-12-21).** This plan adds step-up and the cookie binding seam, so its
> finalize must run `finalize-step-security-audit`. The step is tier `full` and PLAN-06 ran at `execution_profile=standard`, which
> dropped it (PLAN-06's `decision.log`). Run this plan at `execution_profile=full`. A `full` or `standard` per-step lane does NOT
> force the step in (`standard`/`full`/absent defer to the composer, only `minimal` forces); `manage-config finalize-steps
> set-lane` accepts `off`, `standard` and `full` only, so forcing needs `step set --step-id default:finalize-step-security-audit
> --param lane --value minimal` (not tried here). Choose before phase 4 composes the manifest. Confirm
> `finalize-step-security-audit` is in `execution.toon` `phase_6.steps`; if it is absent, say so in the landing message. The audit
> reads this plan's footprint only.

## Objective

Finish `token-sheriff-session` with the two remaining parts of the outline.

- **SESSION-8, step-up into the same session.** A step-up result verified with the session's subject
  bound (CLIENT-34, PLAN-02) updates the session through a never-creating update that re-issues the
  handle (`persistReissuingCookie` in API Sheriff), keeping the new `acr`, `amr` and `auth_time`. The step-up transaction carries an opaque *pending action* the consumer supplies (for
  example "release document X at revision Y"). On return the consumer gets that action back with the
  verified values and re-checks it itself.
- **SESSION-9, binding seam.** A `SessionBinding` SPI with "raw cookie header in, Set-Cookie out", in
  the shape of API Sheriff's. Server mode is the only implementation this module ships: the
  sealed-cookie binding stays in API Sheriff behind this seam (ADR-0033 Q6).

- **SESSION-10, the session-info view, which is also the logged-in sentinel.** One framework-neutral
  component that every consumer reuses, so this aspect is written once: API Sheriff's own pipeline as
  well as the BFF extension (operator direction, 2026-11-23). The input is a raw `Cookie` header plus
  the requested claim list. The output is an outcome carrying status, body and headers, which the
  caller renders at its own edge.
  - It answers with a curated view of the validated ID-token claims, capped by an operator allowlist and
    with a default view.
  - Claims keep their native JSON types. Session metadata is added: `expires_at`, `auth_time`, `acr`,
    and the anti-CSRF token when that optional token is enabled (ADR-0033 Q8, Q11).
  - Without a session the outcome is `401` problem JSON, never a redirect. An explicitly requested claim
    outside the allowlist is `403`.
  - Every outcome carries `Cache-Control: no-store`.
  - The view only `resolve`s the session and never calls `recordAccess`, so a poll keeps no session
    alive.
  - A framework-neutral contributor SPI lets the application add domain members. A contributor can never
    widen the allowlist.

  Extract it from API Sheriff's `bff/reserved/UserInfoEndpoint` and `ClaimAllowlistFilter` (about 470
  lines; `IdTokenClaimProjection` no longer exists). They are already framework-agnostic, taking a raw
  `Cookie` header and returning a `UserInfoOutcome`. Claims come from
  `TokenValidator#getRawClaims(TokenContent)` (ADR-0029).

SESSION-8 is new design: API Sheriff's step-up is triggered by an upstream challenge and has no pending
action, and Audit Notary has specified step-up (AUN-AUTH-4, UC-ACC-3) but not built it. Design against
Audit Notary's specification. AUN-AUTH-4 accepts `acr` or `amr`, while the shipped verifier checks `acr`
and `auth_time` only: SESSION-8 either checks `amr` itself or states that it is not supported. Reuse API Sheriff's session semantics, re-grounded 2026-12-07 at `1dcfb3ed`:
- it first checks whether the live session already satisfies the challenge, and if so no re-drive is owed;
- otherwise a verified result is MERGED into the live session: same session id, subject re-checked, new
  `acr` and `auth_time` taken. No new session is minted, and the callback answers a completion page.

SESSION-8 keeps that merge-in-place shape. For the silent-satisfaction check it uses PLAN-02's stored-session
verification.

## Deliverables

1. **SESSION-8 step-up transaction and session update.** The pending action is opaque and size-bounded.
   The transaction is single-use, its lifetime bounded like a pending login. A result for another `iss`
   or `sub` is refused (CLIENT-34). The update never creates a session and re-issues the handle, so a
   logout during the step-up wins.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
2. **SESSION-9 binding SPI with the server-mode implementation**, in the shape of API Sheriff's
   `SessionBinding` and `ServerSessionBinding`.
   - Raw `Cookie` header in, `Set-Cookie` values out.
   - Handle re-issue keeps the identity.
   - The binding declares whether it can end a session on behalf of the identity provider (API Sheriff:
     `IdpDestruction.UNSUPPORTED` in cookie mode). A back-channel endpoint therefore knows when to answer
     404.
   - It destroys by the CLIENT-35 `LogoutSessionSelector`: issuer and `sid`, or issuer and subject.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety
   - Persona: implementer
3. **SESSION-10 session-info view** as described in the Objective. It covers:
   - the allowlist filter, whose operator configuration is validated at construction (the default view
     must be a subset of the allowlist, and an empty allowlist discloses nothing);
   - the native-JSON claim projection, resting on `TokenValidator#getRawClaims` (ADR-0029), never on a
     re-parse of the raw token;
   - the session metadata;
   - the contributor SPI;
   - the framework-neutral outcome.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests.** Cover:
   - a step-up with the same subject, a different subject, a replayed transaction, an expired
     transaction, and a logout during the step-up;
   - binding round-trip, handle re-issue, a malformed cookie header, and the capability flag;
   - the session-info view: `401` without a session; `403` for a disallowed claim; the default, explicit
     and full views; native types (an array stays an array, a number stays a number); an empty
     allowlist; a contributor that tries to add a disallowed claim; the idle deadline unchanged after
     repeated views.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
5. **Documentation and threat-model entries** for SESSION-8, SESSION-9 and SESSION-10, plus test-mapping
   rows. The threat-model entries for SESSION-10 cover over-disclosure (the allowlist cap) and the view
   keeping a session alive (the no-renewal rule). State that this seam is what keeps API Sheriff's
   cookie mode possible (ADR-0033 Q6).
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- `./mvnw -pl token-sheriff-session -am verify` is green.
- SESSION-8, SESSION-9 and SESSION-10 are covered by tests that fail at the PLAN-06 merge commit.
- The module documentation lists SESSION-1 to SESSION-10 complete.
- The cookie-mode follow-up is recorded as not needed (ADR-0033 Q6).
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Framework-neutral; no Quarkus, Vert.x or CDI.
- The pending action is opaque to the module: never parse or interpret it.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: API Sheriff's `SessionBinding` is framework-neutral ("raw Cookie header in, Set-Cookie out") — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/session/SessionBinding.java` § line 67 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: SessionBinding Javadoc: framework-agnostic, Cookie in, Set-Cookie out
- OBSERVED: API Sheriff's step-up is driven by an upstream 401 `insufficient_user_authentication` challenge and replaces the session as an ordinary login — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/refresh/StepUpCoordinator.java` § lines 57-64 (leaf report). RE-SCOPED 2026-12-07: API Sheriff now checks silent satisfaction first and merges a verified step-up into the live session (class Javadoc, lines 50-76 at `1dcfb3ed`); the Objective is updated to match.
  - verdict: contradicted | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: yes | evidence: StepUpCoordinator checks silently then merges into the live session; Objective re-scoped
- OBSERVED: Audit Notary specifies step-up with same-`sub` binding but has not built it — read at `Audit-Notary/doc/specification/authentication.adoc` § AUN-AUTH-4 and `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/config/Action.java` § line 33 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: Audit-Notary AUN-AUTH-4 requires same iss and sub; no backend
- OBSERVED: the sealed-cookie mode is 2,253 main lines and 3,725 test lines in API Sheriff's `bff/cookie/` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/cookie/` § `wc -l` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: bff/cookie 2273 main and 3814 test lines
- OBSERVED: API Sheriff's user-info endpoint is framework-agnostic (a raw `Cookie` header and the raw `claims` parameter in, a `UserInfoOutcome` out), resolves the session without recording access, and caps disclosure with an operator allowlist — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/reserved/UserInfoEndpoint.java` § class Javadoc and lines 143, 191 (orchestrator read 2026-11-23).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: UserInfoEndpoint resolves only, allowlist
- OBSERVED: the operator confirmed this endpoint is the aspect meant, and directed that one implementation be reused by all consumers (2026-11-23).
  - verdict: unverifiable | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: operator statement, recorded in ADR-0033 Q11
- Verify-first clause: re-ground against the merged ADR-0033 (questions 5, 6 and 11) and the landed PLAN-05 and PLAN-06 before scoping.
  - verdict: unverifiable | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: verify-first clause; PLAN-05 and PLAN-06 not landed

## Expected Surface

- OBSERVED: `token-sheriff-session/` — module source and tests (exists since #998)
- OBSERVED: `doc/session/` — documentation set (exists since #998)
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- HYPOTHESIS: `doc/LogMessages.adoc` — if this plan adds log records (verify-at-outline)

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-06, PLAN-02
- Sequencing note: PLAN-14 is the documentation baseline and runs first.
  PLAN-02 also provides two engine primitives (folded there on 2026-12-07 from `consumer-seams-0-9-11-001`
  and `-002`): step-up verification against a stored `acr`/`auth_time`, and a pushed (PAR) step-up
  initiation, `StepUpHandler.initiatePushed`. SESSION-8 uses them and does not re-implement either. Use the
  stored-session check to decide whether a live session already satisfies a challenge, and offer the PAR
  path whenever login uses PAR.
- Overlaps with: PLAN-05 and PLAN-06, inside the new module; strictly sequential.
- Adjacent to: API Sheriff's `bff/cookie/` (stays there, ADR-0033 Q6).

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-07-session-step-up-and-binding-seam.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
