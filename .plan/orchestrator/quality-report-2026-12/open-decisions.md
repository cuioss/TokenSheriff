# Open decisions of the operator

epic: quality-report-2026-12

> Hand-written record. Each row is a choice a finding leaves open and that changes what a consumer can notice: a new refusal,
> a changed default, a changed public signature, a new setting or dependency. Each spec is written to the **default** named
> here. Where the spec says "Ask the operator", the run asks before it builds; where it does not, the run takes the default.
> To choose differently, say so before the plan is launched, and the orchestrator changes the spec. An answered row moves to
> `epic.md` § Decisions.

## PLAN-01 client-login-flow

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | CF-1, SB-1 | Compare the access-token `iss` in all three grants | only where an ID token exists |
| A | CF-1 | A hand-built provider document without an issuer, and a `FlowContext` from the public `create`, stay accepted | refuse (touches about 35 test files) |
| A | CF-15, SB-3 | A new setting that demands `iss`, on `ClientConfiguration` only | also a key for Quarkus |
| A | CF-15 | The check of the arrival address stays a documented duty of the application | an API |
| A | CF-8 | Exact comparison of the issuer; a configuration that works with discovery today through a trailing slash is refused | tolerance on both checks |
| C | CF-14 | Refuse a login without `openid` (changed behaviour) | document |
| C | CF-13 | A missing ID token throws `ClientProtocolException` (changed type) | keep the type |
| C | SD-7 | Correct COMMONS-15 | count security events |
| C | CF-16 | WARN on a wrong `state` with a bounded rate; the BFF warning stays unchanged | no WARN |
| D | CF-2 | Two size settings, 32 KiB per string and 128 KiB per body; exposure in Quarkus and the BFF as the spec names | other names or defaults |
| D | CF-7 | Resend only on `use_dpop_nonce` | keep the wide rule and document it |
| D | SD-3 | The depth scan stays inside the client | move it to commons |
| E | CF-9, CF-10 | Check the redirect URI and the secret; a loopback `http` redirect then needs `allowInsecureHttp`, which also relaxes the back channel | narrow the Javadoc |
| F | CF-11 | Read `DPoP` challenges | state the limit |
| F | CF-12 | Refuse an empty challenge in the `verify` methods, which changes CLIENT-34 | keep |

## PLAN-02 quarkus-request-handling

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| B | QK-8 | Drop the proxy and vendor headers and use `remoteAddress()` only | a header-name setting with no default |
| D | QK-12 | Refuse an unknown key below `sheriff.token.` | WARN (then this plan follows the access-log plan) |
| E | TQ-19 | Keep relaxed TLS in the integration tests (the recorded TC-9 choice) and correct the texts | validate certificates in all client specs |
| F | SA-4 | Where the DPoP scheme is judged: in the library (reaches every pipeline consumer, API Sheriff included) or only in the extension — no default, the run asks | — |
| F | SA-4 | Refuse a bound token sent as `Bearer` at once | keep the present form behind a setting |
| F | QK-13 | A new optional public-origin setting with a requirement id | — |
| G | SC-1 | Change the default cookie name to a `__Host-` name, and refuse cross-site requests with no opt-out | keep the name; an opt-out |
| G | SC-4 | A live session plus a bearer token on BFF paths: refuse | only document |
| G | SC-5 | `Principal` in a BFF application follows `SecurityIdentity` | name the bearer token |
| G | QK-16 | `getClaim` returns JSON values | document the limit |
| H | DV-7 | Render rejections as problem documents | write a limit into COMMONS-11 |

## PLAN-03 build-benchmark-release

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | BT-1 | A run fails above 0.1 % failed requests | another share |
| A | BT-29 | Remove the CPU metrics script | repair it |
| B | BT-8 | Document that the grade hides regressions | rescale the scores |
| B | BT-10 | Trend "down" when throughput or latency is worse beyond the current 2 % | another rule |
| B | BT-12 | The published `status.json` / `latest.json` no longer always say healthy/success | keep |
| C | BT-19 | Trigger on push to `main` (release version commits then also start a run) | on a closed pull request |
| D | BT-7 | Add hit-only and miss-only benchmarks beside the headline ones | replace |
| D | BT-6 | Do not measure again on reference hardware; mark the cause as not established | measure |
| E | BT-30 | Ask before removing published members or dependencies of `benchmarking-common` (other repositories may use them) | — |
| F | SX-8 | Fuzz tests with existing libraries | a fuzz tool (new dependency); or change VALIDATION-9.4 |
| F | BT-21 | Ask if a class exempt from the per-class gate has logic | — |
| F | DV-32 | New `package-info.java` files without `@NullMarked` | with |
| G | SX-2 | Leave `.github/project.yml` alone (`npm-cache: false` is not set; a merge touching that file starts `release.yml`) | set it |
| G | SX-9 | The release runs the unit tests; neither `autoPublish=false` nor a component-list (SBOM) plugin is planned | add them |
| G | BT-20 | The four modules the finding names are the whole exclusion list for Central | another list |
| H | SX-7 | Protected environment with approval for the publishing secrets, and review on `main`: repository settings, an action of the operator, not in the plan | — |
| H | SX-13 | Whether the App secrets stop going to the integration and end-to-end workflows: not in the deliverable | plan it |
| H | SX-11 | Drop `benchmarking-common` from the BOM (API Sheriff may rely on the entry) | trust a given certificate (public API change); stop publishing |
| H | SX-14 | Which versions get security fixes, for `SECURITY.md`: the operator gives it | — |
| H | Dependabot alert 146 | Raise `jjwt` when a fixed version exists; the BOM keeps managing it (added 2026-12-27, handed over by `client-framework-aspects`) | take `jjwt` out of the published BOM (it is used in tests and benchmarks only) |

## PLAN-04 validation-key-loading-and-configuration

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| B | VS-1, VS-33 | Deadline derived from the existing timeouts | a new setting |
| B | VS-4 | Each loader owns its executor; the public `getScheduledExecutorService` and `isOwnsExecutor` change meaning | reference counting |
| C | VS-3, VS-7 | Refuse a second `build()` and a duplicate issuer identifier (new refusals) | warn only |
| C | SD-1 | Fixed limit on waiters, no new API | configurable wait and limit, own event, 503 with Retry-After |
| C | SX-6 | WARN above 300 s clock skew | refuse above a bound |
| C | VS-8 | 256 KB for file and string key sets | pass the validator's `ParserConfig` through |
| D | SD-6 | Document only | an off-by-default setting that refuses unresolvable names behind a proxy |
| D | VS-22 | Include the fields in `equals` | remove the generated `equals` |
| D | VS-21 | Refuse the second endpoint call | last call wins |
| F | VS-5 | A new default method on the public `ClaimMapper` SPI | another design |
| F | SX-12 | WARN when a standard mapper is replaced | refuse |
| F | VS-16 | Drop `null` scope entries and split at spaces | reject both |
| H | DV-21 | Move TokenSheriff-200 to the WARN range, so the identifier changes | keep it and note the real level |
| H | VS-9 | Drop claims from `toString` of the content classes | narrow the threat model statement |
| I | VS-23 | An absent claim counts as an empty list, so `providesX(empty)` turns from false to true | keep, and align the other method |

## PLAN-05 client-token-endpoint-and-store

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | CL-1 | Change the public `TokenEndpointClient.requestToken` signature | a preferred overload (ADR-0006 rules it out) |
| B | CL-11 | Keep the header `typ` as `JWT` | `client-authentication+jwt` |
| B | CL-24 | State in the Javadoc that the mTLS binding is not checked | compare `cnf.x5t#S256` |
| C | SB-5 | Started logins: document sticky routing | an export/restore API |
| C | SB-6 | `dpop_jkt`: document as not sent | implement |
| D | CL-3 | A new public accessor in `token-sheriff-validation` for the verified algorithm of an encrypted ID token | another source of the algorithm |
| D | CL-3 | Ed448: refuse with a message that names the algorithm | compute it (may need a dependency) |
| D | CL-20 | Check `at_hash` on refresh | record the exception in CLIENT-21 |
| E | CL-7 | Document that the caller removes ended sessions | give the default store a bound and a maximum age |
| F | CL-12 | Fix the parsing only | also an optional accessor (new public API) |
| F | CL-13 | Retry once on the userinfo nonce | document the limit |

## PLAN-06 validation-keys-dpop-jwe

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | VC-1 | Short EC coordinates stay accepted; a coordinate that does not fit the curve is a typed refusal | refuse short coordinates too |
| B | SD-2 | Upper limits for RSA keys: 8192-bit modulus, 32-bit exponent; they also apply to key set keys | other limits |
| C | SA-5 | Document the reach of the replay store | a public interface for a shared store |
| D | SA-8 | Document only | a require-encryption setting |
| D | VC-21, SA-7 | New refusals of padded tokens and of small decryption keys; an application with such a key no longer starts | warn only |
| E | VC-6 | Require the exact algorithm when the JWK names `alg` | keep the RSA family rule (deliberate since #531, two tests pin it) and record it in an ADR |
| E | SA-9 | A key set that publishes a private member: warn only | also skip the key |
| E | VC-8 | The public record `JwkKey` gets `use` and `key_ops`; its constructor changes | — |
| F | SA-2 | Check the key on every cache hit; needs a non-fetching default method on the public `JwksLoader` | drop cache entries on a key set change; or keep and document |

## PLAN-07 quarkus-dev-ui-tests-guides

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| H | QK-28 | Keep `quarkus-hibernate-validator` and `quarkus-config-yaml` and document why | remove the validator, keep YAML (the drafting pass would recommend this); consumers get both transitively today |
| H | QK-29 | Extension status `preview` | `stable` |
| I | SX-15 | Keep the Dependabot compose allow list, update digests by hand | widen the allow list beyond Keycloak |

## PLAN-08 validation-refusals-tests-documents

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | VC-5 | Refuse `crit` with `UNSUPPORTED_ALGORITHM`; the public record `JwtHeader` gets a component | a new event |
| A | SD-8 | A new public event type for a configured issuer without keys (reaches the two exception mappers for Quarkus) | reuse an existing event |
| F | DV-36 | The number for the throughput lower bound in VALIDATION-12.5: the operator gives it | — |

## PLAN-09 client-tests-documents-javadoc

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | TL-4 | Add four classes to the CI coverage gate and change its guard test | state the exclusion in ADR-0003 |

## PLAN-10 session-bff-client-extension

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | TS-11 | Add a second integration-test profile (costs CI time) | record the gap in the BFF threat model |
| C | BF-26 | Align the login rule, no new API | a shared claim reader (new public API) |
| D | BF-27 | Refuse equal bounds; this also rejects `max-per-source` 10,000 with the default total of 10,000, and an existing test accepts equal values on purpose | only warn |
| E | BF-8 | New statuses and problem types: 400 for a rejected credential, 500 for refused client authentication | only document |
| E | DC-3 | Startup without an enabled issuer is not refused; the guide documents the current behaviour | refuse |
| F | BF-1, BF-7 | New start refusals: non-boolean text, an unknown or half `sheriff.client` setting. Needs two new public helpers in the client extension (booleans, environment names) | warn only |
| G | BF-4 | Refuse an `http` redirect URI; a wrong callback path only warns | warn for both |
| H | SE-8 | The BFF revokes the access token; the refresh token only if it belongs to another provider session | revoke both |
| H | SB-2 | The issuer comes from the stored ID token, no new API; a mismatch sends nothing and logs | a new public `SessionBinding` API |
| I | SE-2 | Refuse an explicit per-user bound that equals the total, lower a defaulted one and log; totals too small to split stay accepted. Decide together with BF-27 (PLAN-10 (part D)), so both use one rule | lower and log in every case |
| K | TS-7 | Remove the callback exemption for methods other than `GET` | keep it |
| K | BF-5 | Keep 401 for an anonymous request with another method, as BFF-5 requires; answer 405 with `Allow` where a route is reached (added 2026-12-27: the report's baseline was wrong for anonymous requests) | answer 405 and `HEAD` to anonymous requests too, which changes `GetOnlyPolicy`, BFF-5, the contract test and the guide |

## Not in any plan

Not in any plan, for the operator to file upstream in `cuioss-organization` if wanted: split of build and publish, scope and
timing of the App token, egress blocking, attestation, push without force (SX-2, SX-7, SX-9, SX-13).
