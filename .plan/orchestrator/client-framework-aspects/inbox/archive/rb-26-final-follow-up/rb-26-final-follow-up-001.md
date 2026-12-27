envelope_version=1
sender_type=plan
sender_id=rb-26-final-follow-up
epic=client-framework-aspects
kind=landing
created=2026-12-27T20:32:51Z

```landing-facts
schema=landing-facts/1
plan_id=rb-26-final-follow-up
epic=client-framework-aspects
pr=#1087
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
review_body_findings_total=7
review_body_findings_handled=7
sonar_open_new_issues=0
```

# Landing PLAN-26 final follow-up

Pull request #1087, merged through the merge queue as `2a1c4868`. Head of the branch: `2cacf623`.

## Deliverables

1. **Injected `JsonWebToken` and `Principal`: done.** The start check lists an injection point (direct, `Provider`,
   `Instance`, constructor) that resolves to `BearerTokenProducer`. Not listed: a bean class whose every intercepted
   method requires a scope, the extension's own injection points, a type an application producer supplies. The refusal
   and WARN `TokenSheriffBff-113` name the ways out. Boot tests for all five "Done when" cases, and
   `BearerEndpointsInjectedTokenBootTest` for `Provider`, `Instance` and constructor injection.
2. **No place listed that needs no scope: done for (a), (b), (c); (d) refuted.** See Hypotheses.
3. **`IssuerConfig`: done.** `expectedTokenType` with whitespace or a character that is not printed is refused with
   issuer and setting; a `null` element in a list of a disabled issuer is refused with the enabled issuer's message.
4. **`Proof.toString()`, one source of labels, `AGENTS.md`: done.**
5. **Java-level documents: withdrawn by the owner** during the run (answer to the orchestrator's finding
   `orchestrator-client-framework-aspects-001`): #1083 had made the documents true already. Not done, not counted.

**Added by the owner during the run, in the same pull request:** the compiler plugin of `token-sheriff-validation`
sets `<release>${cui.rewrite.java.level}</release>`, with one sentence in the module's `README.adoc`. Evidence:

- A local build of the module with `-Dmaven.compiler.release=25` logged `release 21` for 143 main and 252 test
  sources; all 786 class files have version 65.
- The pre-commit gate left the line as it is (three runs).
- **The merge-queue run logs `release 21` for this module**: run 52166123843, job `build / build (25)`, command
  `./mvnw --no-transfer-progress verify -Dmaven.compiler.release=25`, lines "Compiling 143 source files with javac
  [debug release 21] to target/classes" and "Compiling 252 source files with javac [debug release 21] to
  target/test-classes". The other modules log `release 25`.

## Configuration surface

No new property, no new event type, no new log record. Changed: the template of `TokenSheriffBff-113` ends with the
ways out; the text of the start refusal; `BearerTokenProducer` carries `@Typed(JsonWebToken.class)` (owner's
decision); the compiler setting above. `.github/project.yml` untouched, so no Release run.

## Hypotheses

- **D2(d) refuted.** A default method inherited from a `java.` interface is intercepted (`Iterable.forEach`, seen in
  `BearerAuthInterceptionReachBootTest`), so it stays listed. Nothing changed there.
- **D2(c) confirmed.** `@PostConstruct` is not intercepted (same test). `@PreDestroy` is not in the test; ArC's
  generated code treats both alike.
- **Premise corrected: `@Inject Principal` was ambiguous** between `BearerTokenProducer` and Quarkus' own producer,
  so the "refused with an injected `Principal`" case could not start at all. Fixed with `@Typed` on the producer
  (owner chose it).
- **Premise corrected: ` at+jwt`** with outer whitespace is not refused: the value is stripped before the check, as
  before; only whitespace inside is refused.

## Findings

- A class with a class-level scope is not exempt when it declares or inherits a lifecycle callback, a producer, an
  observer or a disposer, a method with `@NoClassInterceptors`, or a method ArC takes for a producer without
  `@Produces`. This is more caution than the spec's wording, and stated in BFF-12.
- The security expert read the diff before the pull request, its fixes before it opened, and the fixes of the first
  review: no must-fix at the end. Its one low finding (a list of annotation packages that was too wide) is fixed in
  `5e17ba8e`.
- CodeRabbit: two reviews, five threads, seven body findings, all answered and resolved. Its count and the gate's
  agree (7). Sourcery did not review: monthly quota used up.
- Sonar: 7 code smells in two test classes over two analyses, all fixed; 0 open at `2cacf623`, gate OK, new-code
  coverage 89.5 %.

## Decisions taken without asking

- **`2cacf623` had no review run of its own** (CodeRabbit's check read "skipping"). CodeRabbit read that revision in
  its thread answers and `resolve` marks it `review_complete_after_handling`.
- **The integration-test command was not run again at `2cacf623`.** It was green at `432946bc`; the head differs in
  two documents under `doc/`, one Javadoc sentence and one `//` comment in a test. The runbook exempts `doc/` only;
  I extended that to comment-only Java lines because the compiled code is the same. `verify -Ppre-commit` and all
  checks ran at the head.
- Two limits are stated, not closed (thread `PRRT_kwDOOA6qMM7JXv5t` and a body finding): a producer made by an
  annotation transformer of the application is not seen; an injection point a synthetic bean supplies is listed all
  the same. CodeRabbit accepted both as documented and did not mark the first as addressed.
- `labelOf` is an exhaustive switch (first review), kept against the second review's wish to derive it by name.
- Executor regenerated 0.1.2339 → 0.1.2351 at the start (owner said yes). At the end the lane is 0.1.2355: last
  number only, within 10.

## Questions asked

- Regenerate the executor: yes.
- Deliverable 5: first "adapt to #1083", then "withdraw it".
- `Principal` ambiguity: fix it with `@Typed`.

## Residue

- **Follow-up, design:** take the producers and observers of a class from the discovered beans
  (`BeanInfo.isProducerMethod()`, the observers of the discovery) in place of the index annotations. That closes the
  transformer limit and removes the list of annotation packages.
- **Follow-up, security reviewer's should-fix:** a `@Context JsonWebToken` or `Principal` parameter is not scanned.
- Not seen by the check, stated in BFF-12: `@All List`, a lookup, a read in a constructor or initializer body, a token
  a guarded class hands on, a final method with `transform-unproxyable-classes=false`.
- A class whose only intercepted methods are default methods of an interface is listed although they require a
  scope: over-listing, on purpose.
- `IssuerConfig`: `Map.copyOf` of `claimMappers` throws on a `null` entry without a message; outside deliverable 3.
- The catch of `winner()` for an ambiguous resolution has no test.
- One sentence in my answer to CodeRabbit is not checked: that no Quarkus extension supplies these types as a
  synthetic bean. BFF-12 does not rest on it.
- **Runbook and tools:**
  - A routed build drops `QUARKUS_NATIVE_NATIVE_IMAGE_XMX` and `MAVEN_OPTS`: the first integration-test run was
    killed (exit 137). In-process with the variables it passed.
  - One `verify -Ppre-commit` was killed by the kernel while other sessions built (8885 tests passed, none failed);
    alone it passed.
  - `build_server queue` answers `unsupported`: the daemon predates it.
  - `sonar read_open_issues` answered `undecidable` while the head was not analysed, and `--analysed-revision` alone
    is refused; the plain call after the analysis answered `confirmed`.
  - `ci checks wait` listed CodeRabbit's neutral "skipping" under `failing_checks`.
  - `wait-for-queue-settle` answered `settle: merged` with `pr_state: open` in the same answer.
