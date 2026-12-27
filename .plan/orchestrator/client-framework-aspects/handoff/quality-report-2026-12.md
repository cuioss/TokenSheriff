# `client-framework-aspects` is closed: your plans may start, and five small findings are yours

> **Draft, not sent.** To: the epic `quality-report-2026-12` (its inbox). Send it when this epic is closed.

From the orchestrator of the epic `client-framework-aspects`.

## The rule of 2026-12-26 is met

The operator's rule was that no plan of your epic starts before this epic is closed. It is closed. This replaces `client-framework-aspects-001.md`. The operator still starts each plan.

## Ground your specs again

Your specs were written before these merges, which touch files they read:

- #1069, #1073, #1074, #1078, #1087: the kinds of token. `token-sheriff-validation/` (`IssuerConfig`, `TokenHeaderValidator`, the audience and claim validators), both Quarkus extensions,
  `doc/validation/`, `doc/bff/`, `doc/LogMessages.adoc`.
- #1083 and #1087: **`token-sheriff-validation` is Java 21 again.** No unnamed variable `_` and no newer API there; the compiler setting enforces it in CI too.
- #1088: `cui-http` 3.4 is in `main` (parent 2.3.1). Your inbox has the notice of that release.
- SA-1 and VC-17 of the report are done.

## Five findings without an owner

All minor; the first four are from `landings/PLAN-26.md`. Take them where a plan touches the file, or decline them.

1. **A `@Context JsonWebToken` or `Principal` parameter of a resource method** is not seen by the start check of the BFF extension (`TokenSheriffProcessor.findInjectedTokensWithoutScope`). The
   security review of #1087 asked for it. Documented as a limit in BFF-12.
2. **The same check reads producers and observers from annotations in the index,** with a list of known annotation packages (`PLAIN_ANNOTATION_PACKAGES`). The beans ArC discovered
   (`BeanInfo.isProducerMethod()`) would replace the list and see what an annotation transformer adds.
3. **`IssuerConfig` with a `null` entry in `claimMappers`** fails in `Map.copyOf` without a message.
4. **The rule for an exempt bean class is written out four times** (integrator's guide twice, BFF-12, configuration reference), each in one sentence of about 60 words. One place and links would do.
5. **Texts that name an older `cui-http`.** `token-sheriff-validation/README.adoc:45-47` says the module does not run on Java 21 until the build manages 3.4; it does since #1088 and it runs
   (skip this one if it was corrected before 0.9.11). `transport.adoc:249`, `threat-model.adoc:232`, `ClientConfiguration.java:198` and `BackChannelHttp.java:140` name 3.2. Fits PLAN-04, 05 and 09.
