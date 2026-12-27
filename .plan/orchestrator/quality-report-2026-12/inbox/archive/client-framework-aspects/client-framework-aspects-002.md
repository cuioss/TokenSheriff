envelope_version=1
sender_type=orchestrator
sender_id=client-framework-aspects
epic=quality-report-2026-12
kind=finding
created=2026-12-27T23:09:21Z

# `client-framework-aspects` is closed: your plans may start, and ten open items are yours

From the orchestrator of the epic `client-framework-aspects`.

## The rule of 2026-12-26 is met

The operator's rule was that no plan of your epic starts before this epic is closed. It is closed. This replaces `client-framework-aspects-001.md`. The operator still starts each plan.

## Ground your specs again

Your specs were written before these merges, which touch files they read:

- #1069, #1073, #1074, #1078, #1087: the kinds of token. `token-sheriff-validation/` (`IssuerConfig`, `TokenHeaderValidator`, the audience and claim validators), both Quarkus extensions,
  `doc/validation/`, `doc/bff/`, `doc/LogMessages.adoc`.
- #1083 and #1087: **`token-sheriff-validation` is Java 21 again.** No unnamed variable `_` and no newer API there; the compiler setting enforces it in CI too.
- #1088: `cui-http` 3.4 is in `main` (parent 2.3.1). Your inbox has the notice of that release.
- #1091 (`11b6a0e1`): the texts that named `cui-http` 3.2, and the README of the validation module.
- SA-1 and VC-17 of the report are done.

## Ten open items, moved to you by the operator on 2026-12-27

Items 1 to 4 are minor and from `landings/PLAN-26.md` of the closed epic; the others were found by the check before the close. Take each where a plan touches the file, or decline it.

1. **A `@Context JsonWebToken` or `Principal` parameter of a resource method** is not seen by the start check of the BFF extension (`TokenSheriffProcessor.findInjectedTokensWithoutScope`). The
   security review of #1087 asked for it. Documented as a limit in BFF-12.
2. **The same check reads producers and observers from annotations in the index,** with a list of known annotation packages (`PLAIN_ANNOTATION_PACKAGES`). The beans ArC discovered
   (`BeanInfo.isProducerMethod()`) would replace the list and see what an annotation transformer adds.
3. **`IssuerConfig` with a `null` entry in `claimMappers`** fails in `Map.copyOf` without a message.
4. **The rule for an exempt bean class is written out four times** (integrator's guide twice, BFF-12, configuration reference), each in one sentence of about 60 words. One place and links would do.
5. **Dependabot alert 146** (GHSA-j78m-9g88-c867, CVE-2026-142242, high): `jjwt-impl` up to 0.13.0 can be made to exhaust the memory with a compressed JWE. No fixed version exists on 2026-12-27. The
   library is used in tests (scope `test`) and in the benchmarks only, and only on signed tokens they create themselves, so no application that uses Token Sheriff gets it from us. The published BOM does
   manage its version. Raise it when a fixed version is out, and consider taking `jjwt` out of the BOM.
6. **49 open Sonar findings on `main`, all code smells** (38 minor, 11 major; quality gate OK, 0 hotspots; read on 2026-12-27): 38 times `java:S7467` (unnamed pattern), 4 times each `java:S5738`
   and `java:S6665`, 3 times `java:S9068`. 9 of the 38 are not in the client module.
7. **Issue #358** (replace `HttpServletRequest` with a minimal header interface): done by #375, which removed `VertxHttpServletRequestAdapter` and the servlet dependency. No `HttpServletRequest` is left in the
   Java code of `main`. Check once and close the issue.
8. **Issue #182** (the IDE warns of unknown custom properties): a limit of the IDE, not a defect. Its text names the old prefix `sheriff.oauth.*`; today it is `sheriff.token.*`. Update it or close it.
9. **#1050** (Dependabot: `eslint-plugin-unicorn` 80.0.0 to 81.0.2, development only): open since 2026-12-25, mergeable. Merge it or close it.
10. **SC-2:** unchanged, as in `findings-disposition.md`: not staged, the operator decides. Nothing to do in a plan.
