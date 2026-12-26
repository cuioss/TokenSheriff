envelope_version=1
sender_type=plan
sender_id=rb-24-bff-token-kind-default
epic=client-framework-aspects
kind=landing
created=2026-12-26T22:25:14Z

# Landing: PLAN-24, the BFF separates login and bearer tokens by default (SA-1, second part, BFF)

```landing-facts
schema=landing-facts/1
plan_id=rb-24-bff-token-kind-default
epic=client-framework-aspects
pr=#1074
merge_state=merged
cleanup_owed=false
deliverables_total=4
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-fable-5-2,claude-opus-5-6
effort=not-named
plugin_version=0.1.2339
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
```

## Deliverables

One pull request, #1074, merged as `cadeaa9f47a9a27535ba1ef933bf72bc1c864df9` from head `3b703479`.

1. **ID-token audience from the client: met.** `LoginIssuerAudienceDefault`, a SmallRye `ConfigSourceInterceptor`. `BffTokenKindBootTest`; `BffTokenKindSpecIT` with Keycloak and the native image.
2. **The client id is no audience of bearer tokens: met.** `LoginIssuerAudience`, called from `BffConfigMapper.map`. `BffClientIdAudienceBootTest` (start refused), `BffClientIdAudienceAcceptedBootTest` (starts with the switch), `TokenSheriffBffProducerAudienceTest` (WARN `TokenSheriffBff-112`).
3. **Integration test: met.** With the configuration of `dec3cdcd`, `shouldRefuseIdTokenOfLoginAsBearer` failed with "Expected status code <401> but was <200>". At `3b703479`: 221 integration tests, 0 failed, 0 skipped.
4. **Documents: met.** Guide, configuration reference, BFF-12, threat model, architecture, log messages, ADR-0035 clause. 0 broken links reported in the changed documents.

Builds at `3b703479`: `verify -Ppre-commit` with 8711 tests green and no file rewritten; the integration-test command green. Sonar at that head: 0 open findings, quality gate OK, 97.7 % coverage of new code. The runs of the merge commit on `main` (Maven with snapshot deploy, integration tests, end-to-end tests, Scorecard) are green.

## Configuration surface

For the entry `sheriff.token.issuers.<name>` whose `issuer-identifier` is `sheriff.client.issuer`, with `sheriff.bff.enabled=true`. The refusal and the warning read enabled entries only.

| Property | Default | What changes |
|---|---|---|
| `expected-id-token-audience` | now `sheriff.client.client-id`, when the entry names an audience for access tokens | A value of the integrator wins, and so does an `expected-audience` that names the client id beside an `expected-access-token-audience` |
| `expected-access-token-audience`, else `expected-audience` | unchanged | The start fails when the list holds the client id |
| `shared-token-audience-allowed` | `false`, unchanged | `true` accepts the client id; every start with a list that holds it logs `TokenSheriffBff-112` at WARN |

Message of the refusal:

> 'sheriff.token.issuers.main.expected-audience' holds the client id of 'sheriff.client.client-id' as an audience of access tokens. The ID token of a login names the client as its audience, so every endpoint that takes a bearer token would accept it. Remove the client id from the list: the BFF extension checks the ID token of a login against the client by itself, and the list names the audience of your API alone. If the audience of your API is the client id, accept it with 'sheriff.token.issuers.main.shared-token-audience-allowed=true'. An application that takes no bearer tokens sets 'sheriff.token.issuers.main.audience-validation-disabled=true' in place of the list; one that takes them must not, because the ID token of a login then passes without an audience check.

What a consumer has to do:

- Remove the client id from the list.
- Have the identity provider put the audience of the API into the access tokens of the login's client. The login validates its access token too, so without it every login is refused.
- With `expected-access-token-audience` set, take the audience of the API out of `expected-audience` when that list also names the client id. The existing check for a shared value refuses the start otherwise.
- An application that validates ID tokens of other clients of the same issuer itself names all their client ids in `expected-id-token-audience`.
- An application that only logs users in, with `audience-validation-disabled=true` and no list, changes nothing.

## Hypotheses

- **H1, the names of PLAN-23: confirmed.** `IssuerConfig.java:496` and `:1382`; `JwtPropertyKeys.java:265`, `:280`, `:294` (lines at `dec3cdcd`).
- **H2, the BFF can set a default before the validator is built: confirmed at configuration level only.** `TokenValidatorProducer.init` (`:132`) creates the `IssuerConfigResolver` itself and offers no seam, hence the interceptor.
- **H3, the producer already compares the login's issuer with the entry: refuted.** No such comparison existed in the BFF main code. New rule: the entry whose `issuer-identifier` equals `sheriff.client.issuer`.

## Findings

- **Pre-existing, validation module, not fixed here:** two enabled entries with one issuer identifier. `TokenValidator` keys its configurations by issuer (`TokenValidator.java:303-327`) and the last one wins, so an entry with `audience-validation-disabled=true` can replace a checked one. Found by the code review by reading, not reproduced. Suggestion: refuse duplicates at the start.
- **Pre-existing, documents:** 51 anchors under `doc/` have a dot in the id, as `[#VALIDATION-8.8]`. By the code reviewer's knowledge of Asciidoctor, the shorthand reads the dot as the start of a role, so links to them may miss the section. GitHub's rendering showed no such id for 8.8, which was not conclusive. The repository's link checker accepts them.
- **Reviews before the pull request:** code review with 0 blocker and 0 major; security review with 0 critical, 0 high and 1 medium (first point of the Residue). The security agent read the fixes twice more. Its last four wording notes were applied in `4dd804af` without a further reading.
- **CodeRabbit on `4dd804af`:** 2 findings, both in the review body, no thread. The `review-gate` figure is the same. The condition of the warning was corrected. The default's effect on other callers of `createIdToken` is what deliverable 1 asks for and is now documented.

## Decisions taken without asking

- The user's start of the run was taken as the release to change BFF main code.
- The default applies only when the entry names an audience for access tokens, so a login-only application stays as it was.
- The refusal is checked whatever `audience-validation-disabled` says, because the validator applies a list that is set all the same.
- A BFF warning (`TokenSheriffBff-112`) beside the validation module's `TokenSheriff-174`.
- One addition outside the BFF extension's main code: `IssuerConfigResolver.enabledIssuerNames`, public and static, so that the check reads the validator's entries.
- The test realm got mappers for the API audience and for `bff-client` in ID tokens, instead of an explicit ID-token list, so that the native image exercises the default.
- Commit trailer of the session instead of the one `resolve` names.
- **Commit no pull-request reviewer saw:** `3b703479`, two documents (`integrator-guide.adoc` and the BFF `quarkus-config-doc.adoc`). CodeRabbit skipped it; `resolve` marks its review as complete after handling.
- Sourcery (optional) did not review: its monthly allowance is used up until 1 January 2027.

## Questions asked

- One, at the setup: the executor was at 0.1.2319 and the lane at 0.1.2339, a distance of 20. The user agreed, and `.plan/execute-script.py` of the main checkout was regenerated to 0.1.2339. After the merge the lane is at 0.1.2344, within the allowed distance.

## Merge conflicts

None. `main` did not move from `dec3cdcd` during the run, so no merge of `main` was needed.

## Residue

- **Follow-up, security (medium):** an application with `audience-validation-disabled=true` that also takes bearer tokens accepts the ID token of a login, and the BFF extension does not warn. The spec exempts login-only applications, and the extension cannot tell the two apart at that place. Guide, refusal text and threat model name it. Idea: a WARN from the deployment processor when `@BearerAuth` is used.
- An application's own `TokenValidator` bean is outside the check, which reads the issuer entries. Named in guide and threat model.
- The interceptor has no `@StaticInitSafe`. The code review rated this as failing closed; left as it is.
- The jar of the integration-test module is published as a snapshot, as before this plan. It now also holds `GET /bff-test/tokens`, which returns the tokens of a session. Worth a look whether that module should be deployed at all.
- **Runbook:** a native image needs the machine without any other Maven run, single-module tests included. The kernel killed one beside a `test -pl` run of another session, which cost 12.5 minutes and a second full run.
- **Runbook:** a routed or wrapped build shows two `maven.py` processes. Watching the first pid reported a build of another session as ended while it was still running; look for the Maven JVM (`classworlds`) as well.
- **Runbook:** `review-gate` accepts a `--disposition` only with the ids it prints itself (`coderabbit minor minor-1`), so run it once without dispositions first.
