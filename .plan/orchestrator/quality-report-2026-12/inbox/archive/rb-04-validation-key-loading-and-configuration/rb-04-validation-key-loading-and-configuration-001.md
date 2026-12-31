envelope_version=1
sender_type=plan
sender_id=rb-04-validation-key-loading-and-configuration
epic=quality-report-2026-12
kind=landing
created=2026-12-31T13:11:59Z

```landing-facts
schema=landing-facts/1
plan_id=rb-04-validation-key-loading-and-configuration
epic=quality-report-2026-12
pr=#1115
merge_state=merged
cleanup_owed=false
deliverables_total=34
deliverables_done=34
total_tokens=unknown
harness=claude
model=claude-fable-5-2,claude-sonnet-5-6
effort=not-named
plugin_version=0.1.2369
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
```

## Deliverables

All 34, in two pull requests:

- #1114, merged `656295c9`, deliverables 1 to 19 (parts A to D), 70 files. All four `main` runs green.
- #1115, merged `8696934d`, deliverables 20 to 34 (parts E to I), 73 files. All four `main` runs green.

Finding ids closed:

- `code-review-validation.adoc`: VS-1, VS-2, VS-3, VS-4, VS-5, VS-6, VS-7, VS-8, VS-9, VS-10, VS-11, VS-12, VS-13, VS-14,
  VS-15, VS-16, VS-17, VS-18, VS-19, VS-20, VS-21, VS-22, VS-23, VS-25, VS-26, VS-28, VS-29, VS-30, VS-31, VS-33, VS-34.
- `test-review-validation.adoc`: TB-1, TB-2, TB-3, TB-4, TB-5, TB-6, TB-7, TB-9, TB-20.
- `security-review.adoc`: SX-5, SX-6, SX-12, SD-1, SD-6.
- `documentation-review.adoc`: DV-1, DV-15, DV-16, DV-21, DV-27.

### Consumer-visible behaviour (for the hand-off notes)

New refusals:

- `IssuerConfigBuilder.build()` refuses a second call, more than one key source (before: the first won), a blank
  `expectedAudience` or `expectedClientId`, and a null claim mapper.
- `TokenValidator` refuses two enabled issuers with one identifier. `WellKnownConfig.builder()` refuses a second, other
  endpoint. `HttpJwksLoader.initJWKSLoader(null)` throws.
- `EgressPolicy` refuses IPv6 addresses that carry a blocked IPv4 address (NAT64, 6to4, IPv4-translated and -compatible),
  `64:ff9b:1::/48`, `192.0.0.0/24`, `198.18.0.0/15`, `240.0.0.0/4` and `168.63.129.16`.
- At most 32 callers wait for the first key load of one issuer. HTTP 204 from the key server or discovery is a failed load.
- `aud` must be a string or an array of strings; a NumericDate that fits no 64-bit integer refuses the token; an object or
  array entry of a `scope` array refuses the token; `DPoP` beside `dpop` is refused as two proofs.

Changed behaviour:

- One deadline bounds a whole exchange with the key server and discovery. `HttpJwksLoader` owns its refresh executor;
  `getScheduledExecutorService()` returns the caller's or null. Key sets from file or string: 256 KB instead of 8 KB.
- Key loading starts last in the `TokenValidator` constructor. `equals`/`hashCode`/text forms of the transport
  configurations changed.
- A `scope` array drops nulls and splits entries at spaces. `KeycloakDefaultRolesMapper` gives realm roles without a `roles`
  claim; `KeycloakDefaultGroupsMapper` registered for another claim fills it from `groups`. A mapper of `sub` is asked for `sub`.
- Request records: one deep header copy, `httpHeaders()` names in lower case, case-different names merged.
  `ClaimValue.forList` copies. `providesScopes/Roles/Groups` with an empty collection is true without the claim.
- No token or claim content in records, exception messages or `toString()` (request records, content classes, `DecodedJwt`,
  `ClaimValue`).

Public API:

- New: `commons.transport.ExchangeDeadline` (COMMONS-4), `EgressPolicy.isAllowLoopback()`/`getAllowedHosts()` (COMMONS-3),
  `ClaimMapper.sourceClaim(String)` and `StrictStringListMapper` (VALIDATION-8.10).
- Removed: `HttpJwksLoaderConfig.isOwnsExecutor()`, event type `MISSING_RECOMMENDED_ELEMENT`, `TokenBuilder.createIdToken(DecodedJwt)`.

Log records:

- New WARN `TokenSheriff-178` (refresh switched off), `-179` (clock skew above 300 s), `-180` (relaxed check), `-181`
  (replaced standard mapper), `-182` (signature validation failed; was ERROR-catalogued `-200`, now retired). Alerts on 200
  have to follow. `-112` removed; texts of `-116` and `-131` changed.
- A refusal by a custom `TokenValidationRule` is logged as `-159` and counted, also on a cache hit.

No new dependency and no new setting.

## Hypotheses

- Forged line, control characters, parser array hand-over (D1-D3): confirmed by the new tests failing before the fix;
  hand-over at `NonValidatingJwtParser#rejectAccounted` and `JweDecryptor.RejectionReporter#report`.
- Text of a broken status line reaches the log (D2): refuted, cui-http 3.4 cleans it; the loader sanitizes as a second line.
- Stall ends refresh and first load; cancelling the exchange ends a stalled body (D5): confirmed by the stall tests.
- Redirect policy settable without changing cui-http (D9): confirmed (`HttpJwksLoaderConfig.java:543`,
  `WellKnownConfig.java:146`); `sameOrigin()` is the default, so setting it changes nothing a caller sees.
- No shipped or test configuration has two enabled issuers with one identifier (D12): holds, the reactor build and CI's
  integration tests pass with the new refusal.
- Special-purpose addresses pass the guard (D15): confirmed, 13 cases red before.
- `build()` can name egress relaxations only with a new accessor: confirmed (`EgressPolicy.java:139-147`).
- Documented issuer builders without an audience: none in the merged documents.
- Quarkus mapper beans must hand the source claim through a wrapper: refuted, `getMapper()` returns the mapper itself
  (`KeycloakRolesMapperBean.java:66`).
- No test compares the catalogue row of `TokenSheriff-131` with its template: holds as far as a search of the tests shows.
- No other record logged at a level that differs from its class: confirmed after the move; `LogRecordLevelAgreementTest` had
  named four sites in `TokenSignatureValidator`.
- DPoP validator refuses two values once both are kept: confirmed (`DpopProofValidator.java:198`, test
  `shouldRejectTwoSpellingsOfTheDpopHeader`).

## Findings

- Sonar: 3 on #1114 and 14 on #1115, all fixed; 0 open at both merged heads. Nothing dismissed.
- Code review and security-expert review ran before each pull request; the security reviewer read the fixes. The only
  production change after the last security reading of #1115 is one Javadoc sentence.
- CodeRabbit: all threads of both pull requests answered and resolved. Declined, and accepted by the reviewer: deriving the
  announced claim names from shared metadata (follow-up), logging the rule's message (required by deliverable 32), explicit
  test factories for the request records, iterative cleanup in the reload sample.
- A new guard came out of the reviews: `AnnouncedClaimNamesTest`.
- The description of #1115 still named an `equals`/`hashCode` disagreement of the request records that the lower-casing fix had
  closed; the sentence was removed after the merge. The squash commit on `main` does not carry it.

## Decisions taken without asking

- Two pull requests, to stay under 100 files. Parts G, H and I are one commit (shared files).
- WARN `-181` also for `nonce`, `acr`, `amr`, `auth_time`, `at_hash`, `sid`. New API of VALIDATION-8.10. Record 200 replaced
  by 182. Refusal without event type counted as `CUSTOM_RULE_REJECTED`. Header names lower-cased.
- Effort: not named in the call. Model changed from `claude-fable-5-2` to `claude-sonnet-5-6` during the run (user).
- Commits no full review saw: #1114 `f5ac418b`, `f7aa2ad4`; #1115 `943209e9`, `9b862fa6` (tests only) and the merge
  `d577b5c6` (`package-lock.json` only). CodeRabbit checked the changed code in thread replies.
- Commit trailer: the session's attribution lines, not the trailer of `resolve`.

## Questions asked

- Merge #1114 and the second pull request on CI's integration tests without the local run, because the build machine does not
  forward the host ports? Answer: "land it" (yes).

## Residue

- No local integration-test run stands behind either pull request (machine port-forwarding fault).
- `BffLoginSpecIT.shouldStartLoginAtIdentityProvider` is unstable: it failed once in CI on #1114 and once in the merge queue of
  #1115; Keycloak answered the credential submit with 200 instead of a redirect (`BffBrowser.java:188`). Cause not read further.
- The merge queue removed #1115 once with `branch_protection_failure`: GitHub evaluated `build / conclusion` as in progress
  two seconds after it had finished (rule suite 6213403602). Enqueued again, merged.
- `doc/validation/faq/keycloak.adoc` still says RFC 7519 requires `sub` (DV-28 plan).
- String entries of a `scope` array are split at spaces; the first `Authorization` value is read; an exception other than
  `TokenValidationException` from a custom rule passes through; a `TokenValidationException` may carry a null event type;
  header names print joined with ", "; a present non-list `scope`, `roles` or `groups` claim throws `IllegalStateException` in
  the helpers.
- `LogRecordLevelAgreementTest` misses a record passed through a variable. `LogRecordSanitizationGuardTest` reads source text,
  not types.
- WARN `-180` is not written for a relaxed loader handed over with `jwksLoader(...)`; `TokenSheriff-139` and `-168` log a
  configured URL whole; Teredo, ISATAP and self-chosen NAT64 addresses are judged as IPv6.
- Test classes above 500 lines that grew: named in both pull request bodies.
- `java:S7467` cannot be met with `_` (Java 21).
