# PLAN-15: Land the open Dependabot pull requests

epic: quality-report-2026-12
workstream: WS-05

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** Two deliverables, on the operator's word of 2027-01-01: land every open Dependabot pull request and fix the code where
> one needs it. On 2027-01-01 one is open: #1118, `dsl-json` 2.1.0 to 2.2.0. Its build is red. No id in the quality report.
>
> **Size.** One small pull request, about 5 files.
>
> **Grounding.** Every OBSERVED claim was read at `52103fe6`, in the CI log of #1118 and in the published sources of both library
> versions (2027-01-01). Nothing was built.

## Objective

No Dependabot pull request stays open because a test or a line of code rests on the behaviour of the old version. The library
reads the answers of the provider and the tokens, so the update is checked as a security change, not only until it is green.

## Deliverables

1. **`dsl-json` 2.2.0** (#1118). One test fails: three rows of
   `UserInfoClientDocumentTest.shouldRefuseMemberNameWithTheHashOfAnEarlierOne`. Version 2.1.0 dropped the backslash of an escaped
   member name and hashed what was left, so `su\b` had the hash of `sub`. Version 2.2.0 hashes the decoded name, so the rows
   with a backslash describe no collision any more. That is the expected reading; confirm it row by row before you change one. The
   rows without a backslash must stay and pass, because a converter still binds a member by the hash of its name alone.
   Then read what rests on the old behaviour: `ProviderAnswerLimits.duplicateTopLevelMember` takes two hashes of a name because the
   old version computed two, and its Javadoc and that of the test say so. Simplify the check only when one hash is proven to cover
   what the converter binds by, on its fast and on its slow path; otherwise keep both and correct the texts. Replace the
   three rows by rows that fit the new version: an escaped name that decodes to `sub` beside a plain `sub`, and a name whose
   decoded form has the hash of `sub`. Read the other changes of the version as well: the parsing of `int`, `short`,
   `boolean` and floating point numbers was rewritten, and new settings exist. Check what the limits and the strict converters of the
   client and of the validation module rely on. The version stands in three places of two `pom.xml` files (library and annotation
   processor); all three change together.
   Done-when: every build of the reactor and the integration tests pass with 2.2.0; each changed or removed test row is named in the pull
   request with the reason; a document with a repeated member, by name, by an escaped name and by hash, is still refused at the
   token, error and userinfo answer, each with a test; the pull request lists the behaviour changes of the library that were read
   and what each means here.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: implementer
2. **Every other open Dependabot pull request.** List them at the start and again before the merge. One that is green, only raises
   a version and has no open comment is merged through the merge queue. One that is red is read, and the code is fixed in the
   pull request of this plan. A major version, a new dependency or an update that weakens a check goes to the operator first.
   Done-when: no Dependabot pull request is open, or the inbox message names each one left with its reason.
   - Skills: pm-dev-java:java-core
   - Persona: implementer

Done-when for the plan: both deliverables meet their Done-when; the Sonar read at the head shows no open new-code finding (a
failed read is `unknown`, never `0`); every review comment is answered and resolved.

## Standing Constraints

- Work on a branch of this plan that contains the change of the Dependabot pull request, not on the branch of Dependabot.
  Dependabot closes its own pull request when `main` has the version; close it by hand with a comment when it does not.
- A red test is a question, not an obstacle: never delete, disable or weaken one before its reason is named. When the new version
  accepts something the old one refused, stop and report it to the operator.
- The failed build passed the validation module and the validation extension, failed in the client module and skipped the session module.
  Nothing that builds on the client has been shown to pass with 2.2.0, the native image included: expect more.
- Do not set `hashMatch` on the mapped members and do not change the production types: PLAN-13 (deliverable 1) owns that.
- No new dependency without the operator's word. Do not change `.github/dependabot.yml`: PLAN-03 owns it.
- Start the integration-test command with `maven run --env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel
  --timeout 1800`, as a background command. One integration stack per machine (`AGENTS.md`).
- Behaviour a consumer can notice is named in the pull request and in the inbox message, for the hand-off notes to API Sheriff,
  Audit Notary and the NiFi extensions.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: one test method fails on #1118, in three rows — read in the log of run 53104552938 for `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/UserInfoClientDocumentTest.java` (line 226)
  - verdict: corroborated | checked_at: 52103fe6 | by: quality-report-2026-12/operator-request | rescoped: n/a | evidence: three error lines of this method, "nothing was thrown"; the log names no row, the three are inferred from the change of the library
- OBSERVED: 2.2.0 hashes the decoded name of an escaped member, 2.1.0 the characters without the backslash — read in the sources of both versions, `JsonReader.fillName` and `scanDecodedName`, for `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ProviderAnswerLimits.java`
  - verdict: corroborated | checked_at: 52103fe6 | by: quality-report-2026-12/operator-request | rescoped: n/a | evidence: the diff of JsonReader.java; getLastHash recomputes the same decoded hash in 2.2.0
- OBSERVED: 2.2.0 still binds by the hash alone by default — read in `JsonAttribute.hashMatch` of both versions, for `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/UserInfoResponse.java`
  - verdict: corroborated | checked_at: 52103fe6 | by: quality-report-2026-12/operator-request | rescoped: n/a | evidence: boolean hashMatch() default true in 2.2.0
- OBSERVED: the version stands in two files — read at `token-sheriff-validation/pom.xml` and `token-sheriff-client/pom.xml`
  - verdict: corroborated | checked_at: 52103fe6 | by: quality-report-2026-12/operator-request | rescoped: n/a | evidence: validation pom twice, client pom as property version.dsl.json
- HYPOTHESIS: one hash covers what the converters of 2.2.0 bind by — confirm/refute at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ProviderAnswerLimits.java` § `duplicateTopLevelMember` (verify-at-outline)
  - verdict: unverifiable | checked_at: 52103fe6 | by: quality-report-2026-12/operator-request | rescoped: n/a | evidence: Needs the generated converters of 2.2.0

## Expected Surface

- OBSERVED: `token-sheriff-client/pom.xml`
- OBSERVED: `token-sheriff-validation/pom.xml`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/UserInfoClientDocumentTest.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ProviderAnswerLimits.java`
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/hardening/TokenResponseAdversarialTest.java` (rows on a repeated member)

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-09 (the `pom.xml` of the client and `TokenResponseAdversarialTest`). Whichever of the two lands second takes `main`
  in and builds again before its merge. PLAN-13 waits for this plan; PLAN-03 and PLAN-08 name whole source trees
- Adjacent to: PLAN-13, which makes the client read its members by name; it starts from the version this plan lands

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-15-dependabot-pull-requests.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
