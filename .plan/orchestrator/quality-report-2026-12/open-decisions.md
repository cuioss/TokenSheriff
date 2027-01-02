# Open decisions of the operator

epic: quality-report-2026-12

> Hand-written record. Each row is a choice a finding leaves open and that changes what a consumer can notice: a new refusal,
> a changed default, a changed public signature, a new setting or dependency. Each spec is written to the **default** named
> here. Where the spec says "Ask the operator", the run asks before it builds; where it does not, the run takes the default.
> To choose differently, say so before the plan is launched, and the orchestrator changes the spec. An answered row moves to
> `epic.md` § Decisions.

## Shipped plans

Nothing is open for PLAN-01, 02, 04, 05, 06, 07, 09, 11, 12 and 15. Their tables are in `history.md` § "Choices of the plans that have shipped,
moved on 2027-01-02"; what was chosen is in `landings/`.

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

## PLAN-08 validation-refusals-tests-documents

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | VC-5 | Refuse `crit` with `UNSUPPORTED_ALGORITHM`; the public record `JwtHeader` gets a component | a new event |
| A | SD-8 | A new public event type for a configured issuer without keys (reaches the two exception mappers for Quarkus) | reuse an existing event |
| F | DV-36 | The number for the throughput lower bound in VALIDATION-12.5: the operator gives it | — |

## PLAN-10 session-bff-client-extension

| Part | Finding | Default in the spec | Alternative |
|------|---------|---------------------|-------------|
| A | TS-11 | Add a second integration-test profile (costs CI time) | record the gap in the BFF threat model |
| C | BF-26 | Align the login rule, no new API | a shared claim reader (new public API) |
| E | BF-8 | New statuses and problem types: 400 for a rejected credential, 500 for refused client authentication | only document |
| E | DC-3 | Startup without an enabled issuer is not refused; the guide documents the current behaviour | refuse |
| F | BF-1, BF-7 | New start refusals: non-boolean text, an unknown or half `sheriff.client` setting. Needs two new public helpers in the client extension (booleans, environment names) | warn only |
| G | BF-4 | Refuse an `http` redirect URI; a wrong callback path only warns | warn for both |
| H | SE-8 | The BFF revokes the access token; the refresh token only if it belongs to another provider session | revoke both |
| H | SB-2 | The issuer comes from the stored ID token, no new API; a mismatch sends nothing and logs | a new public `SessionBinding` API |
| K | TS-7 | Remove the callback exemption for methods other than `GET` | keep it |
| L | SC-4 | A live session plus a bearer token on BFF paths: refuse (moved from PLAN-02) | only document |
| L | SC-5 | `Principal` in a BFF application follows `SecurityIdentity` (moved from PLAN-02) | name the bearer token |

## Not in any plan

Not in any plan, for the operator to file upstream in `cuioss-organization` if wanted: split of build and publish, scope and
timing of the App token, egress blocking, attestation, push without force (SX-2, SX-7, SX-9, SX-13).

An issue at Quarkus (ArC) if wanted: a default method of an interface is not intercepted when a superclass of the bean declares
a private method of the same signature (found by PLAN-11 with ArC 4.0.2.1; `@BearerAuth` refuses such a bean at build time).
