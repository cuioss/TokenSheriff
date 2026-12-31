# PLAN-06: Validation: key acceptance, DPoP proofs and JWE decryption

epic: quality-report-2026-12
workstream: WS-01

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
>
> **Scope.** This plan has 21 deliverables in 6 parts, one part per topic. Each part names the findings of the quality
> report of December 2026 that it closes and those it leaves out.
> The finding texts are in
> `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/source-report/` (path from the main
> checkout; report file and id per deliverable). They describe `ea244474` and their line numbers are stale.
>
> **Size.** One pull request of at most 100 changed files, the review limit of CodeRabbit; see Standing Constraints
> for what to do at the limit.
>
> **Grounding.** Every OBSERVED claim below was read at `04ecda64` (2026-12-25). `main` has moved since. Check each
> claim at the start; if one is gone, say so.

## Objective

`token-sheriff-validation` accepts keys and algorithms it should refuse, checks DPoP proofs and their replay
incompletely, and decrypts JWE without the bounds its documents state. This plan closes the findings of JWK acceptance
and key usage, DPoP proof validation and the replay store, JWE decryption, and the token cache after a key is withdrawn.

The parts, in the order of the deliverables. In the text of a part, "this part" means that part.

- **Part A, deliverables 1 to 3: Refuse the keys the library cannot verify with (VC-1).** A key is usable or refused
  with a typed error; today unusable keys are installed and one loading path skips the limits. Scope: VC-1, VC-7, VC-9,
  TA-7 and TA-8 of the quality report of December 2026: what a key must be to be installed. What a key may be used for
  (VC-6, VC-8, SA-9) is in `part E of this plan`, the size limits of an RSA key (SD-2) in `part B of this plan`, the
  size of a decryption key (SA-7) in `part D of this plan`.
- **Part B, deliverables 4 to 7: DPoP proofs are read and refused cleanly and cheaply (VC-3, VC-4, TA-1).** Bad proofs
  end in a `TokenValidationException` at bounded cost, and the tests fail when a check is removed. Scope: VC-3, VC-4,
  VC-11, VC-12, VC-22, SD-2, SD-5, TA-1, TA-5 and TA-6 of the quality report of December 2026. The replay store (VC-10,
  VC-13, SA-5) is in `part C of this plan`; `crit` in a proof (VC-5) and the missing log records (SD-8) are in `PLAN-08
  (part A)`.
- **Part C, deliverables 8 to 10: The DPoP replay store remembers a proof as long as it is accepted.** A proof that was
  accepted is not accepted again while it is still valid, its `jti` costs a bounded amount of memory, and the documents
  say how far this protection reaches. Scope: VC-10, VC-13 and SA-5 of the quality report of December 2026. Reading and
  refusing a proof is in `part B of this plan`. The test whose name claims eviction of live entries (VC-19) is in
  `PLAN-08 (part D)`.
- **Part D, deliverables 11 to 15: Encrypted tokens: fixed settings, strong keys, one spelling, a tested size limit
  (TA-3).** The decryption settings cannot change after they are built, a weak decryption key is refused at start, a
  token has one accepted spelling, and the decompression limit has a test that reaches it. The documents say what
  encryption does not give and what the application has to do itself. Scope: VC-16, VC-21, SA-7, SA-8, TA-3 and DV-11 of
  the quality report of December 2026. An over-long coordinate in `epk` (VC-1) is in `part A of this plan`, `crit` in a
  JWE header (VC-5) in `PLAN-08 (part A)`.
- **Part E, deliverables 16 to 18: A key is used only for what its key set says it is for.** A key published for
  encryption does not verify signatures, a key that names its algorithm is held to it or the documents say otherwise,
  and a key set that publishes a private key is reported. Scope: VC-6, VC-8 and SA-9 of the quality report of December
  2026. Which keys are installed at all (VC-1, VC-7, VC-9) is in `part A of this plan`, private members in a DPoP proof
  key (VC-12) in `part B of this plan`.
- **Part F, deliverables 19 to 21: A cached token does not outlive its signing key (SA-2).** After an identity provider
  withdraws a signing key, tokens of that key are refused also when they are in the access token cache. Today a cache
  hit never looks at the key, so a leaked key stays usable until the entry ends. Scope: SA-2, VC-20 and TA-11 of the
  quality report of December 2026. The Javadoc errors of the pipeline and the cache configuration (VC-23) are in
  `PLAN-08 (part F)`, the real-time waits (TA-19) in `PLAN-08 (part G)`.

## Deliverables

1. **An EC coordinate that does not fit the curve is a typed refusal** (VC-1, `code-review-validation.adoc`, major).
   `JwkKeyHandler.parseEcKey` hands `x` and `y` to the JDK key factory with no length or range check. A coordinate that is too
   long raises a `RuntimeException`. The callers `DpopProofValidator.parsePublicKey`, `JweDecryptor.parseEcPublicKeyFromJwk` and
   `KeyProcessor.processEcKey` do not catch it; one such key in a key set makes the `TokenValidator` constructor throw. Refuse a
   coordinate longer than the field or not smaller than the field prime with `InvalidKeySpecException`, and translate a
   `RuntimeException` of the factory at this one place. A shorter coordinate stays accepted: some issuers drop leading zeros.
   Done-when: one test per caller (key set, DPoP proof `jwk`, JWE `epk`) gives an over-long coordinate and gets that caller's
   typed refusal (each fails at `04ecda64`); a short coordinate still parses.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
2. **A key that can never verify a token is not installed** (VC-9, `code-review-validation.adoc`; TA-8,
   `test-review-validation.adoc`). `KeyProcessor` takes `alg` for RSA and OKP keys without looking at `kty`. The default
   `JwkAlgorithmPreferences` list holds encryption algorithms. `parseOkpKey` checks no length. A key set EC point is never checked
   to lie on the curve; the only such check is private in `JweDecryptor`. Skip, with a log record naming the `kid`: an `alg` that
   does not fit `kty` or is no signature algorithm, an OKP `x` that is not 32 bytes (Ed25519) or 57 bytes (Ed448), an EC point off
   the curve. Move the curve check into `parseEcKey` so that all three callers share it. No usable key means no `OK`.
   The EC parse test pins an off-curve point: use the key of RFC 7517 appendix A.1.
   Done-when: a test per kind shows the key is not installed and a set of only such keys does not report `OK` (each fails at
   `04ecda64`); the RFC 7517 A.1 key parses.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-dev-java:junit-core
   - Persona: security-expert
3. **Both loading paths apply the same key set limits** (VC-7, `code-review-validation.adoc`; TA-7,
   `test-review-validation.adoc`). `JWKSKeyLoader.parseAndProcessKeys(Jwks)` bypasses `JwksParser.parseJwks`, so a loaded object
   skips the empty check, the limit of 50 keys and the null-element check: a `null` element or `"keys": null` raises a
   `NullPointerException`. HTTP loading uses this path. Share the checks. The test "Should reject JWKS with excessive properties"
   is refused only because its key has no `n` and `e`: turn it round, a complete key with unknown members loads.
   Done-when: 51 keys, a `null` element and `"keys": null` given as a `Jwks` object end like the text path (fails at `04ecda64`),
   and the unknown-member key loads.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
   - Persona: implementer
4. **A malformed proof is a typed refusal** (`code-review-validation.adoc`: VC-3 and VC-4, major;
   `test-review-validation.adoc`: TA-1, major). `verifyDpopSignature` catches `InvalidKeyException` and `SignatureException`
   only, so a signature part that is not Base64url raises an `IllegalArgumentException`. `decodeDpopProofJwt` parses with no
   structural scan, so a deeply nested proof ends in a `StackOverflowError`. Apply the depth and array limits that
   `NonValidatingJwtParser.enforceStructuralBounds` applies to tokens, from one shared place, and add the proof path to the CVE
   register row for CVE-2025-53864. `shouldRejectInvalidSignature` and `shouldRejectWrongTypHeader` send no URL and method, so
   they stay green without their check: add both, assert the message and add the accepted twin.
   Done-when: a proof with `*` in its signature part and a proof nested beyond the configured depth are refused with a
   `TokenValidationException` (both fail at `04ecda64`), and removing the signature or the `typ` check turns a test red.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: security-expert
5. **The key and the URL of a proof** (`code-review-validation.adoc`: VC-12, VC-11; `security-review.adoc`: SD-5;
   `test-review-validation.adoc`: TA-5). A proof whose `jwk` holds private material is accepted: refuse `d`, `p`, `q`, `dp`,
   `dq`, `qi`, `oth` and `k`, naming the member and never the value. The `htu` comparison uses the decoded path, so `%2F` equals
   `/`: compare the raw path, with escapes in upper case and unreserved characters decoded, and treat an empty path as `/`. On a
   mismatch the log record and the exception carry the raw `htu` and request URL with query string: use the normalised values.
   Add the missing case `htm` present and `htu` absent.
   Done-when: `d` in the `jwk` is refused, `/a%2Fb` does not match `/a/b` in either direction and a query string is absent from
   record and message (each fails at `04ecda64`); removing the `htu` presence check turns a test red.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
6. **Cheap checks first, and no oversized key** (SD-2, `security-review.adoc`; TA-6, `test-review-validation.adoc`). The sender
   picks the proof key, and the signature is verified before the thumbprint is compared with `cnf.jkt`. Compare the thumbprint,
   `iat`, `htm` and `htu` before the signature; the `jti` replay check stays last. Give `JwkKeyHandler.parseRsaKey` an upper
   limit for modulus and exponent; it also applies to key set keys. Proposed: 8192 bits and 32 bits, the operator confirms. The
   reported event may change. The time window is tested far from its edges: give the validator a package-private `Clock`.
   Done-when: a proof with a foreign key and a broken signature reports `DPOP_THUMBPRINT_MISMATCH` and a value one bit above a
   limit is refused (both fail at `04ecda64`); tests with the injected clock cover the last accepted and first refused second on
   both sides, once with a non-default skew.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
7. **A binding the library cannot check is not dropped silently** (VC-22, `code-review-validation.adoc`). `extractCnfJkt` reads a
   string `jkt` only: a `jkt` of another type, or a `cnf` that holds only `x5t#S256`, passes as a bearer token. Refuse a
   `cnf.jkt` that is present and not a string. For any other confirmation method write a WARN, and say in the documents that
   certificate binding is not enforced and that `cnf` is not read without DPoP configured.
   Done-when: `cnf.jkt: 5` is refused and `cnf.x5t#S256` writes the WARN (both fail at `04ecda64`); the documents state the limit.
   - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging, pm-documents:ref-asciidoc
   - Persona: security-expert
8. **Retention covers the clock skew** (VC-10, `code-review-validation.adoc`). `TokenValidator.createDpopReplayProtection` keeps
   a `jti` for the largest configured TTL, which `DpopConfig` raises to proof age plus 60 seconds, the default skew. The
   validator accepts a proof within the skew of its issuer, so with a larger skew it can be forgotten while still accepted. Keep
   it for proof age plus the skew of the issuer plus one second, and drop the Javadoc caveats. Update the statements of the
   60 second floor in the Quarkus configuration documents.
   Done-when: a test with skew 120 and proof age 60 shows a retention above 180 seconds (fails at `04ecda64`).
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
   - Persona: security-expert
9. **The stored `jti` is a digest, and a blank one is refused** (VC-13, `code-review-validation.adoc`). The store keeps the raw
   `jti` at any length and a blank one passes the presence check. Store its SHA-256 digest with `Sha256Util`, as the logout
   replay guard does, and refuse a blank `jti` as a missing claim.
   Done-when: a blank `jti` is refused and a test shows that the store holds no raw value (both fail at `04ecda64`); a replay of
   a long `jti` is still detected.
   - Skills: pm-dev-java:java-security, pm-dev-java:junit-core
   - Persona: security-expert
10. **The reach of the store is written down** (SA-5, `security-review.adoc`). The store is per `TokenValidator` in memory, so
    another node, or the same node after a restart, accepts the proof again, and no document says so. Write that in VALIDATION-8.7,
    in threat DP1 and next to the setting. A shared store interface would be new public API: it is not part of this part unless the
    operator asks for it.
    Done-when: the three places name both cases.
    - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc
    - Persona: documenter
11. **Settings called immutable are immutable** (VC-16, `code-review-validation.adoc`). `JweDecryptionConfig` wraps the
    builder's `HashMap` in an unmodifiable view, so a later builder call changes the built object, and `equals` looks at the
    key ids only. `JwkAlgorithmPreferences` and `JweAlgorithmPreferences` wrap the caller's lists the same way, and the JWE
    constructor takes `RSA1_5` although it is refused at use. Copy with `Map.copyOf` and `List.copyOf`, refuse rejected
    algorithms in the constructor, and either compare all settings but the key material in `equals` or remove `equals`.
    Done-when: a test changes the caller's list or reuses the builder and finds the built object unchanged, and
    `JweAlgorithmPreferences` refuses `RSA1_5` at construction (both fail at `04ecda64`).
    - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:junit-core
    - Persona: implementer
12. **A weak decryption key is refused** (SA-7, `security-review.adoc`). The `JweDecryptionConfig` builder takes a key of any
    size. Refuse an RSA private key below `JwkKeyHandler.MIN_RSA_KEY_SIZE_BITS` and an EC key on a curve other than P-256,
    P-384 or P-521 when the configuration is built. An application with such a key no longer starts: name that. The Quarkus
    resolver must pass the message on.
    Done-when: a 1024 bit RSA key fails `build()` with a message naming the key id and the minimum (fails at `04ecda64`); a
    2048 bit key builds.
    - Skills: pm-dev-java:java-security, pm-dev-java:java-quarkus, pm-dev-java:junit-core
    - Persona: security-expert
13. **One token, one spelling** (VC-21, `code-review-validation.adoc`). The JDK Base64url decoder takes padding, so `==`
    appended to a part leaves a token valid. AES-GCM accepts a short tag part when the missing bytes are moved to the
    ciphertext. Refuse a GCM tag that is not 16 bytes (RFC 7518 section 5.3) and refuse `=` in every part of a JWS and a JWE.
    A second ECDSA signature stays possible: tell authors of a `TokenValidationRule` to identify a token by `jti` or claims,
    not by its text. Unused trailing bits stay a known limit and are written down.
    Done-when: a padded JWS, a padded JWE and a 12 byte tag part are refused with a `TokenValidationException` (each fails at
    `04ecda64`), and the rule Javadoc carries the advice.
    - Skills: pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java:junit-core
    - Persona: security-expert
14. **The decompression limit is tested** (TA-3, `test-review-validation.adoc`, major). `shouldRejectJweDecompressionBomb`
    builds its validator without `compressionEnabled(true)`, so the token is refused because compression is off. Keep that case
    under a true name. Add: a payload of exactly 256 KB passes, one byte more fails with "Decompressed JWE payload exceeds
    maximum size limit", a zlib wrapped stream and a cut-off stream are refused.
    Done-when: raising `MAX_DECOMPRESSED_SIZE` by one byte turns a test red, and each new negative case asserts the message.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester
15. **The decryption specification says what exists** (DV-11, `documentation-review.adoc`; SA-8, `security-review.adoc`).
    `token-decryption.adoc` and its diagram show the runtime publishing an encryption key endpoint and rotating keys. Neither
    exists: the application publishes the key itself and a new key needs a restart. The document is also silent that a plain
    signed token is still accepted when decryption is configured, and that anybody with the public key can wrap a signed token
    again. Correct text and diagram and add both statements. A setting that requires encryption is not part of this part unless
    the operator asks for it.
    Done-when: the specification and the diagram show no endpoint and no rotation manager inside the library, and both
    statements are there.
    - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
    - Persona: documenter
16. **`use` and `key_ops` are honoured** (VC-8, `code-review-validation.adoc`). The record `JwkKey` has neither member and nothing
    reads them, so a key published for encryption verifies signatures when its `alg` fits. Read both. Skip a key whose `use` is
    present and not `sig`, or whose `key_ops` is present and lacks `verify`; log the skip. Two more components change the
    canonical constructor of a public record (`DpopProofValidator` calls it): name that.
    Done-when: a key set test with `use: enc` and one with `key_ops: ["encrypt"]` find the key absent (fails at `04ecda64`); a key
    with neither member and a key with `use: sig` load.
    - Skills: pm-dev-java:java-security, pm-dev-java:java-null-safety, pm-dev-java:junit-core
    - Persona: implementer
17. **The algorithm of the key and of the token** (VC-6, `code-review-validation.adoc`). `TokenSignatureValidator` accepts every
    RSA algorithm for every RSA key. VALIDATION-1.3 and the `KeyInfo` Javadoc ask for a match. The lax rule is a deliberate
    choice (PR #531) and two tests pin it. The operator decides before the outline. Proposed: require the exact algorithm when the
    JWK names `alg`, and keep the family rule only where `alg` was defaulted to `RS256`, which `KeyInfo` then has to record.
    Other choice: keep the rule, record it in an ADR (the next free number) and correct VALIDATION-1.3 and the Javadoc.
    Done-when: either (a) at `04ecda64` a key with `alg: RS256` verifies an `RS384` token, and after the change it refuses it
    with `UNSUPPORTED_ALGORITHM`, and a second test shows a key without `alg` verifying `RS384` and `PS256`; or (b) ADR,
    requirement and Javadoc state what the code does.
    - Skills: pm-dev-java:java-security, pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: security-expert
18. **A published private key member is reported** (SA-9, `security-review.adoc`). The record drops `d` and the other private
    members while reading, so the reader has to notice them. Use the same list of member names as the DPoP proof check. Write one
    WARN record with the `kid` and never the value. Skipping the key as well would refuse every token signed with it: that is the
    operator's choice, default is warn only.
    Done-when: a key set holding `d` writes one WARN record that names the `kid` and not the value (fails at `04ecda64`), and
    `doc/LogMessages.adoc` lists it.
    - Skills: pm-dev-java:java-security, pm-dev-java-cui:cui-logging
    - Persona: security-expert
19. **A cache hit needs the signing key** (SA-2, `security-review.adoc`, major). A hit checks expiry, age, issuer status, DPoP
    and custom rules, not the key. VALIDATION-4.5 promises immediate invalidation with a grace period of zero; the architecture
    document and the cache Javadoc describe the opposite. The operator decides before the outline. Proposed: keep `kid` and key
    with the entry and ask the loader on every hit whether the same key is still active or in its grace period; if not, drop the
    entry and validate in full. The lookup must never start the unknown-`kid` fetch of VALIDATION-4.6, so `JwksLoader` needs a
    lookup that cannot fetch (a default method, new public API). Second way: drop the entries of an issuer when a key set is
    installed or a retired set ends, with a generation number against a validation still running. Third way: keep the behaviour
    and say so in VALIDATION-4.5, the threat model and next to the two settings.
    Done-when: with grace zero, a token cached before the key was replaced is refused with `KEY_NOT_FOUND` after the new set is
    installed (fails at `04ecda64`); a hit for a removed key causes no fetch; under an unchanged key set a second call is still a
    cache hit (holds at `04ecda64`); VALIDATION-4.5 and the threat model describe the result.
    - Skills: pm-dev-java:java-security, pm-dev-java:java-core, pm-dev-java:junit-core, pm-documents:ref-asciidoc
    - Persona: security-expert
20. **A very large `exp` does not escape as a `DateTimeException`** (VC-20, `code-review-validation.adoc`).
    `ValidationContext.isExpired` adds the clock skew to the expiry time, which overflows near the largest date. Subtract the
    skew from the current time instead.
    Done-when: a token with `exp` at the largest date the mapper accepts is judged not expired and throws nothing (fails at
    `04ecda64`); the edge tests of expiry with skew still pass.
    - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
    - Persona: implementer
21. **The shutdown test looks at the executor** (TA-11, `test-review-validation.adoc`).
    `shutdownStopsInternallyCreatedExecutor` only asserts that nothing is thrown, although the package-private
    `AccessTokenCache.evictionExecutor()` exists and has no caller. Assert `isShutdown()`.
    Done-when: removing the line that stops the executor turns this test red.
    - Skills: pm-dev-java:junit-core
    - Persona: module-tester

Done-when for part A (deliverables 1 to 3): the build of `token-sheriff-validation` and of the modules that depend on it
is green, the integration tests run where the change can reach them, the Sonar answer is read at the head, every review
comment is answered and resolved, and each finding id is named in the pull request.

Done-when for part B (deliverables 4 to 7): the build of `token-sheriff-validation` and of the modules that depend on it
is green, the DPoP integration tests run, the Sonar answer is read at the head, every review comment is answered and
resolved, and each finding id is named in the pull request.

Done-when for part C (deliverables 8 to 10): the build of `token-sheriff-validation` and of the modules that depend on
it is green, the DPoP integration tests run, the Sonar answer is read at the head, every review comment is answered and
resolved, and each finding id is named in the pull request.

Done-when for part D (deliverables 11 to 15): the build of `token-sheriff-validation` and of the modules that depend on
it is green, the integration tests run where the change can reach them, the Sonar answer is read at the head, every
review comment is answered and resolved, and each finding id is named in the pull request.

Done-when for part E (deliverables 16 to 18): the build of `token-sheriff-validation` and of the modules that depend on
it is green, the integration tests run where the change can reach them, the Sonar answer is read at the head, every
review comment is answered and resolved, and each finding id is named in the pull request.

Done-when for part F (deliverables 19 to 21): the build of `token-sheriff-validation` and of the modules that depend on
it is green, the integration tests run, the Sonar answer is read at the head, every review comment is answered and
resolved, and each finding id is named in the pull request.

Done-when for the plan: every part above meets its Done-when or is named as left out; the build of the changed modules
and of the modules that depend on them passes; the pull request changes at most 100 files; the Sonar read at the head
shows no open new-code finding (a failed read is `unknown`, never `0`); every review comment is answered and resolved;
the pull request names every finding id.

## Standing Constraints

- Name every finding id this plan closes in the pull request and in the inbox message.
- Behaviour a consumer can notice (a new refusal, a changed default, a changed public signature, a new log record) is
  named in the pull request and in the inbox message, so the orchestrator can write the hand-off notes for API Sheriff,
  Audit Notary and the NiFi extensions.
- No new dependency, no new public API and no new setting unless a deliverable cannot be met without it; then name it in
  the pull request, give it a requirement id, and ask the operator first for a dependency.
- Pre-1.0: no deprecation; change or remove.
- Build and test with Maven through the build skill of the project. A native build, if one is run, keeps its memory
  limits: `native-image` capped at 4g and Maven at 1g.
- Failsafe ignores `-DskipTests`: pass `-DskipITs` when integration tests must be skipped. One integration stack per
  machine.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION, recorded as
  `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit is a blocker.
- A security-expert review of the changed lines runs before the merge.
- A finding of this plan that turns out fixed or wrong at the start is dropped and named in the inbox message.
- Size: the pull request changes at most 100 files, the review limit of CodeRabbit. Count the changed files against
  `main` before each push. When the next deliverable would pass the limit, stop at a deliverable boundary, land what is
  complete, and name every deliverable left out in the pull request and in the inbox message; the orchestrator stages
  them as a follow-up plan. Do not cut a deliverable short to save files.
- Work the parts in the order of the deliverables and commit per part, so that a part left out for the size limit takes
  no other part with it.

## Re-Grounding Notes

The claims of this spec were read again at `a0e00357` (2026-12-27), after the 22 commits that landed since it was
written at `04ecda64`. The verdict under each claim says what was found. The notes below correct the deliverables;
where a note and a deliverable differ, the note counts.

- No claim was refuted and no deliverable is done on `main`. Of the commits since `04ecda64`, #1083 changed
  `JweDecryptor` (`inflater.end`, a named `ignored` variable) and #1069, #1073 and #1078 added a logout check to
  `AccessTokenValidationPipeline`; the DPoP, JWKS, cache and JWE configuration classes are unchanged.
- Rule that changed: `token-sheriff-validation` is compiled for Java 21 again (#1083, #1087). No unnamed variable `_`
  and no API newer than Java 21 in its main or test code; the compiler setting enforces it.
- Deliverable 1: `AGENTS.md` forbids catching `RuntimeException` except in its listed forms. The one translation
  around the key factory follows the sanctioned suppression form; `PemKeyPairLoader` is the precedent.
- Deliverable 7: `doc/validation/cve-lessons-register.adoc` (lines 356 to 358) already says that the `x5t#S256`
  binding is not implemented. Still missing in the documents: that `cnf` is not read without DPoP configured.
- Deliverable 12: the Quarkus resolver already passes the message on (`JweDecryptionConfigResolver`, lines 122 to 126,
  catches `IllegalArgumentException` and appends its message). That sentence needs a test, not a change.
- Deliverable 13: a DPoP proof is a JWS too and is decoded in `DpopProofValidator`. The refusal of `=` covers proofs
  as well; say so in the test and the Javadoc.
- Deliverable 16: two tests call the `JwkKey` constructor with eight values (see Expected Surface). Keep a constructor
  with eight values or change both.
- Deliverable 17, choice (b): the next free ADR number is 0036; 0035 was added by #1073.
- Deliverable 19, third way only: text next to the two settings may touch `HttpJwksLoaderConfig` in
  `commons/transport`, which Expected Surface does not list. Name it in the pull request if that way is chosen.
- Part D: SA-1 has landed (#1069, #1073, #1074, #1078). The note about keeping off PLAN-22 of
  `client-framework-aspects` is history; read the validator package as it is on `main`.
- Handed over at the closing of `client-framework-aspects`: 49 code smells were open in Sonar on `main` on 2026-12-27
  (38 `java:S7467`, 4 `java:S5738`, 4 `java:S6665`, 3 `java:S9068`; 29 of the 38 are in the client module). Read the
  open findings of the files this plan changes at the start and fix them with the change; name the ones left. In
  `token-sheriff-validation` `java:S7467` cannot be fixed with `_`, because the module is Java 21: leave those and say
  so.

Read again at `3d3ae043` (2026-12-29), after #1094 and #1096 (PLAN-02) and #1095 (PLAN-01) landed. Only the claims that
cite a changed file were read again. Where a note below differs from one above, the note below counts.

- No deliverable is done as a whole; deliverable 5 is partly done.
- Refuted, deliverable 5: since #1094 the raw path is compared (`rawPathOf`). Left: private members of the proof's `jwk`, an
  empty path that should count as `/`, the raw `htu` and URI in the mismatch record (lines 469 to 476), and the test
  without `htu`.
- Deliverables 6 and 7: `DpopSchemeRule.judge` runs first (line 146). A `jkt` that is no string must be refused before it.
- Deliverables 2, 7 and 18: the next free WARN number is 178.
- Deliverable 4: the client has a scanner of its own now, `client/internal/JsonShapeScan.java`. Read it before writing
  another.
- Deliverable 8: `ConfigurationGuard` (lines 115 and 116) lists the known settings; a new or renamed one goes there too.
- Deliverable 12: `JweDecryptionConfigResolver` now refuses several key sources.
- Deliverable 16: more tests call the eight-value constructor of `JwkKey`: `JwkKeyHandlerTest`, `JweDecryptorTest`,
  `KeyProcessorTest`, `KeyInjectionAttackTest`.
- Deliverable 19: `applyDpop` has a branch for the scheme (`AccessTokenValidationPipeline` 179 to 205).

Read again at `ca321818` (2026-12-29), after #1098 (PLAN-11) landed. Only the claims that cite a changed file were read; all
of them hold.


Read again at `150d7497` (2026-12-30), after #1100 and #1107 (PLAN-05) and #1106 (PLAN-07) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- #1100 changed `TokenSignatureValidator`: `validateSignature` returns the name of the verified algorithm. Ed448 with `at_hash`
  is refused by the client. The rule on algorithm and key (`isAlgorithmCompatible`) is unchanged.
- Handed over by PLAN-07: `AccessTokenCache.enforceSize` (from line 338) removes entries in the order of the map after a token
  was stored, so the entry just stored can go. Never evict that entry; add a test that fails today.
- Handed over by PLAN-07: without `default-key-id` the default JWE key is the first in the order of the property names
  (`JweDecryptionConfigResolver`), not the order written. Document it, or refuse several keys without a default. Default:
  document it; the refusal is a new start failure and needs the operator's word.
- Memory limits (replaces the note above on the same subject): `maven run` has `--env` since plan-marshall 0.1.2369. Start the
  integration-test command with `--env "QUARKUS_NATIVE_NATIVE_IMAGE_XMX=4g MAVEN_OPTS=-Xmx1g" --no-parallel --timeout 1800`, as a
  background command (`AGENTS.md`, One Integration Stack per Machine). Everything else in `land-spec/references/builds.md` counts.

Read again at `8696934d` (2026-12-31), after #1113 (PLAN-12) and #1114, #1115 (PLAN-04) landed. Only the claims that cite a
changed file were read. Where a note below differs from one above, the note below counts.

- No deliverable is done on `main`.
- Deliverables 2, 7 and 18: the WARN identifiers 178 to 182 are taken; the next free one is 183. The catalogue heading in
  `doc/LogMessages.adoc` (line 53) reads "WARN Level (100-182; identifiers 112 and 156 are retired)". The new `cnf` record of
  deliverable 7 goes into `JWTValidationLogMessages` (about lines 629 to 634). `KeyProcessor` and
  `DpopProofValidator.extractCnfJkt` (line 236) are unchanged.
- Deliverable 19: the cache-hit path of `AccessTokenValidationPipeline` now ends in `runCustomRules` (lines 182 to 203),
  `HttpJwksLoader.getKeyInfo` is at lines 901 to 920, and each loader owns its refresh executor now.
- Deliverable 20: `OffsetDateTimeMapper` (lines 90 to 111) refuses numbers beyond `long` now. A large number within the range
  is taken as before, so the overflow case of `ValidationContext.isExpired` stays open.

## Claim Labels

- OBSERVED: `parseEcKey` checks no coordinate length or range before `generatePublic` — read at
  `.../validation/jwks/key/JwkKeyHandler.java` § `parseEcKey` (lines 114-133)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwkKeyHandler.java:114-133 parseEcKey builds ECPoint(x, y) and calls generatePublic with no length or range check
- OBSERVED: the three callers catch `InvalidKeySpecException` and at most one other named type — read at
  `.../validation/dpop/DpopProofValidator.java` § `parsePublicKey` (line 546), `.../validation/jwe/JweDecryptor.java`
  § `parseEcPublicKeyFromJwk`, `.../validation/jwks/parser/KeyProcessor.java` § `processEcKey`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:620 catches InvalidKeySpecException only; JweDecryptor.java:691 adds ClassCastException; KeyProcessor.java:226 adds IllegalStateException
- OBSERVED: `alg` is taken without a `kty` check — `.../validation/jwks/parser/KeyProcessor.java` § `processRsaKey`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: KeyProcessor.java:183-189 takes jwk.alg() for an RSA key; validateKeyParameters:151-158 only checks isSupported, never against kty
- OBSERVED: the object path does not run `parseJwks` — read at `.../validation/jwks/key/JWKSKeyLoader.java`
  § `parseAndProcessKeys(Jwks)` and `.../validation/jwks/parser/JwksParser.java` § `parseJwks`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JWKSKeyLoader.java:404-412 passes jwks.keys() straight to processKeys; JwksParser.parseJwks:147 is private and reached only from parse(String):95
- HYPOTHESIS: an over-long coordinate ends `TokenValidator` construction (report probe) — confirm with deliverable 1
  (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: KeyProcessor.java:226 catches no other RuntimeException and JWKSKeyLoader.java:361-368 parses synchronously; whether the JDK factory throws for an over-long coordinate needs a run
- Verify-first clause (part A): record what each caller throws today before any change.
- OBSERVED: the signature decode can throw outside the two caught types — `.../validation/dpop/DpopProofValidator.java`
  § `verifyDpopSignature` (lines 592-607)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:666-681, decode at 670
- OBSERVED: header and payload go to `MapRepresentation.fromJson` with a byte size check only — same file
  § `decodeDpopProofJwt` (lines 258-280)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:255-295
- HYPOTHESIS: a deeply nested proof overflows the stack (report probe) — confirm with the first test (verify-at-outline)
  - verdict: unverifiable | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Needs a run
- OBSERVED: order is alg, `jwk`, key, curve, signature, claims, thumbprint, replay — same file (lines 301-364)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:311-360; DpopSchemeRule.judge runs first at 146
- OBSERVED: the `htu` mismatch logs and throws the unnormalised values — same file § `validateHtuHtm` (lines 462-472), and
  `stripQueryAndFragment` uses `getPath` (lines 484-505)
  - verdict: contradicted | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: yes | evidence: rescoped in Re-Grounding Notes (deliverable 5). Read: the raw path is compared since #1094 (rawPathOf); the mismatch record still holds the raw htu and URI (469-476)
- OBSERVED: `parseRsaKey` has a lower limit only — read at `.../validation/jwks/key/JwkKeyHandler.java` § `parseRsaKey`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwkKeyHandler.java:94-98 checks only modulus below MIN_RSA_KEY_SIZE_BITS; no upper bound for modulus or exponent
- OBSERVED: `enforceStructuralBounds` is private — read at `.../validation/pipeline/NonValidatingJwtParser.java` (line 703)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParser.java:703 'private void enforceStructuralBounds'; sole caller is decodeBase64UrlPart:648
- HYPOTHESIS: the two weak tests stay green without their check — remove it locally (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Traced, no mutation run: DpopProofValidatorTest:191 and :420 set no URI or method, so without the check line 436 still throws DPOP_PROOF_INVALID, all the tests assert
- Verify-first clause (part B): list the event each existing DPoP negative test expects before the checks are reordered.
- OBSERVED: replay retention is the largest nonce cache TTL — `.../validation/TokenValidator.java`
  § `createDpopReplayProtection` (lines 408-420)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenValidator.java:422-434 createDpopReplayProtection takes the maximum getNonceCacheTtlSeconds over the DPoP issuers
- OBSERVED: `DpopConfig` raises the TTL to proof age plus the default skew — `.../validation/dpop/DpopConfig.java`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopConfig.java:215-216 raises the TTL to proofMaxAgeSeconds + DEFAULT_CLOCK_SKEW_SECONDS
- OBSERVED: a proof is accepted up to the clock skew before its `iat` — `.../validation/dpop/DpopProofValidator.java`
  § `validateDpopClaims` (line 396)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:401
- OBSERVED: the store keeps the `jti` as received — `.../validation/dpop/DpopReplayProtection.java` § `checkAndStore`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopReplayProtection.java:108-114 checkAndStore keys seenJti by the jti string as received
- HYPOTHESIS: the clock skew of each issuer is available where the store is built — confirm (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Statement stands at 3d3ae043
- Verify-first clause (part C): read the eviction rule of ADR-0034 before the stored key changes.
- OBSERVED: the constructor wraps the builder's map and `equals` uses `decryptionKeyIds` only — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwe/JweDecryptionConfig.java` (lines 44, 80)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JweDecryptionConfig.java:80 Collections.unmodifiableMap on the builder's HashMap; line 44 @EqualsAndHashCode(of = decryptionKeyIds)
- OBSERVED: the builder methods check no key size — same file § `decryptionKey`, `defaultDecryptionKey`, `build`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JweDecryptionConfig.java:137-153 and 186-199 check key presence and token size limit only, no key size
- OBSERVED: no tag length check in the GCM path — read at `.../validation/jwe/JweDecryptor.java` § `decryptAesGcm`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JweDecryptor.java:528-543 decryptAesGcm checks CEK and IV length only, then concatenates ciphertext and tag
- OBSERVED: the decompression limit is 256 KB — same file § `MAX_DECOMPRESSED_SIZE` (line 95)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JweDecryptor.java:96 MAX_DECOMPRESSED_SIZE = 256 * 1024
- OBSERVED: the bomb test builds its validator without compression enabled — read at
  `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/security/WiredNegativePathAttackTest.java`
  § `shouldRejectJweDecompressionBomb`, `jweValidator`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: WiredNegativePathAttackTest.java:131-144 uses jweValidator; lines 435-445 build the JWE config without compressionEnabled
- OBSERVED: the diagram names a `JWKS Endpoint (enc)` and a `Key Rotation Manager` — read at
  `doc/resources/diagrams/jwe-responsibility-split.svg`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: jwe-responsibility-split.svg:55 'JWKS Endpoint (enc)' and :58 'Key Rotation Manager'
- HYPOTHESIS: a padded token is accepted today (report probe) — confirm with the first test (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DecodedJwt.java:127 decodes the signature with getUrlDecoder, which takes padding; no '=' refusal found in main code; read, not run
- HYPOTHESIS: every part of a token is decoded in `NonValidatingJwtParser`, `DecodedJwt` or `JweDecryptor` — confirm before
  the padding check is placed (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: NonValidatingJwtParser.java:635, DecodedJwt.java:127, JweDecryptor.java:196-199 decode token parts; DPoP proofs at DpopProofValidator.java:266, 267, 670
- Verify-first clause (part D): search the tests for token builders that emit padding before padding is refused.
- OBSERVED: any RSA algorithm may use any RSA key — read at `.../validation/pipeline/validator/TokenSignatureValidator.java`
  § `isAlgorithmCompatible` (from line 282)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: TokenSignatureValidator.java:305-311 accepts any RSA_FAMILY_ALGORITHMS token alg for any RSA-family key alg
- OBSERVED: an RSA key without `alg` gets `RS256` and a WARN — `.../validation/jwks/parser/KeyProcessor.java`
  § `processRsaKey` (lines 183-187)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: KeyProcessor.java:183-187 sets RS256 and logs JWK_RSA_DEFAULTING_TO_RS256 when alg is null
- OBSERVED: `JwkKey` holds only `kty, kid, alg, n, e, crv, x, y` — `.../token/commons/transport/JwkKey.java` § `JwkKey`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwkKey.java:47-56 record components are kty, kid, alg, n, e, crv, x, y
- OBSERVED: the DPoP validator calls the record's constructor with eight values —
  `.../validation/dpop/DpopProofValidator.java` § `parsePublicKey` (line 521)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: DpopProofValidator.java:595-604
- HYPOTHESIS: no other production code calls that constructor — confirm by a search (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: Statement stands at 3d3ae043
- Verify-first clause (part E): run the two tests that pin the family rule and read PR #531 before the operator is asked.
- OBSERVED: the cache hit path returns without a key lookup — read at
  `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
  § `validate` (lines 169-197)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenValidationPipeline.java:182-203 a hit re-resolves the issuer, runs DPoP and custom rules, and returns without a key lookup
- OBSERVED: an entry holds token, content, expiry, skew and maximum age, no key — read at
  `.../validation/cache/CachedToken.java` § `CachedToken`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: CachedToken.java:61-85 fields are rawToken, content, expirationTime, clockSkewSeconds, maxTokenAgeSeconds
- OBSERVED: `HttpJwksLoader.getKeyInfo` looks in the installed and retired sets and may schedule a fetch on a miss — read at
  `.../validation/jwks/http/HttpJwksLoader.java` § `getKeyInfo` (lines 840-860)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: HttpJwksLoader.java:901-920 getKeyInfo checks installed then retired sets; a miss schedules a refresh when the unknown-kid window is set
- OBSERVED: `JwksLoader` has one key lookup and already carries default methods — read at
  `.../validation/jwks/JwksLoader.java`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: JwksLoader.java: getKeyInfo (96) is the only key lookup; default methods getLastSuccessfulLoad (68) and isEverLoaded (80)
- OBSERVED: `isExpired` calls `expirationTime.plusSeconds` — read at `.../validation/domain/context/ValidationContext.java`
  § `isExpired`
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: ValidationContext.java:155 returns !expirationTime.plusSeconds(clockSkewSeconds).isAfter(now)
- HYPOTHESIS: the cached token of a withdrawn key is accepted (report probe) — confirm with the first test
  (verify-at-outline)
  - verdict: corroborated | checked_at: 8696934d | by: quality-report-2026-12/cleanup | rescoped: n/a | evidence: AccessTokenCache.java:64-71 and doc/validation/architecture.adoc:36 state that a token of a removed key stays accepted; no key lookup on a hit; read, not run
- Verify-first clause (part F): write the withdrawn-key test first and record the outcome with the cache on and with cache size 0.

## Expected Surface

- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/key/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/parser/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwe/JweDecryptor.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/security/JwkAlgorithmPreferences.java`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/JWTValidationLogMessages.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/dpop/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwe/`
- OBSERVED: `doc/LogMessages.adoc` [append]
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/DpopProofValidator.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/key/JwkKeyHandler.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/NonValidatingJwtParser.java`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/util/` (shared structure scan)
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/key/`
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `doc/validation/threat-model.adoc`
- OBSERVED: `doc/validation/cve-lessons-register.adoc`
- HYPOTHESIS: `token-sheriff-validation/doc/configuration/security-settings.adoc` (certificate binding)
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/dpop/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/TokenValidator.java`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/TokenValidatorTest.java`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/resources/META-INF/quarkus-config-doc.adoc`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/config/JwtPropertyKeys.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwe/`
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/DecodedJwt.java` (decode)
- HYPOTHESIS: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/` (rule Javadoc)
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/main/java/de/cuioss/sheriff/token/quarkus/jwe/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/security/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/`
- OBSERVED: `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/src/test/java/de/cuioss/sheriff/token/quarkus/jwe/`
- OBSERVED: `doc/validation/specification/token-decryption.adoc`
- OBSERVED: `doc/resources/diagrams/jwe-responsibility-split.svg`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/commons/transport/JwkKey.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenSignatureValidator.java`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/pipeline/validator/TokenSignatureValidatorTest.java`
- HYPOTHESIS: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/transport/`
- HYPOTHESIS: `doc/adr/` (only if VC-6 keeps the lax rule)
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/cache/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/pipeline/AccessTokenValidationPipeline.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/JwksLoader.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/jwks/http/HttpJwksLoader.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/context/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/cache/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/domain/context/`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/jwks/http/`
- OBSERVED: `doc/validation/architecture.adoc`
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/architecture/UncheckedThrowBoundaryTest.java` (deliverables 11 and 12: a new refusal in a constructor needs an entry here)
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/commons/error/ErrorTextSanitizerTest.java` (deliverable 16: calls the `JwkKey` constructor with eight values, line 226)
- OBSERVED: `token-sheriff-validation/src/test/java/de/cuioss/sheriff/token/validation/json/JwtHeaderJweTest.java` (deliverable 16: calls the `JwkKey` constructor with eight values, line 100)

## Dependencies and Sequencing

- Depends on: none
- Order inside the plan: part B follows part A; part C follows part B; part E follows parts A and B. The order of the
  deliverables keeps this.
- Overlaps with (part A): `part D of this plan` (`JweDecryptor`, `JwkAlgorithmPreferences`, other methods); `part B of
  this plan` and `part E of this plan` start after this part.
- Adjacent to (part A): the plans of the key loading and configuration work (PLAN-04, PLAN-08) on key loading
  (`JWKSKeyLoader`, `HttpJwksLoader`, `JwksParser`, the log catalogue).
- Order (part B): after part A of this plan.
- Sequencing (part B): that plan makes a bad EC coordinate in a proof key a typed refusal and changes `JwkKeyHandler`.
- Overlaps with (part B): `part D of this plan` (`NonValidatingJwtParser`, another method) and `PLAN-08 (part F)`
  (documents); `part C of this plan`, `part E of this plan` and `PLAN-08 (part A)` change `DpopProofValidator` after
  this part.
- Adjacent to (part B): SD-3 of the client workstream, if it moves the structure scan to commons; the log catalogue of
  the key loading and configuration work (PLAN-04, PLAN-08).
- Order (part C): after part B of this plan.
- Sequencing (part C): that plan reorders `validateDpopClaims`, where the blank `jti` refusal goes.
- Overlaps with (part C): `PLAN-08 (part A)` and `part E of this plan` (`DpopProofValidator`, other methods), `PLAN-08
  (part D)` (replay tests) and `PLAN-08 (part F)`, which starts after this part.
- Adjacent to (part C): the plans of the key loading and configuration work (PLAN-04, PLAN-08) on `TokenValidator`.
- Overlaps with (part D): `part A of this plan` (`JweDecryptor`, `JwkAlgorithmPreferences`), `part B of this plan`
  (`NonValidatingJwtParser`) and `PLAN-08 (part A)` (`JweDecryptor`, `DecodedJwt`), each in other methods.
- Adjacent to (part D): SA-1 / PLAN-22 of `client-framework-aspects` where the validator package is opened; keep off
  `TokenHeaderValidator.validateTokenType`.
- Order (part E): after part A of this plan and part B of this plan.
- Sequencing (part E): the per-key skip rules of `KeyProcessor` come from the first; the second adds the private member
  names and changes `parsePublicKey`, where the record is built.
- Overlaps with (part E): `PLAN-08 (part A)` (`TokenSignatureValidator`, another method), `part C of this plan`,
  `PLAN-08 (part D)` (signature tests) and `PLAN-08 (part F)`.
- Adjacent to (part E): the plans of the key loading and configuration work (PLAN-04, PLAN-08) on key loading (`JwkKey`,
  `JwksParser`, the log catalogue); client `PublishableJwk`, which already lists private member names.
- Overlaps with (part F): `PLAN-08 (part F)` and `PLAN-08 (part G)`, both after this part; `PLAN-08 (part D)` and
  `PLAN-08 (part B)` (cache tests, other methods).
- Adjacent to (part F): the plans of the key loading and configuration work (PLAN-04, PLAN-08) on `HttpJwksLoader` (key
  refresh); do not run beside one that changes the same methods.

## Hand-Off Command

```text
/land-spec .plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/PLAN-06-validation-keys-dpop-jwe.md
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
