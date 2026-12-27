envelope_version=1
sender_type=plan
sender_id=rb-22-token-kind-refusal
epic=client-framework-aspects
kind=landing
created=2026-12-26T03:00:01Z

```landing-facts
schema=landing-facts/1
plan_id=rb-22-token-kind-refusal
epic=client-framework-aspects
pr=#1069
merge_state=merged
cleanup_owed=false
deliverables_total=4
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2319
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=6
review_body_findings_handled=6
sonar_open_new_issues=0
```

# Landing PLAN-22: refuse a token whose `typ` names another kind (SA-1 first part, VC-17)

Pull request #1069, merged through the merge queue as `8e004760` on 2026-12-26. Final head of the branch: `4d772b4e`.
24 files changed. Worktree removed, branch pruned locally and on the remote, main checkout on `main` at `8e004760`.

Workflow runs of the merge commit on `main`: all four completed with success (Maven Build with the snapshot deploy,
Integration Tests, End-to-End Tests, Scorecard); listed again after the runs were done, no further run appeared.

## Behaviour a consumer can notice (for the hand-off notes: API Sheriff, Audit Notary, NiFi extensions)

Newly refused, with or without `expected-token-type`, event `TOKEN_TYPE_MISMATCH`, log record `TokenSheriff-143`:

- `createAccessToken`: a token whose header `typ` is `logout+jwt` or `dpop+jwt`.
- `createIdToken`: a token whose header `typ` is `logout+jwt`, `dpop+jwt` or `at+jwt`.
- A refresh token that is a JWT and goes through the header check is held to the same three types as an ID token.
- Spelling: any case, with or without the prefix `application/`, with a media type parameter (`logout+jwt;v=1`), with blanks
  around the value or after the prefix. A JWE is judged by the header of the inner JWS; the header of the encryption layer
  is not read for it.

Newly accepted:

- `createAccessToken` with `expected-token-type=at+jwt`: an access token typed `application/at+jwt` (RFC 9068 section 4). The
  configured value may be written in either form, in any case.
- `createIdToken` with `expected-token-type` set: the setting no longer applies there. An ID token typed `JWT` or without
  `typ` validates. So does every other token of the issuer that is not typed `at+jwt`, `logout+jwt` or `dpop+jwt` and passes
  the other checks, for example an access token typed `JWT`. A consumer that used the setting to narrow `createIdToken` loses
  that; it was the only way the setting could be used before, and it refused every normal ID token.

Unchanged: a token without `typ`, typed `JWT` or with any other value is accepted without the setting as before. With the
setting, an access token with a missing or different `typ` is refused as before; the comparison of the expected type is
strict (a parameter or a blank in the token's `typ` makes it another type). `validateWithoutTokenType` is unchanged. No new
setting, no new public API, no new log record, no refusal on a claim.

Keycloak 26: not affected. Keycloak 26.8.1 as the integration tests use it types access, ID and refresh tokens `JWT` and
logout tokens `logout+jwt`; the logout validator is untouched. The integration-test command passed locally at `bdb57a5f` and
at `4d772b4e` (Failsafe: 212 tests, 0 failures each), and the checks `integration-tests` and `e2e-tests` were green at every
pushed head and in the merge queue.

A consumer whose issuer sets `expected-token-type` to `logout+jwt` or `dpop+jwt` now refuses every access token; this is
documented, not checked at start. A configured value with a media type parameter (`at+jwt;v=1`) matches no token typed
`at+jwt`; documented, with a test row.

## Deliverables

1. Done. `TokenHeaderValidator.validateTokenType` takes the expected kind from the sealed `TokenValidationRequest` and refuses
   the foreign types. Control run with the validator of `04ecda64`: the five acceptances occur there in short, long and
   mixed-case form; after the change all are refused with `TOKEN_TYPE_MISMATCH`.
2. Done. The expected type applies to `AccessTokenRequest` only; both sides are reduced to the short form.
3. Done. `TokenKindMatrixTest` (24 cells: six kinds, two entry points, without and with the setting; six cells marked as the
   known limit of SA-1), with `TokenKindSpellingTest`, `TokenKindHeaderLayerTest`, `TokenHeaderValidatorTokenKindTest` and
   `TokenKindFixture`. Against the validator of `04ecda64` the matrix failed in exactly the cells of deliverables 1 and 2
   (19 of 50 invocations). New-code coverage reported by Sonar: 100.0 %.
4. Done. (a) `doc/validation/requirements.adoc` VALIDATION-8.6, (b) threat model row S5 with the limit, (c)
   `security-settings.adoc` and the Javadoc of `IssuerConfig`, (d) `quarkus-config-doc.adoc`, `JwtPropertyKeys`, the DEBUG line
   of `TokenClaimValidator`, (e) `doc/LogMessages.adoc` (description of record 143; the record text is unchanged).
   (f) The quality report was left alone: it did not record merged fixes (its README said findings are not updated there),
   and #1068 moved it out of the repository into the orchestrator epic during this run. SA-1 is partly fixed and VC-17 is
   fixed by `8e004760`; that record is the orchestrator's to make.

Plan "Done when": `verify -Ppre-commit` green at `4d772b4e` (8563 tests, no rewrite); integration tests green (above); Sonar
at `4d772b4e`: 0 open findings of the new code, count confirmed, quality gate OK; every review comment answered and resolved.

## Hypotheses

- The five acceptances and the two refusals at the base: CONFIRMED by runs of the matrix against the validator of `04ecda64`.
- No tested identity provider issues a token the new rule refuses: CONFIRMED by the integration tests against Keycloak 26.8.1
  (`token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/`, image at `docker-compose.yml:25`).
- The validator can tell the kind without a change of public API: CONFIRMED.
  `TokenHeaderValidator.validate(DecodedJwt, TokenValidationRequest)` (`TokenHeaderValidator.java:133`) receives the sealed
  request; the kind is read at `:276`. Callers at the base: `AccessTokenValidationPipeline.java:235-236`,
  `IdTokenValidationPipeline.java:130`.
- `doc/quality-report/` on the surface: REFUTED, see deliverable 4 (f).

## Findings

- SA-1: partly fixed (the `typ` part). Open: ID token against access token when both are typed `JWT` or carry no `typ`.
- VC-17: fixed.
- VC-2: one place closed as a side effect, the `typ` in the message of the type mismatch, now sanitized and bounded. The
  other places of VC-2 in `TokenHeaderValidator` are open.
- New, not in the report: a DPoP proof as a client makes it is refused at decoding (`FAILED_TO_DECODE_JWT`, record 103),
  because `JwtHeader` reads `jwk` as a string, before its `typ` is judged. Documented and tested; the matrix row "DPoP proof"
  is an issuer-signed token typed `dpop+jwt`.

## Decisions taken without asking

- The refusal reuses event and record 143; the second argument is the label of the expected kind ("access token", "ID token").
- `RefreshTokenRequest` is held to the longer list (as an ID token).
- The lookup among the foreign types is generous (parameter and blanks dropped); the comparison with the expected type is
  strict. This came from the security review before the pull request.
- No refusal at start of a configured value that names a foreign type: it would need a new log record; documented instead.
- Test classes split to stay below 400 lines; the formatter's star imports were kept.
- Files beyond the expected surface: `doc/bff/integrator-guide.adoc`, `doc/adr/0029` (one clause),
  `doc/developer/test-impl-mapping.adoc`, `doc/validation/security-reference.adoc`, `doc/validation/architecture.adoc`, Javadoc
  of `SignatureVerifiedToken`, `IdTokenValidationPipeline`, `TokenValidationRequest`, two comments in `TokenHeaderValidatorTest`,
  one overload in the test factory `JweTestTokenFactory`. Each stated the old rule or was needed by a test.
- The lane's commit trailer was not used; the session's attribution lines were.
- The pull request was opened before the local integration-test run, to use the waiting time.
- The security-expert review the spec asks for ran twice: on `bee23920` (no blocker or major; fixes in `5e6ad0de`) and on
  `bee23920..bdb57a5f` (no finding of minor severity or above; three wording notes in `4d772b4e`).
- CodeRabbit's finding "`createIdToken` no longer enforces the configured type" (stated in both reviews, shown as major in
  its merge-risk comment, with the words "warrants explicit acceptance before merging") was answered, not followed: it is
  deliverable 2 as written, which I took as the recorded approval. Declined too: generating the document tables from code;
  adding `secevent+jwt` and `token-introspection+jwt` to the lists (the spec fixes the list).
- Commits no reviewer saw: none. CodeRabbit's second review covers `fbcf5f8a..4d772b4e`. Sourcery did not review (its monthly
  allowance for open-source lines was used up).
- `review-gate` reported 0 findings in review bodies; my count is 6 (five in the first review, one repeated in the second),
  each answered in a comment on the pull request.
- Executor `0.1.2319` against lane `0.1.2329` (`skew`, distance 10): continued as the runbook allows.

## Questions asked

None. The inbox was empty at every read.

## Residue

- Second part of SA-1: a positive discriminator for ID tokens; `secevent+jwt` and `token-introspection+jwt` as foreign types.
- VC-2: raw `alg` and `typ` in the other exception messages of `TokenHeaderValidator`.
- `LogoutTokenValidator` and `DpopProofValidator` compare `typ` literally (no parameter, no blank handling); not touched.
- No validation at start of `expected-token-type` (a foreign type or a value with a parameter fails closed at runtime).
- Runbook: the kernel killed two of my builds for memory. The first, the native-image build, because I did not set the limits
  that my own notes hold (`QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g`, `MAVEN_OPTS=-Xmx1g`); neither the runbook's integration-test
  command nor `AGENTS.md` names them. The second, a `verify -Ppre-commit`, because I let another session's full build run
  beside it against the runbook's rule of one heavy build at a time. No test failed in either.
- Runbook: the build wrapper printed `exit 0` for the shell although its result said `status: killed` or Maven reported a
  failure; the result is read from `status` and the log.
