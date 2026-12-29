envelope_version=1
sender_type=plan
sender_id=rb-02-quarkus-request-handling
epic=quality-report-2026-12
kind=landing
created=2026-12-29T04:54:41Z

```landing-facts
schema=landing-facts/1
plan_id=rb-02-quarkus-request-handling
epic=quality-report-2026-12
pr=#1096
merge_state=merged
cleanup_owed=false
deliverables_total=25
deliverables_done=24
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2351
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=0
review_body_findings_handled=0
sonar_open_new_issues=0
```

# Landing: PLAN-02 Validation extension for Quarkus (WS-04)

## Deliverables

The plan landed in two pull requests, split at the 100-file limit of the reviewer.

- **#1094** (merged as `e0f5e886`, head `427a07d1`, 83 files): Parts A to F, deliverables 1 to 18.
  Build enforcement of `@BearerAuth` (`VALIDATION-11.3`), access log, strict configuration (`VALIDATION-11.4`),
  integration-test specs, DPoP request handling.
- **#1096** (merged as `3d3ae043`, head `116a289d`, 39 files): Parts G and H, deliverables 19 and 21 to 25.
  - D19 (SC-1): a token cookie is refused for a state-changing or `Upgrade` request that is not shown to come from the
    application's own origin, and for a doubled cookie; default cookie name `__Host-Bearer`; new `VALIDATION-11.6`,
    WARN records `TokenSheriff_Q-106` to `Q-108`, threat-model row E10.
  - D21 (QK-15, QK-16): `JsonWebToken.getClaim` returns JSON values for claims without a known type; the empty token
    returns 0 for its time methods.
  - D22 (SX-10): `getName()` is documented as display only; data is keyed by issuer and `sub`.
  - D23 (DV-7): every rejection of `@BearerAuth` is a problem document (`application/problem+json`).
  - D24 (QK-31): a rejection needs no JSON provider (boot test without one; on the base 2 of 2 failed).
  - D25 (QK-14): the exception mapper's 401 carries the `Bearer` challenge and no-store headers.
- **D20 (SC-5) built nothing**: #1087 had fixed it before the plan started. Hence 24 of 25 deliverables done by this
  plan; none is open.

Evidence at the head of #1096: `verify -Ppre-commit` 9605 tests, integration-test command 227 specs, CI green,
Sonar 0 open and quality gate OK, review gate `all_handled`. The four workflow runs of the merge commit `3d3ae043` on `main` are green (Maven Build 52450197681,
Integration Tests 52450197802, End-to-End Tests 52450197638, Scorecard 52450197640), as were those of `e0f5e886`.

Consumer-noticeable changes of #1096: default cookie name; cookie `POST` from another origin, from a non-browser
client without `Sec-Fetch-Site` and `Origin`, or from a CORS front end is refused (no opt-out); rejection bodies changed
from the old JSON entity to problem documents; `error_description` reduced to RFC 6750 characters; `getClaim` types.
New public API: `ProblemDocument`, two-argument constructor of `JsonWebTokenAdapter`.

## Hypotheses

- Spec premise corrected (D1 to D3): RESTEasy registers a class with resource methods as a bean, so "is no bean" does
  not find a sub-resource created with `new`. A class-file scan of bean methods for `new K` was added.
- D24: the missing challenge without a JSON provider was confirmed by a boot test on a copy of `e0f5e886` (no
  `WWW-Authenticate`, no `Content-Type`, empty body).
- D21: the claim value of an unknown date claim of the test token is a number in milliseconds (read from a run).
- Stated by the security reviewer from memory, not verified: browsers may send no `Sec-Fetch-Site` with a WebSocket
  handshake. The compatibility document names the case as possible.

## Findings

- Found by the gates of #1094: an application with the BFF extension alone answered 500 (issuer list read for the
  DPoP challenge); the configuration guard refused names derived from environment variables. Both fixed there.
- Review of #1096 (CodeRabbit, 6 threads): a request whose method cannot be read was accepted with
  `Sec-Fetch-Site: same-origin`, against `VALIDATION-11.6`. Fixed in `116a289d` with a test seen failing first.
  The other five corrected documents and Javadoc (a token without `sub` as a key among them).

## Decisions taken without asking

- The split into two pull requests, and the merge of `main` (#1095) into the second branch.
- `@Vetoed` classes are exempt from the no-bean rule; a repetition of `@BearerAuth` with fewer requirements is refused.
- Quoted name segments in configuration keys are refused.
- Cookie guard: `Sec-Fetch-Site`, where present, decides alone; any `Upgrade` header makes a request unsafe; the
  method match is case-sensitive; an address with user information names no origin; an unreadable method is refused.
- The exception mapper sends the `Bearer` challenge only, no `DPoP` challenge (it sees no configuration); stated in
  Javadoc and `error-model.adoc`.
- `getClaim` returns the JSON value of the token also for a claim a claim mapper replaced; stated, not changed.
- **Commits no reviewer saw**: `427a07d1` of #1094 (import forms only) and `116a289d` of #1096 (the fixes of the
  review: the unreadable-method refusal with its test, documents, Javadoc). CodeRabbit skipped `116a289d` on its rate
  limit; `resolve` marks it `review_complete_after_handling`.
- Sourcery (optional) reviewed neither pull request: #1094 for its size, #1096 because the monthly allowance was used.
- Executor skew: executor 0.1.2351, lane 0.1.2358, continued under the owner's rule of 2026-12-22.
- The first integration run at `116a289d` was killed while native-image built (exit code 137, memory limits set, no
  other build running); the second run was green. No check was rerun on CI.

## Questions asked

Eight, at the start, all answered by the user: D5 drop vendor headers; D11 refuse startup; D15 correct the texts;
D17a in the library; D17b refuse at once; D19 both; D21 JSON values; D23 problem documents.

## Residue

- For PLAN-10, answered in the review of #1094 and not built: a generic default method with a bridge overridden with
  fewer requirements (unverified); a private superclass method that shadows a secured interface default is refused
  wrongly; port 0 is accepted as public origin; the Object-method exemption with JAX-RS annotations from an interface;
  the two optional re-grounding items (`@Context JsonWebToken` parameter check, `BeanInfo.isProducerMethod()`).
- Stated limits of the cookie guard (compatibility document): cross-site `GET` is accepted; same origin is not same
  application; host names with an underscore are not parsed by `java.net.URI` and so refused; a client that sends
  `Upgrade: h2c` with the cookie is refused.
- The review-fix tests of #1094 were not seen failing before their fixes (the fixes were written first).
- `review-gate` for #1096 counted 0 review-body findings, which matches my reading: the body repeats the six inline
  findings only. For the merged #1094 it now reports `review_body_findings_handled: 0` of 15, although each was
  answered and the gate allowed the merge then: its dispositions are not kept.
- `ci pr reply` failed once because the path of `prepare-comment` was not written in the same call; the result was
  posted in the pull request body instead.
