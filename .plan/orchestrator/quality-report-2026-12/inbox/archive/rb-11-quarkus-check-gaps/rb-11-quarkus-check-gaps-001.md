envelope_version=1
sender_type=plan
sender_id=rb-11-quarkus-check-gaps
epic=quality-report-2026-12
kind=landing
created=2026-12-29T17:22:39Z

```landing-facts
schema=landing-facts/1
plan_id=rb-11-quarkus-check-gaps
epic=quality-report-2026-12
pr=#1098
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2351
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=1
review_body_findings_handled=1
sonar_open_new_issues=0
```

# Landing: PLAN-11 — Validation extension for Quarkus: close the gaps of the new start and build checks

Pull request #1098, merged through the merge queue on 2026-12-29 as `ca321818`. 23 files. Ids: L3-1, L3-2, L3-3 and the
four minor rows. Executor 0.1.2351, lane 0.1.2358 (skew 7, continued by the owner's rule of 2026-12-22).

## Deliverables

1. **L3-1 inherited locator: done.** `BeanClassFiles` lists the methods a bean runs from the class files of the bean
   class and of every readable superclass and interface; an overridden method only when it is called as `super`. The
   refusal names the bean and the declaring class. `BearerAuthGenericSupertypeRefusalBootTest`: a locator in an abstract
   superclass, in an interface default method and one the override calls as `super` built at `3d3ae043` and are refused
   now. An inherited method returning a container instance builds and answers 401.
2. **L3-2 generic supertypes: done.** `BeanMethodSignatures` is the one rule for `businessMethods`, `runMethod` and
   `isIntercepted`. `BearerAuthGenericSupertypeBootTest`: the four shapes failed augmentation at `3d3ae043` (6 problems)
   and build now with 401 at the override; fewer scopes or roles stay refused; a generic method inherited without an
   override is enforced.
3. **Two minor rows: half.** `toString()` with `@GET` on an interface is a business method (unit test, and booted:
   builds, 401). **The private-superclass-method row is not met as written: its premise is false.** A booted application
   shows that ArC 4.0.2.1 does not intercept an interface default method when a superclass declares a private method of
   that signature, so the refusal at `3d3ae043` was right. `runMethod` no longer takes the private method (unit test
   failed at base), the build keeps refusing, with a message that names the private method and says to rename it.
4. **L3-3 `.env`: done.** Names of every `EnvConfigSource` count as variables. `EnvFileStartupTest` failed at base and
   starts now; an unknown name in the env file is refused. A variable of an active profile was refused at base too and
   is accepted now; one of an inactive profile vouches for nothing (tests). VALIDATION-11.4 and the configuration
   document name the `.env` file.
5. **Port 0: done.** No port or 1 to 65535.

Builds at `55bb897d`: `verify -Ppre-commit` green without a rewrite, integration-test command green (227 tests), Sonar 0
open with the quality gate OK (coverage of new code 93.3 %).

## Behaviour a consumer can notice (for API Sheriff, Audit Notary, NiFi extensions)

- A bean overriding a generic method (`create(User)` for `create(T)`) now builds.
- A bean that inherits a locator creating an annotated class with `new` now fails the build.
- A `@BearerAuth` method only its package sees, inherited by a bean of another package that declares a method of that
  name and parameters, now fails the build.
- A secured default method beside a private superclass method of that signature: refused as before, new message text.
- An `Object` method that an interface makes a resource method is checked.
- Keys from a `.env` file or a variable of an active profile are accepted at start; port 0 and above 65535 are refused.
- The refusal text for a creating method changed (it names the declaring class).

## Hypotheses

- H1 (ArC intercepts the override and leaves out the generic declaration for its bridge): **confirmed by a booted
  application**, not by reading.
- H2 (a profile variable is refused like a `.env` name): **confirmed by a test at base.**
- Premise of deliverable 3a: **refuted by a booted application** (above).

## Findings

- Self-review (code reviewer and security expert, before the first full build) found, among others: all synthetic
  methods were skipped instead of bridges only; overloads that a type argument gives equal parameter types were merged;
  an overriding life-cycle callback escaped the fewer-requirements check; the profile prefix was stripped for any
  profile. All fixed with a failing test first; the security agent re-read the fixes twice.
- CodeRabbit found three real defects of the new rule around methods only their package sees (one in the review body,
  marked unverified; each reproduced by a test before the fix). The second of them (no bridge, same name and parameters)
  is older than this plan: `main` joined such methods by signature too.
- CodeRabbit's finding to take the index declarations for override detection of a class without a class file was
  declined: the index cannot show whether the override calls `super`; the reviewer withdrew it.
- javac refuses two methods that get the same signature in one supertype, so no refusal rule was needed for that.

## Decisions taken without asking

- The `resolve` commit trailer was not used; the session's attribution lines were.
- Deliverable 3a kept as a refusal (false premise), per the spec's rule that a defect that does not reproduce is dropped
  and named.
- The integration-test command ran with `--execution-mode in_process`, against the runbook's routing rule: a routed
  build does not get the caller's environment, so the memory limits never applied (below).
- Two new classes of the deployment module are `public`, for the reason `BearerAuthEnforcement` is. No new setting, no
  new dependency.
- One rerun of `build / sonar-build` at `55bb897d` after a failure outside the change (below).
- Commits no reviewer saw: none. CodeRabbit reviewed `9de7992b..55bb897d`, the head, without a finding.

## Questions asked

None. The inbox was empty at every read.

## Residue

- Runs of the merge commit `ca321818` on `main`: all four green (Maven Build, Integration Tests, End-to-End Tests, Scorecard).
- **Runbook: the memory limits of the integration-test command do not reach a routed build.** The build server does not
  pass the caller's environment: two routed runs were killed in `native-image` (exit 137, "max heap size: 80% of RAM"),
  and `-Dquarkus.native.native-image-xmx` does not reach the nested Maven either. Only an in-process run applied them.
  An in-process `--no-parallel` run gives up after 30 minutes of waiting (`run_alone_wait_expired`), which happened once.
- An unmeasured command gets the 300 s bound also with `--no-parallel`: one integration run ended as `timeout`.
- A `verify -Ppre-commit` beside two other builds was killed by the kernel (swap full); it passed as a run-alone build.
- Unstable test outside the change: `SessionRecordTest.shouldDifferInEveryComponent` (`token-sheriff-session`) builds
  the differing value from the same random generator as the original, so the two can coincide.
- The gate rewrote `throws IOException` to `throws Exception` in new tests, and Sonar then reported `java:S1130` on one.
- Not done, for a follow-up: the refusal text "neither final nor private" is wrong advice for a package-visible method
  inherited across packages (make it public or protected); packages of the same name in two class loaders are treated
  as one (as on `main`); a hardening the security agent suggested and could not reach (require the annotation on the
  method that runs when it differs from the annotated one); `README` and requirements do not name the split-package
  limit. Older limits stay: a constructor reference, an instance inside another object, `https://host:` with an empty
  port.
- Worth an issue at ArC: a default method is not intercepted beside a private superclass method of its signature.
- The `.env` start test reads the file through a test `ConfigSourceProvider` from a temporary directory, not through
  Quarkus' `.env` of the working directory.
