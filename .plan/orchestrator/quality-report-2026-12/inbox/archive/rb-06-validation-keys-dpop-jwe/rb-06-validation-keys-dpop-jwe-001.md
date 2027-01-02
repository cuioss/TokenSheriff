envelope_version=1
sender_type=plan
sender_id=rb-06-validation-keys-dpop-jwe
epic=quality-report-2026-12
kind=landing
created=2027-01-02T16:34:33Z

```landing-facts
schema=landing-facts/1
plan_id=rb-06-validation-keys-dpop-jwe
epic=quality-report-2026-12
pr=#1122
merge_state=merged
cleanup_owed=false
deliverables_total=21
deliverables_done=21
total_tokens=unknown
harness=claude
model=claude-opus-5-6
effort=not-named
plugin_version=0.1.2373
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=0
review_body_findings_handled=0
sonar_open_new_issues=0
```

# PLAN-06 landed: keys, DPoP proofs, JWE and the access-token cache

## Deliverables

One pull request, #1122, 79 files, merged as `947c391b`. All four workflow runs of that commit on `main` are green. All 21 deliverables are met; its body names the test for each.

| # | Finding | Outcome |
|---|---|---|
| 1 | VC-1 | An EC coordinate that is too long, not below the field prime or off the curve is refused, for a key set, a proof `jwk` and a JWE `epk` |
| 2 | VC-9, TA-8 | A key that can verify nothing is not installed |
| 3 | VC-7, TA-7 | A `Jwks` object passes the limits of the text |
| 4 | VC-3, VC-4, TA-1 | A malformed or over-nested proof is a typed refusal |
| 5 | VC-11, VC-12, SD-5, TA-5 | Private members in the proof `jwk` are refused, `/a%2Fb` is not `/a/b`, no query string in a log or message |
| 6 | SD-2, TA-6 | Claims and thumbprint before the signature; at most 8192 and 32 bits |
| 7 | VC-22 | A `cnf.jkt` that is no string is refused, another confirmation method is reported |
| 8 | VC-10 | A `jti` is kept for proof age plus clock skew plus one second |
| 9 | VC-13 | The store holds a digest; a blank `jti` is refused |
| 10 | SA-5 | The reach of the store is documented |
| 11 | VC-16 | The settings copy what they are given |
| 12 | SA-7 | A weak decryption key and `RSA1_5` fail at construction |
| 13 | VC-21 | Padding and a short GCM tag are refused |
| 14 | TA-3 | The decompression limit is tested at its edge (proven with the limit raised by one) |
| 15 | DV-11, SA-8 | The decryption specification and its diagram describe what exists |
| 16 | VC-8 | `use` and `key_ops` are honoured |
| 17 | VC-6 | A key with `alg` verifies that algorithm only |
| 18 | SA-9 | A published private member is reported, without its value |
| 19 | SA-2 | A cache hit needs the signing key to be active or in its grace period |
| 20 | VC-20 | A very large `exp` no longer escapes as `DateTimeException` |
| 21 | TA-11 | The shutdown test looks at the executor (proven without the line that stops it) |

## What a consumer notices

- Newly refused: over-long EC coordinates, OKP values that are no curve point, RSA keys with an even modulus or
  exponent or above 8192 and 32 bits, Base64url parts with padding, strings that are no valid UTF-8, GCM tags that are
  not 16 bytes, an `RS*`/`PS*` token whose `alg` is not the one its key names, keys published for another use, and a
  cached token whose key was withdrawn.
- No longer starts: an application with an RSA decryption key below 2048 bits, an unsupported curve, or `RSA1_5` in its
  JWE preferences.
- A key set object without `keys` counts as `JWKS_JSON_PARSE_FAILED`, as the text did.
- Log records `TokenSheriff-183`, `-184`, `-185` are new, the text of `-120` changed.
- API: changed `AccessTokenCache.get`/`put`, `TokenSignatureValidator.validateSignature`, the canonical constructors of
  `JwkKey` and `KeyInfo`; removed the `BigInteger` coordinate accessors of `JwkKey`,
  `DpopConfig.DEFAULT_CLOCK_SKEW_SECONDS`, `JweDecryptionConfig.equals` and `getDecryptionKeyIds`.

## Hypotheses

- Confirmed by a first red run: an over-long coordinate ended the construction of `TokenValidator`; a padded token was
  accepted; an over-nested proof was accepted; the cached token of a withdrawn key was accepted.
- Deliverable 15: the spec names "the order of the property names" for the default decryption key. That order is not
  guaranteed: it is the first key the configuration reports. Documented that way.

## Findings

- Own security review: a stray quote behind a literal hid brackets from the nesting check, so the header of an
  unauthenticated token could end in a `StackOverflowError`. Fixed; the second reading tried 6 million forged headers
  without a bypass.
- Own code review: one malformed `use` or `key_ops` cost the whole key set. Fixed.
- CodeRabbit: 7 inline findings, none in the review body, all fixed in `b1127fd9` and confirmed in their threads. One
  was a defect: a number with a huge exponent in an ignored member of one key cost the whole key set.
- Sonar: three `java:S1192`, fixed. Quality gate passed, 94.2 % coverage of new code.
- Sourcery (optional) refused the size: 4,602 changed lines, its limit is 2,500.

## Decisions taken without asking

- A key skipped for `use` or `key_ops` is logged at DEBUG and counts no event: providers publish encryption keys routinely.
- A cached token whose issuer is not served is removed and validated in full later.
- A refused cached token counts no cache hit: `AccessTokenCache.get` takes the key check as a parameter.
- An even RSA modulus or exponent is refused too, which the spec does not ask for.
- No reviewer saw as a whole: `b1127fd9` (its fixes were confirmed one by one) and `25c0a743` (merge of `main`).

## Questions asked

- D17: exact algorithm when the key names one, family rule only without `alg`. D19: check the key on every hit.
  D6: 8192 and 32 bits. D18: warn only. All as recommended.
- Restart of Rancher Desktop: approved, done once.
- Deletion of two stale port rules in its virtual machine, also when they return during this plan: approved. Three
  were deleted in all.

## Residue

- Follow-up: an unknown member nested tens of thousands of levels deep in a key set overflows in `skip()` of DSL-JSON. It
  existed before; only the issuer or the operator controls that text.
- A malformed string, or a number with more digits than the parser takes, still fails a whole key set.
- `java:S7467` cannot be fixed in `token-sheriff-validation`: it is compiled for Java 21.
- DSL-JSON 2.2.0 (#1120) reads `1.` followed by whitespace as a number, which 2.1.0 refuses, so an ignored member with
  that value no longer fails the key set. Reported by that session, not checked here; harmless.
- `BffLoginSpecIT` was unstable in CI until #1121, which fixed it.
- Runbook: ports 1443 and 1090 of Rancher Desktop go dead after a stack is stopped, because a DNAT rule for the port stays
  in the `nat` table of the namespace of `dockerd` (distribution `rancher-desktop`). `AGENTS.md` says no further run
  repairs it, but not what does: a restart helps until the next stop, deleting the stale rule helps at once.
- Runbook: an integration run with `--env` is not routed to the build server. It runs inside the call and ends with the
  time limit of the calling tool unless that moves it to the background.
