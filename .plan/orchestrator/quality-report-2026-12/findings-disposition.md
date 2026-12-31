# Findings of the quality report of December 2026: where each one went

epic: quality-report-2026-12

> Hand-written record. One row per finding of `source-report/` (410). The verdict was read in the code at `04ecda64`
> on 2026-12-25/26 by the drafting pass of `decompose`; a plan checks its own findings again when it starts. The rows
> that say `a0e00357` were read again on 2026-12-27 by the `cleanup` pass, after 22 commits had landed.
> The landings of PLAN-01 and PLAN-02 were entered on 2026-12-29 (`landings/`).
> The landings of PLAN-05 and PLAN-07 (26 of 34 deliverables) were entered on 2026-12-30.
> The 12 findings PLAN-07 left open belong to PLAN-12 since then. SD-7 has its warnings; its count is PLAN-13 #5 and #6.
> `open` and `partly`: owned by the named plan and deliverable. `fixed`: already closed on `main`, the evidence names the
> commit. `no-action`: checked, nothing to do. `elsewhere` / `not staged`: no plan in this epic.
> The landings of PLAN-04 and PLAN-12 were entered on 2026-12-31. The split "Planned / Not planned" below is the one of
> 2026-12-26 and was not recounted.
> The queue rows are the authority for the state of a plan; this file says only which plan owns which finding.

## Totals

| Verdict | Findings |
|---------|----------|
| open | 169 |
| partly | 9 |
| fixed | 229 |
| no-action | 0 |
| elsewhere | 2 |
| not staged | 1 |
| all | 410 |

| Severity | Planned | Not planned |
|----------|---------|-------------|
| critical | 0 | 1 |
| major | 32 | 27 |
| minor | 157 | 124 |
| info | 52 | 17 |

## code-review-benchmarking-build.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| BT-1 | major | open | PLAN-03 #1 | WrkBenchmarkConverter.parseWrkFile (lines 111-158) has no pattern for non-2xx or socket error lines. |
| BT-2 | major | open | PLAN-03 #2 | Ablation runs still write one file (benchmark-integration-wrk/pom.xml:216-247) and the converter takes one benchmark per file (WrkBenchmarkConverter.java:65-89). |
| BT-3 | major | fixed | — | d88081ee: benchmark.yml:118 passes --history-dir and benchmark-pages.py:121-127 copies the archived history into the assembled pages. |
| BT-4 | minor | partly | PLAN-03 #11 | d88081ee fixed hasHistoricalData; left: the badge trend is computed after the current run is archived (ReportDataGenerator.java:102-122). |
| BT-5 | minor | open | PLAN-03 #12 | ErrorLoadDelegate.java:268-277 still appends .invalidSignature123. |
| BT-6 | minor | open | PLAN-03 #16 | Analysis-03.2026-Integration.adoc:335,355 and Latency-Decomposition.adoc:139 still name RSA as the cause beside a 100 % hit rate (line 75). |
| BT-7 | minor | open | PLAN-03 #15 | Cache 60 (AbstractBenchmark.java:62) against 600 tokens, cache 20 (application.properties:181); jwt_benchmark.lua still passes thread.id. |
| BT-8 | minor | open | PLAN-03 #6 | MetricsComputer.java:173-177 caps the integration score and WrkBenchmarkConverter.resolveLatencyMs (249-258) returns 0 for no latency. |
| BT-9 | minor | open | PLAN-03 #6 | TrendDataProcessor.java:256-317 still parses the display strings. |
| BT-10 | minor | open | PLAN-03 #5 | BenchmarkMetricsTransformer.findHeapMemory (272-280) takes the first heap series. |
| BT-11 | minor | open | PLAN-03 #5 | BenchmarkMetricsTransformer.java:205-229 sums all success series as the total. |
| BT-12 | minor | open | PLAN-03 #5 | Zeros and 4 cores for missing series (BenchmarkMetricsTransformer.java:83-194) and fixed success and healthy (GitHubPagesGenerator.java:128,191). |
| BT-13 | minor | open | PLAN-03 #12 | ErrorLoadDelegate.validateMixed (165-178) returns any TokenValidationException. |
| BT-14 | minor | open | PLAN-03 #13 | JfrBenchmarkRunner.java:60-61 configures names without the WithJfr suffix of CoreJfrBenchmark.java:62,75. |
| BT-15 | minor | open | PLAN-03 #14 | The logging file is a relative path (benchmark-core/pom.xml:237, JfrBenchmarkRunner.java:92) and the file sets the package OFF (line 29). |
| BT-16 | minor | open | PLAN-03 #14 | LibraryMetricsExporter.java:45-46 keeps the fixed output directory. |
| BT-17 | minor | open | PLAN-03 #9 | benchmark.yml:82 continue-on-error on the history fetch, lines 138-149 rm -rf and one push, group with github.ref (17). |
| BT-18 | minor | open | PLAN-03 #7 | data-loader.js:511-533 keeps max 100 and its own grade limits. |
| BT-19 | minor | partly | PLAN-03 #10 | d88fdc63 (#1085) gave the benchmark job contents read and moved the App token into a deploy job limited to one repository; left: the trigger is still pull_request closed (benchmark.yml:4-6). |
| BT-20 | minor | open | PLAN-03 #29 | Only maven.deploy.skip is set (e-2-e-playwright/pom.xml:18); no excludeArtifacts or skipPublishing in any POM. |
| BT-21 | minor | partly | PLAN-03 #21 | 0ce73653 guards entries without a class (CoverageIncludeTest); left: new classes in session, BFF and deployment gates, and AGENTS.md:200. |
| BT-22 | minor | open | PLAN-03 #31 | Both client extension POMs still say "Wired, empty skeleton (Plan 05)". |
| BT-23 | minor | open | PLAN-03 #27 | npm install in both POMs and Dependabot npm covers one directory (.github/dependabot.yml:66-74). |
| BT-24 | minor | open | PLAN-03 #20 | run-benchmark-suite/SKILL.md still runs clean before workflow 4 reads target/benchmark-results. |
| BT-25 | minor | open | PLAN-03 #30 | release/SKILL.md:57-79 still exports shell variables that later steps use. |
| BT-26 | minor | open | PLAN-03 #8 | The named tests are unchanged (PrometheusClientTest.java:206,237; WrkResultPostProcessorTest.java:334,396,413). |
| BT-27 | minor | open | PLAN-03 #19 | The README items and the wrong analyzer package (BenchmarkingLogMessages.java:270) are unchanged. |
| BT-28 | minor | open | PLAN-03 #3 | benchmark-integration-wrk/pom.xml:607-622 still ends with an echo on a failed copy. |
| BT-29 | minor | open | PLAN-03 #4 | serve-reports.sh:16-44 kills all Python servers, the CPU script writes a trailing comma, fetch_tokens.sh only prints the count. |
| BT-30 | info | open | PLAN-03 #17 | Named dependencies are still declared and not imported; named code is still present (OutputDirectoryStructure.java:139). |
| BT-31 | info | open | PLAN-03 #18 | StatisticsCalculator.java:87-101,172-191 and jfr/package-info.java:25,38 are unchanged. |
| BT-32 | info | open | PLAN-03 #27 | No distributionSha256Sum, unpinned wrk in Dockerfile.wrk, docker Dependabot covers one directory (.github/dependabot.yml:35-44). |
| BT-33 | minor | open | PLAN-03 #12 | ErrorLoadDelegate.java:58 still uses not.a.valid.jwt.token. |
| BT-34 | info | open | PLAN-03 #16 | Analysis-03.2026-JFR-Profiling.adoc:205 still has the section Memory Leak Risk. |

## code-review-client.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| CF-1 | major | fixed | — | b3afb108 (#1095), PLAN-01 #1. Was: The two-argument bridge checks the ID token (IdTokenValidationBridge.java:101-117); left: the flow compares no token iss and the access token iss is unchecked in all three grants (AuthorizationCodeFlow.java:435-492). |
| CF-2 | major | partly | PLAN-10 #38 | b3afb108 (#1095) did the part of PLAN-01 #12; left: the BFF side. |
| CF-4 | major | fixed | — | #1045 (9bcc10a4): a blank acr and an unreadable max_age are refused at StepUpChallengeParser.java:119-135. |
| CF-5 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #13. Was: TokenEndpointClient.java:655-660, ParClient.java:201-210, DiscoveryResolver.java:233-235 and UserInfoClient.java:276-278 carry the parser message and cause. |
| CF-7 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #15. Was: TokenEndpointClient.java:278-293 resends any non-success with DPoP-Nonce except invalid_scope and invalid_target. |
| CF-8 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #3. Was: DiscoveryResolver.java:245 strips a trailing slash on both sides while IssValidator.java:59-79 compares exactly. |
| CF-9 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #17. Was: ClientConfiguration.java:544-557 checks scheme and host only and echoes the raw value. |
| CF-10 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #18. Was: ClientConfiguration.java:429-433 assigns redirectUri unchecked and requires no secret. |
| CF-11 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #27. Was: Only the Bearer scheme is read (BearerChallengeParams.java:75,128,490). Moved from PLAN-01 #21 on 2026-12-29. |
| CF-12 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #25. Was: StepUpChallengeParser.java:144-161 allows two nulls and StepUpResultVerifier.java:160-167 then checks nothing. Moved from PLAN-01 #19 on 2026-12-29. |
| CF-13 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #9. Was: AuthorizationCodeFlow.java:478-480 throws IllegalStateException for a missing ID token. |
| CF-14 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #8. Was: AuthorizationRequestBuilder.java:270-294 checks no openid scope. |
| CF-15 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #2. Was: AuthorizationCodeFlow.java:442 handles the callback, including error, before IssValidator at 448-449. |
| CF-16 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #10. Was: AuthorizationCodeFlow.java:501 and StepUpHandler.java:279 keep the generated toString. |
| CF-18 | minor | open | PLAN-09 #10 | No test builds ClientCredentialsFlow with a sender constraint (ClientCredentialsFlow.java:143-144 is unexercised through the flow). |
| CF-20 | minor | open | PLAN-09 #8 | RefreshFailureClassification.java:27-68, RedeemedRefreshFailure.java:36-48, RefreshRedemption.java:33-44 and RefreshFlow.java:373,429 keep the sentences. |
| CF-21 | minor | fixed | — | #1045: ParClient.java:172-180 types invalid_client and invalid_target. |
| CF-22 | minor | fixed | — | #1045: StepUpHandler.java:194-208 offers initiatePushed with a ParClient. |
| CF-23 | minor | fixed | — | #1045: BearerChallengeParams.java:303-333 handles a defect per challenge. |
| CF-24 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #4. Was: The retry is mentioned at retrieval-flow.adoc:208-209; left: the iss rule still says more than one AS (221-223) and the sender-constrained section has no retry text. |
| CF-25 | info | fixed | — | b3afb108 (#1095), PLAN-01 #13. Was: The sentence stands at TokenEndpointClient.java:54-55, ParClient.java:51-52 and discovery/package-info.java:21-24. |
| CF-26 | info | fixed | — | 3ce1238f (#1107), PLAN-05 #28. Was: WwwAuthenticateParser.java:38-51 omits two refusals and CallbackParameters.java:65-67 names only duplicates. Moved from PLAN-01 #22 on 2026-12-29. |
| CL-1 | major | fixed | — | ce47fb3f (#1100), PLAN-05 #1. Was: TokenEndpointClient.java:273 encodes the form once and line 290 resends it on the nonce retry; RefreshFlow.java:371 decorates once. |
| CL-2 | major | fixed | — | ce47fb3f (#1100), PLAN-05 #18. Was: Deadline added by 9bcc10a4 (#1045, BackChannelHttp.java:596-605); left are a lifecycle-level stall test with a joined caller and the refresh Javadoc about its wait. |
| CL-3 | major | fixed | — | ce47fb3f (#1100), PLAN-05 #14. Was: IdTokenValidationBridge.java:195-221 reads alg from the first header segment and defaults to SHA-256, so EdDSA and JWE get the wrong digest. |
| CL-4 | major | fixed | — | Fixed by b3d51a25 (#1053): StoredToken keeps resources (StoredToken.java:74-76) and the manager refreshes with them (TokenLifecycleManager.java:1087-1089). |
| CL-5 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #3. Was: TokenEndpointClient.java:593-595 ignores the observed status in the InterruptedException branch. |
| CL-6 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #4. Was: RefreshFlow.java:481-482 maps every RedeemedResponseException, including a token_type refusal of a parsed body, to rotationUnknown. |
| CL-7 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #19. Was: InMemoryTokenStore.java is an unbounded map and its Javadoc (line 32) says only that tokens are removed on logout. |
| CL-8 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #16. Was: StoredToken.java:210 keeps the old refresh token only when the new one is null, so a blank value is stored. |
| CL-9 | minor | fixed | — | Fixed by 0ce73653 (#1055): PrivateKeyJwtAuth.java:188-254 requireFittingKey, tested in PrivateKeyJwtAuthKeyFitTest. |
| CL-10 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #6. Was: DpopProofGenerator.java:174-192 checks the key type only, neither RSA size nor the pair. |
| CL-11 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #7. Was: PrivateKeyJwtAuth.java:103 and 139 still name the token endpoint URL as audience. |
| CL-12 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #21. Was: UserInfoResponse.java:62 is a primitive boolean with no converter. |
| CL-13 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #22. Was: UserInfoClient.java:245 passes a null nonce and lines 190-193 turn every non-success into TransportException. |
| CL-14 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #21. Was: UserInfoClient.java:254-280 parses without a duplicate-member check. |
| CL-15 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #5. Was: Raw e.getMessage() at ParClient.java:159-160, RevocationClient.java:118-119, DiscoveryResolver.java:189-190, UserInfoClient.java:196-197, TokenEndpointClient.java:584-592. |
| CL-17 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #20. Was: TokenLifecycleManager.java:472-473 says false for an unknown expiry while RefreshScheduler.java:73-76 returns true. |
| CL-18 | minor | open | PLAN-09 #9 | CLIENT-5 citations (TokenLifecycleManager.java:173, 638), jti claim (DpopProofGenerator.java:73-76), hash wording (StoredToken.java:234) and old labels remain. |
| CL-19 | minor | fixed | — | All seven tracked items are done by b3d51a25 (#1053) and 0ce73653 (#1055), e.g. LogoutStep.java:123-125, PublishableJwk.java:121, PemKeyPairLoader.java:281, PendingAuthorizationStore.java:41-45. |
| CL-20 | info | fixed | — | ce47fb3f (#1100), PLAN-05 #15. Was: IdTokenValidationBridge.java:239-242 checks no at_hash on refresh and its Javadoc (223-238) does not say so. |
| CL-22 | info | fixed | — | ce47fb3f (#1100), PLAN-05 #17. Was: TokenLifecycleManager.java:1672-1679 revokeAndClear takes no grant lock. |
| CL-23 | info | fixed | — | 3ce1238f (#1107), PLAN-05 #23. Was: UserInfoClient.java:242 sets the header from the unchecked access token. |
| CL-24 | info | fixed | — | ce47fb3f (#1100), PLAN-05 #8. Was: SenderConstraint.java:69-76 says it records the binding; nothing in client main compares cnf x5t#S256. |
| CL-25 | info | fixed | — | 3ce1238f (#1107), PLAN-05 #23. Was: JsonResponseMediaType.java:77 keeps its own copy of HeaderValues.containsLineBreakOrNul. |
| CL-26 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #2. Was: TokenEndpointClient.java:276-292 sends the first proof with a null nonce and reads DPoP-Nonce only from a refusal. |

## code-review-quarkus.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| QK-1 | critical | fixed | — | Closed by #1054 (ff89a36d): TokenSheriffProcessor.java:384-397 refuses the direct injection, BearerTokenResultInjectionBootTest covers the request sequence, and parent README.adoc:161-195 and the Javadocs use Provider. |
| QK-2 | major | fixed | — | e0f5e886 (#1094), PLAN-02 #1; two defects of the new check fixed by ca321818 (#1098), PLAN-11 #1 and #2. Was: TokenSheriffProcessor.java:357-397 checks scope names and result injection only, so nothing refuses an annotation that is never intercepted. |
| QK-3 | major | fixed | — | e0f5e886 (#1094), PLAN-02 #8. Was: IssuerConfigResolver.java:395-410 and 753-756 still read booleans with Boolean.class. |
| QK-4 | major | fixed | — | e0f5e886 (#1094), PLAN-02 #4. Was: CustomAccessLogFilter.java:178-193 chains replace calls with the raw path and User-Agent and sanitises nothing. |
| QK-5 | major | fixed | — | Closed by #1054 (ff89a36d): parent README.adoc:161-195, the extension README and BearerAuth use a Provider field, and a search found no resource-method parameter sample. |
| QK-6 | minor | fixed | — | 052a659e (#1106), PLAN-07 #2. Was: a6d4fa90 (#1078) added the jsonrpc mapping and mock, and one test imports the real status component; left: the two tests of copies, simple-component.test.js and coverage from the production files. |
| QK-7 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #5. Was: ClientIpExtractor.java:117 still takes split(",")[0]. |
| QK-8 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #5. Was: ClientIpExtractor.java:59-101 reads 13 raw headers before the remote address while its Javadoc (42-47) claims proxy trust protects them. |
| QK-9 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #6. Was: CustomAccessLogFilter.java:216-241 compiles the glob without Pattern.DOTALL. |
| QK-10 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #9. Was: IssuerConfigResolver.java:471-522 and JweDecryptionConfigResolver.java:76-128 accept two sources and drop one. |
| QK-11 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #10. Was: dec3cdcd (#1073) corrected the Javadoc of IssuerConfig; left: IssuerConfigResolver.java:254-287 accepts an empty client id list and expected-audience together with audience-validation-disabled. |
| QK-12 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #11. Was: ConfigValueParser.java:67-79 cuts a name segment at the first dot. |
| QK-13 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #18. Was: VertxServletObjectsResolver.java:89-93 returns absoluteURI() and threat-model row DP5 names no limit. |
| QK-14 | minor | fixed | — | 3d3ae043 (#1096), PLAN-02 #25. Was: ProblemDetailExceptionMapper.java:47-73 sets no WWW-Authenticate and no cache header. |
| QK-15 | minor | fixed | — | 3d3ae043 (#1096), PLAN-02 #21. Was: EmptyJsonWebToken.java:41-54 overrides getName, getClaimNames and getClaim only. |
| QK-16 | minor | fixed | — | 3d3ae043 (#1096), PLAN-02 #21. Was: JsonWebTokenAdapter.java:118-135 returns the original string for unknown claims. |
| QK-17 | minor | fixed | — | 052a659e (#1106), PLAN-07 #1. Was: qwc-jwt-status-config.js:639-643 reads overallStatus; TokenSheriffDevUIRuntimeService.java:244-254 sends healthStatus only. |
| QK-18 | minor | fixed | — | faa2117f (#1113), PLAN-12 #6. Was: Runtime README.adoc:117-153 sets no audience decision and line 152 names a PEM file. |
| QK-21 | minor | fixed | — | 052a659e (#1106), PLAN-07 #17. Was: dec3cdcd (#1073) completed the event list of metrics-integration.adoc (42 values); left: the timer, QP/README.adoc:237-245, the guard test, and the dashboard query of an unregistered duration metric (PLAN-07 #16). |
| QK-22 | minor | fixed | — | faa2117f (#1113), PLAN-12 #8. Was: native-image-configuration.adoc:21,56,106,146 and IT application.properties:230 include key patterns. |
| QK-23 | minor | fixed | — | 052a659e (#1106), PLAN-07 #30. Was: benchmark-with-monitoring.sh:369 still runs docker system prune -f --volumes. |
| QK-24 | minor | fixed | — | 052a659e (#1106), PLAN-07 #31. Was: verify-environment.sh:29-33 still runs generate-certificates.sh, which deletes key and certificate (line 18). |
| QK-25 | minor | fixed | — | 052a659e (#1106), PLAN-07 #32. Was: build-native-if-needed.sh:9-12 builds only when no runner file exists. |
| QK-26 | minor | fixed | — | faa2117f (#1113), PLAN-12 #9. Was: IT README.adoc:585-599, quarkus-test-setup.adoc:19, runtime README.adoc:170 and deployment README.adoc:93-95 are unchanged. |
| QK-27 | minor | fixed | — | faa2117f (#1113), PLAN-12 #10. Was: ff89a36d fixed the event, storage, return type and method name texts; annotation package-info:27, BearerTokenStatus, JwtPropertyKeys:293/982/1009, ResponseFactory:216 and root package-info:29 are left. |
| QK-28 | info | fixed | — | faa2117f (#1113), PLAN-12 #11. Was: Runtime pom.xml:67-74 declares quarkus-config-yaml and quarkus-hibernate-validator. |
| QK-29 | info | fixed | — | faa2117f (#1113), PLAN-12 #12. Was: quarkus-extension.json:16 says stable, quarkus-extension.yaml:12 says preview. |
| QK-30 | info | fixed | — | 052a659e (#1106), PLAN-07 #33. Was: docker-compose.yml:9,33-34,89,149,216,288 publish without a host address. |
| QK-31 | minor | fixed | — | 3d3ae043 (#1096), PLAN-02 #24. Was: BearerTokenResponseFactory.java:363-373 builds a record entity that needs a JSON provider. |

## code-review-session-bff.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| BF-1 | major | open | PLAN-10 #17 | ClientConfigMapper.java:96-108 and BffConfigMapper.java:135-137 and 506-508 read switches as Boolean.class. |
| BF-2 | major | fixed | — | TokenSheriffBffProducer.java:338-339 builds the refresh flow with the flow's client authentication (9bcc10a4, #1045). |
| BF-3 | major | fixed | — | BffAuthenticationMechanism.java:152-163 with BffChallengeFilter gives the annotated 401 its problem body (#1045). |
| BF-4 | minor | open | PLAN-10 #22 | BffConfigMapper.java:253-257 checks presence only and 447 accepts an http redirect origin. |
| BF-5 | minor | open | PLAN-10 #34 | BffRoutes.java:108-119 registers six endpoints with router.get and the check route at 107 has no failure handler. |
| BF-6 | minor | fixed | — | SessionRefresher.java:119-122 compares the metadata by content (9bcc10a4). |
| BF-7 | minor | open | PLAN-10 #18 | ClientConfigMapper.java:60-63 reports a half configuration as not configured and no unknown-key check exists for sheriff.client. |
| BF-8 | minor | open | PLAN-10 #14 | ClientExceptionMapper.java:56-70 answers every TransportException with 502 and one text. |
| BF-9 | minor | open | PLAN-10 #10 | ReturnAddresses.java:53-69 accepts the extension's own paths, dot segments included. |
| BF-10 | minor | fixed | — | BffAuthenticationMechanism.java:82 looks the mechanism up only when the extension is on (9bcc10a4). |
| BF-11 | minor | fixed | — | BffHttpSecurity.java:92-95 permits the served paths (9bcc10a4). |
| BF-12 | minor | fixed | — | BffRoutes.java:279-290 reads a body an earlier handler consumed (9bcc10a4). |
| BF-13 | minor | fixed | — | BffAuthenticationMechanism.java:142-149 sets no-store on an answer that carries cookies (9bcc10a4). |
| BF-14 | minor | fixed | — | BffEndpoints.java:189-193 and 458-461 keep a live session against a login another site started (9bcc10a4). |
| BF-15 | minor | fixed | — | SessionGate.java:128-157 decides about a refresh per session (9bcc10a4). |
| BF-16 | minor | fixed | — | BffEndpoints.java:206-208 and 369-371 log and refuse a refused client authentication at login and step-up start (9bcc10a4). |
| BF-17 | minor | fixed | — | BffEndpoints.java:479-483 runs the hooks before the session is bound and 544-551 keeps the cookies on a failure (9bcc10a4). |
| BF-18 | minor | fixed | — | BffRoutes.java:196-212 decides the forwarding warning from the request (9bcc10a4). |
| BF-19 | minor | partly | PLAN-10 #23 | Code fixed at BffSettings.java:113-146; left are the 404 statements in doc/bff/requirements.adoc:110 and 257 and quarkus-config-doc.adoc:100. |
| BF-20 | minor | fixed | — | TokenSheriffBffProducer.java:273 builds the fallback from the mount point (9bcc10a4). |
| BF-21 | minor | fixed | — | BffEndpoints.java:500-523 rethrows a store failure that is outside the code exchange (9bcc10a4). |
| BF-22 | minor | fixed | — | BffEndpoints.java:187-219 with PendingLoginStart reserves the place before it calls the provider (9bcc10a4). |
| BF-23 | info | open | PLAN-10 #10 | No BFF test uses generators or an attack database for the return-address rule; BffEndpointsHooksTest.java:156-200 holds a fixed list. |
| BF-24 | info | open | PLAN-10 #16 | client deployment package-info.java:19-21 still calls the module a wired-but-empty skeleton. |
| BF-25 | info | open | PLAN-10 #23 | bff quarkus-config-doc.adoc:144 lists no algorithm values, the 256 limit of BffConfigMapper.java:107 is unstated and quarkus-extension.yaml:10 points to the parent directory. |
| BF-26 | info | open | PLAN-10 #12 | LoginRecords.java:109 uses longValue() while RefreshedClaims.java:366 refuses out of range. |
| BF-27 | minor | open | PLAN-10 #13 | PendingAuthorizationLimits.java:94 refuses only maxPerSource above maxTotal, and PendingAuthorizationLimitsTest.java:77 accepts equal values. |
| SE-1 | major | fixed | — | InMemorySessionStore.java:236 refuses a login whose session was logged out meanwhile (b3d51a25, #1053). |
| SE-2 | minor | open | PLAN-10 #27 | SessionConfiguration.java:101-116 checks each bound alone and SessionStepUpLimits.java:117-121 accepts a per-subject bound equal to the total. |
| SE-3 | minor | fixed | — | StepUpTransactionStore.java:277-280 caps the deadlines after the clock comes back (b3d51a25); leftover wording is covered with SE-14. |
| SE-4 | minor | fixed | — | SessionRefreshCoordinator.java:365-369 writes the refreshed claims in one step through writeRefreshedRecord (b3d51a25). |
| SE-5 | minor | fixed | — | ServerSessionBinding.java:454 returns the ended count less the failed clears (b3d51a25). |
| SE-6 | minor | fixed | — | SessionInfoView.java:261-265 discloses claims only when iss and sub match the session (b3d51a25). |
| SE-7 | minor | fixed | — | InMemorySessionStore.java:636-643 sweeps by an expiry index (b3d51a25). |
| SE-8 | minor | open | PLAN-10 #24 | StepUpCompletion.java:127-142 names no owner of the grant and BffEndpoints.java:525-527 revokes nothing for SESSION_GONE and SUPERSEDED. |
| SE-9 | minor | open | PLAN-10 #28 | SessionCookieBinding.java:98-130 names neither the one-step reissue, the failed token write nor the basis comparison of persist. |
| SE-10 | minor | open | PLAN-10 #28 | ServerSessionBinding.java:91-94 and 340-343 say a replaced handle ends nothing while 414-447 end the session by it. |
| SE-11 | minor | open | PLAN-10 #26 | doc/session/threat-model.adoc:149-150 still names a replacement that SessionStepUp cannot cause. |
| SE-12 | minor | open | PLAN-10 #30 | token-sheriff-session/README.adoc:90-186 quick start never calls sweep(). |
| SE-13 | minor | open | PLAN-10 #29 | All seven places still differ, for example doc/session/architecture.adoc:182-183 and SessionBinding.java:263-264. |
| SE-14 | info | open | PLAN-10 #30 | doc/session/threat-model.adoc:36 names the injectable Clock only and no residual risk for a clock jump. |
| SE-15 | info | open | PLAN-10 #30 | doc/session/threat-model.adoc:522-530 names the slow listener only and TokenStore.java says nothing about timeouts. |
| SE-16 | info | fixed | — | The tracked items are in place, for example ServerSessionBinding.java:242-250, SessionArchitectureTest.java:102-105 and RefreshedClaims.java (b3d51a25 for the first). |

## code-review-validation.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| VC-1 | major | open | PLAN-06 #1 | JwkKeyHandler.java:114 parseEcKey checks no coordinate length or range before the JDK key factory. |
| VC-3 | major | open | PLAN-06 #4 | DpopProofValidator.java:596 decodes the signature part inside a try that catches only InvalidKeyException and SignatureException. |
| VC-4 | major | open | PLAN-06 #4 | DpopProofValidator.java:269 parses the proof header with MapRepresentation.fromJson and no structural scan. |
| VC-5 | major | open | PLAN-08 #1 | JwtHeader.java:76 declares no crit component and no code path read for this finding checks crit. |
| VC-6 | minor | open | PLAN-06 #17 | TokenSignatureValidator.isAlgorithmCompatible (from line 282) accepts any RSA algorithm for any RSA key. |
| VC-7 | minor | open | PLAN-06 #3 | JWKSKeyLoader.java:404 builds keys from a Jwks object without JwksParser.parseJwks (JwksParser.java:147). |
| VC-8 | minor | open | PLAN-06 #16 | JwkKey.java:44 declares neither use nor key_ops. |
| VC-9 | minor | open | PLAN-06 #2 | KeyProcessor takes alg for RSA and OKP without a kty check and JwkKeyHandler.java:148 parseOkpKey checks no length. |
| VC-10 | minor | open | PLAN-06 #8 | TokenValidator.java:408 sizes the replay store by the largest TTL only, without the issuer clock skew. |
| VC-11 | minor | open | PLAN-06 #5 | DpopProofValidator.stripQueryAndFragment (line 484) builds the compared URI from getPath, which decodes %2F. |
| VC-12 | minor | open | PLAN-06 #5 | DpopProofValidator.java:312-319 takes the embedded jwk without looking for private members. |
| VC-13 | minor | open | PLAN-06 #9 | DpopReplayProtection.java:108 checkAndStore keeps the jti as received. |
| VC-14 | minor | open | PLAN-08 #3 | DecodedJwt.java (toString, near line 183) prints header, body, signature and parts. |
| VC-15 | minor | open | PLAN-08 #8 | UncheckedThrowBoundaryTest.java:43 still claims the class of failure is removed by construction. |
| VC-16 | minor | open | PLAN-06 #11 | JweDecryptionConfig.java:80 and JwkAlgorithmPreferences.java:75 wrap the caller's collections instead of copying them. |
| VC-17 | minor | elsewhere | epic `client-framework-aspects`, PLAN-22 | Same method as SA-1. |
| VC-19 | minor | open | PLAN-08 #14 | EmbeddedJwkAttackTest.java:91 still asserts a counter is at least zero. |
| VC-20 | info | open | PLAN-06 #20 | ValidationContext.java:155 adds the clock skew to the expiry time. |
| VC-21 | info | open | PLAN-06 #13 | JweDecryptor.decryptAesGcm (called at lines 501-502) checks no tag length. |
| VC-22 | info | open | PLAN-06 #7 | DpopProofValidator.java:231-234 reads only a string cnf.jkt. |
| VC-23 | info | open | PLAN-08 #26 | AccessTokenCacheConfig.java:70 still names createCache and the other statements read unchanged. |
| VC-24 | info | partly | PLAN-08 #25 | The Java 21 part is overtaken: the module is Java 21 again (a5506901, #1083), so security-reference.adoc is right; left: VALIDATION-8.7 lacks htm and htu. |
| VS-1 | major | fixed | — | 656295c9 (#1114), PLAN-04 #5. Was: HttpJwksLoader.java:1692 blocks on getBlocking() with no deadline; degradeIfStale runs only after a cycle ends. |
| VS-2 | major | fixed | — | 656295c9 (#1114), PLAN-04 #1. Was: IssuerConfigCache.java:312-318 logs and throws the raw issuer; AudienceValidator.java:145-187 logs raw audiences. |
| VS-3 | major | fixed | — | 656295c9 (#1114), PLAN-04 #10. Was: IssuerConfig.java:1078-1093 stores the created loader in the builder field jwksLoader. |
| VS-4 | major | fixed | — | 656295c9 (#1114), PLAN-04 #6. Was: HttpJwksLoader.java:1990-1991 shuts down the executor that HttpJwksLoaderConfig.java:1135-1146 creates and copies share. |
| VS-5 | major | fixed | — | 8696934d (#1115), PLAN-04 #25. Was: TokenBuilder.java:171-194 asks mappers only for present claims; the Keycloak roles mapper reads realm_access. |
| VS-6 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #12. Was: TokenValidator.java:293 starts the cache before the throwing steps from line 307 on. |
| VS-7 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #12. Was: IssuerConfigCache.java:114-123 and TokenValidator.java:303-333 store by issuer with put. |
| VS-8 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #13. Was: JwksLoaderFactory.java:87-109 builds file and in-memory loaders with the default ParserConfig. |
| VS-9 | minor | fixed | — | 8696934d (#1115), PLAN-04 #30. Was: AccessTokenRequest.java:50, IdTokenRequest.java:41 and RefreshTokenRequest.java:41 override no toString. |
| VS-10 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #2. Was: cui-http 3.4 (069aa14c, #1088) sanitises and bounds the failure text of the transport, so HttpJwksLoader.java:539 no longer gets it raw; left: a test of that, the cause text, and HttpJwksLoaderConfig.java:386-387 logging the full URI. |
| VS-11 | minor | fixed | — | 8696934d (#1115), PLAN-04 #27. Was: JsonCollectionMapper.java:48-66 turns every value into text. |
| VS-12 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #15. Was: EgressPolicy.java:166-210 unwraps no translated form and misses the named ranges. |
| VS-13 | minor | fixed | — | 8696934d (#1115), PLAN-04 #33. Was: IdTokenRequest.java:53 uses a shallow Map.copyOf; ClaimValue.java:121-123 keeps the caller's list. |
| VS-14 | minor | fixed | — | dec3cdcd (#1073): the setters copy the caller's set into a new LinkedHashSet (IssuerConfig.java:698, :907). Was PLAN-04 #11; read at a0e00357. |
| VS-15 | major | fixed | — | 8696934d (#1115), PLAN-04 #32. Was: AccessTokenValidationPipeline.java:192 and :288 call the rule unguarded; CUSTOM_RULE_REJECTED record is unused. |
| VS-16 | minor | fixed | — | 8696934d (#1115), PLAN-04 #27. Was: ScopeMapper.java:55-62 maps every entry with toString and splits none. |
| VS-17 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #14. Was: IssuerConfigCache.java:244 passes one argument to a template with two placeholders. |
| VS-18 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #7. Was: HttpJwksLoader.java:1159-1172 returns false for missing content before any log record. |
| VS-19 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #7. Was: HttpWellKnownResolver.java:241-256 caches a success with an empty document as OK. |
| VS-20 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #8. Was: HttpJwksLoaderConfig.java:138 and :793 say 0 means no time-based caching; build() warns nothing. |
| VS-21 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #17. Was: WellKnownConfig.java:245-263 has two setters and no exclusivity check. |
| VS-22 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #17. Was: HttpJwksLoaderConfig.java:153-239 and EgressPolicy.java:81-108 exclude the fields from equals. |
| VS-23 | minor | fixed | — | 8696934d (#1115), PLAN-04 #34. Was: AccessTokenContent.java:263-281 treats an absent claim differently in the three methods. |
| VS-25 | minor | fixed | — | 8696934d (#1115), PLAN-04 #23. Was: api-reference.adoc:99 still lists List<String> getGroups(). |
| VS-26 | minor | fixed | — | 8696934d (#1115), PLAN-04 #22. Was: multi-issuer-setup.adoc:111 reloadIssuers() closes nothing. |
| VS-28 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #9. Was: doc/commons/specification/transport.adoc:431-432 and threat-model.adoc:154-157 still name the missing modes. |
| VS-29 | minor | fixed | — | 8696934d (#1115), PLAN-04 #28. Was: IssuerConfig.java:925, TransportLogMessages.java:49 and KeycloakDefaultGroupsMapper.java:42 are unchanged. |
| VS-30 | info | fixed | — | 8696934d (#1115), PLAN-04 #27. Was: OffsetDateTimeMapper.java:55 calls longValue(). |
| VS-31 | info | fixed | — | 656295c9 (#1114), PLAN-04 #8. Was: HttpJwksLoader.java:425-426 assigns the counter before the lock and without a null check. |
| VS-32 | info | fixed | — | Commit 0ce73653 (#1055) added causeOf and messageOf in ErrorTextSanitizer.java (about lines 357-387), which catch RuntimeException. |
| VS-33 | major | fixed | — | 656295c9 (#1114), PLAN-04 #5. Was: HttpJwksLoader.java:526 blocks before startBackgroundRefresh at line 531. |
| VS-34 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #4. Was: ExpirationValidator.java:69, TokenClaimValidator.java:125 and KeycloakDefaultRolesMapper.java:67 log claims. |

## documentation-review.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| DC-1 | major | open | PLAN-10 #21 | BffConfigMapper.java:187-208 has no handling of environment names and the class text at 72-74 claims otherwise. |
| DC-2 | major | fixed | — | doc/bff/integrator-guide.adoc:551-569 sets maxAge on the server side (0ce73653, #1055) and BffStepUpSpecIT.java:121-124 asserts it. |
| DC-3 | major | partly | PLAN-10 #15 | Guide and BFF reference have the issuer entry; the sample at client quarkus-config-doc.adoc:12-20 has no issuer note. |
| DC-4 | major | fixed | — | doc/bff/integrator-guide.adoc:836-956 holds the completed recipe and doc/bff/threat-model.adoc:246-252 the residual risk. |
| DC-5 | minor | open | PLAN-09 #6 | threat-model.adoc:522,532 still credits TokenDispatcher with client-auth assertion and tampered claims. |
| DC-6 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #4. Was: CLIENT-8 (requirements.adoc:174-181) and T-MIXUP (threat-model.adoc:92-97) limit iss to several servers. |
| DC-7 | minor | open | PLAN-03 #23 | 49 short-form dotted anchors in doc/validation/requirements.adoc, four directory links, two _jwksloader links. |
| DC-8 | minor | fixed | — | 0ce73653: doc/developer/test-impl-mapping.adoc lists all 18 sources; no test class of the non-benchmarking modules is missing. |
| DC-9 | minor | open | PLAN-10 #5 | doc/bff/integrator-guide.adoc:520-538 says nothing about empty claims after the ID token expired. |
| DC-10 | minor | open | PLAN-10 #6 | Guide 384-387 names DPoP only as not refreshed and the CSRF section 476-500 does not mention WebSocket. |
| DC-11 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #11. Was: token-handling.adoc:79 and retrieval-flow.adoc:419 state protection at rest; TokenStore.java:21-38 asks no encryption. |
| DC-12 | minor | open | PLAN-10 #26 | doc/session/threat-model.adoc:365 still says the pending action never travels through the browser. |
| DC-13 | minor | open | PLAN-10 #11 | doc/bff/requirements.adoc:249-267 lacks three cases and BffEndpoints.java:444-450 adds no Referrer-Policy. |
| DC-14 | minor | open | PLAN-10 #15 | client quarkus-config-doc.adoc:29-30 offers the key-based methods and names no timeout or SSLContext limit. |
| DC-15 | minor | open | PLAN-10 #5 | doc/bff/integrator-guide.adoc:833 still says the provider is not contacted at the start. |
| DC-16 | minor | fixed | — | 0ce73653: client/architecture.adoc:152-153, client/threat-model.adoc:559, session/threat-model.adoc:29-30, session/architecture.adoc:26. |
| DC-19 | info | open | PLAN-10 #7 | The registration section at doc/bff/integrator-guide.adoc:54-101 never mentions quarkus.http.root-path. |
| DC-20 | info | open | PLAN-10 #10 | doc/bff/requirements.adoc:213-215 and doc/bff/threat-model.adoc:123-124 lack the printable-ASCII rule. |
| DC-21 | info | open | PLAN-10 #30 | ADR-0034 lines 40-42 and 67-70 name the soft limit but no memory cost as a consequence. |
| DC-22 | info | open | PLAN-09 #7 | architecture.adoc:330 and references.adoc:162 name Plans 01-06; the long Refresh cell and the second table remain. |
| DC-23 | info | open | PLAN-10 #26 | doc/session/threat-model.adoc:575 starts with "4." inside a bullet. |
| DC-24 | info | open | PLAN-10 #9 | token-sheriff-client/README.adoc has no BOM or login sample and the tagged region at BffSessionEndRecorder.java:37-48 lacks the closing brace. |
| DV-1 | major | fixed | — | 8696934d (#1115), PLAN-04 #20. Was: token-sheriff-validation/README.adoc:29 sample and usage-guide.adoc:14 set no expectedAudience. |
| DV-2 | minor | fixed | — | faa2117f (#1113), PLAN-12 #7. Was: testing-configuration.adoc:118-139 and 188-205 still build matching key and issuer. |
| DV-3 | major | open | PLAN-08 #22 | threat-model.adoc:276 still says there is no public decode-without-verify API. |
| DV-4 | major | open | PLAN-08 #23 | threat-model.adoc:397-428 still counts 44 of 46 threats as covered. |
| DV-6 | major | fixed | — | 052a659e (#1106), PLAN-07 #15. Was: metrics-integration.adoc:77,80,96 use the counter name without operations. |
| DV-7 | major | fixed | — | 3d3ae043 (#1096), PLAN-02 #23. Was: BearerTokenResponseFactory.java:132-238 sends application/json against COMMONS-11 (doc/commons/requirements.adoc:243-249). |
| DV-10 | minor | fixed | — | faa2117f (#1113), PLAN-12 #8. Was: native-image-configuration.adoc:95-96, 144-145 and 156-158 are unchanged. |
| DV-11 | minor | open | PLAN-06 #15 | token-decryption.adoc:94 embeds the diagram that shows a key endpoint and a rotation manager. |
| DV-13 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #12. Was: classpath: values remain at testing-configuration.adoc:24 and 216, the extension README:152, the integration-test README:498 and IssuerConfig Javadoc. |
| DV-14 | minor | fixed | — | Closed by #1055 (0ce73653): quarkus-config-doc.adoc:33, JwtPropertyKeys.java:259-260 and IssuerConfig.java:149-150, 552-553, 581-583 say azp and name the fallback switch. |
| DV-15 | minor | fixed | — | 8696934d (#1115), PLAN-04 #25. Was: multi-issuer-setup.adoc:73 keeps the realm_access step as a comment and :97 splits wids. |
| DV-16 | minor | fixed | — | 8696934d (#1115), PLAN-04 #21. Was: openid-discovery.adoc:346 catches Exception around build(). |
| DV-18 | minor | fixed | — | 052a659e (#1106), PLAN-07 #16. Was: Dashboard JSON lines 745-1027 query sheriff_token_validation_duration_seconds; architecture.adoc:248 is unchanged. |
| DV-19 | minor | fixed | — | 052a659e (#1106), PLAN-07 #16. Was: META-INF/jwt-validation-metrics.md is still there with the invalid query at line 46. |
| DV-20 | minor | fixed | — | 052a659e (#1106), PLAN-07 #17. Was: dec3cdcd (#1073) completed the event list of metrics-integration.adoc (42 values of SecurityEventCounter); left: the timer and the test that keeps list and enum equal. |
| DV-21 | minor | fixed | — | 8696934d (#1115), PLAN-04 #31. Was: TokenSignatureValidator.java:191 logs an ERROR record with LOGGER.warn; requirements.adoc:346-355 says ERROR. |
| DV-22 | minor | open | PLAN-08 #21 | TokenSheriffProcessor.java:124 record is not in doc/LogMessages.adoc. |
| DV-23 | minor | open | PLAN-08 #18 | CommonsLayeringTest.java:39-49 has two rules; commons/architecture.adoc:142-151 claims an allow-list. |
| DV-24 | minor | open | PLAN-08 #20 | doc/commons/threat-model.adoc:33 still names a wellknown package. |
| DV-25 | minor | fixed | — | faa2117f (#1113), PLAN-12 #10. Was: quarkus-integration.adoc:24-25 and native-optimization-guide.adoc:47 still claim the deployment registration. |
| DV-26 | minor | fixed | — | 052a659e (#1106), PLAN-07 #19. Was: multi-idp-testing.adoc:224 claims Zitadel bearer tests; TestRealm.java:130 gives JWT access tokens only. |
| DV-27 | minor | fixed | — | 8696934d (#1115), PLAN-04 #24. Was: doc/validation/faq/keycloak.adoc:179, :189 and :217-223 are unchanged. |
| DV-28 | minor | open | PLAN-08 #24 | security-reference.adoc:37 still cites RFC 7519 section 4.1.2 for a mandatory sub. |
| DV-30 | minor | fixed | — | faa2117f (#1113), PLAN-12 #9. Was: IT README.adoc:585-599 calls /validate paths and quarkus-test-setup.adoc:19 names quarkus-junit5-internal. |
| DV-32 | minor | open | PLAN-03 #22 | 13 production packages lack package-info.java and AGENTS.md:409-416 still lists the sites in two groups. |
| DV-33 | minor | fixed | — | 0ce73653: doc/README.adoc:35 no longer calls the BFF extension under construction. |
| DV-34 | info | open | PLAN-08 #25 | threat-model.adoc:198 and :308 still list the two done recommendations. |
| DV-35 | info | fixed | — | 052a659e (#1106), PLAN-07 #14. Was: health-checks.adoc:18-32 shows jwksType HTTP and no loading key. |
| DV-36 | info | open | PLAN-08 #25 | requirements.adoc:765 still requires a range of 20,000 to 22,000 operations per second. |
| DV-37 | info | open | PLAN-03 #24 | multi-issuer-resolution.svg:55 validateAccessToken; 96 MB and 187 MB still both stated. |

## security-review.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| SA-1 | major | elsewhere | epic `client-framework-aspects`, PLAN-22 and its open defect "SA-1, second part" | Not staged here; the operator said it is being worked on. |
| SA-2 | major | open | PLAN-06 #19 | AccessTokenValidationPipeline.java:173-196 returns a cached token without any key lookup. |
| SA-3 | major | partly | PLAN-10 #37 | e0f5e886 (#1094) did the part of PLAN-02 #16; left: the BFF side. |
| SA-4 | major | fixed | — | e0f5e886 (#1094), PLAN-02 #17. Was: BearerCredentials.java:74 knows only Bearer and DpopProofValidator.java:140-173 never looks at the scheme. |
| SA-5 | minor | open | PLAN-06 #10 | DpopReplayProtection is an in-memory store created per TokenValidator (TokenValidator.java:408). |
| SA-7 | minor | open | PLAN-06 #12 | JweDecryptionConfig builder (build at line 186) checks no key size. |
| SA-8 | info | open | PLAN-06 #15 | token-decryption.adoc says nothing on plain tokens staying accepted or on re-wrapping. |
| SA-9 | info | open | PLAN-06 #18 | JwkKey.java:44 drops private members while reading, so nothing can report them. |
| SB-1 | major | fixed | — | b3afb108 (#1095), PLAN-01 #2. Was: FlowContext.java:57-81 has no issuer field. |
| SB-2 | minor | open | PLAN-10 #25 | SessionLogout.java:85-95 hands the tokens to the caller's metadata without an issuer check. |
| SB-3 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #3. Was: No operation read compares ProviderMetadata.issuer with the configuration (for example RevocationClient.java:151-160). |
| SB-4 | minor | fixed | — | #1055 (0ce73653): IdTokenValidationBridge.java:101-117 checks iss, aud and azp in the two-argument bridge; the one-argument gap is covered by CF-1. |
| SB-5 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #12. Was: InMemoryPendingAuthorizationStore.java:83-84 asks several instances for a shared implementation that the public API cannot support. |
| SB-6 | info | fixed | — | ce47fb3f (#1100), PLAN-05 #13. Was: A search of token-sheriff-client/src and doc/client finds no dpop_jkt. |
| SB-7 | info | open | PLAN-10 #8 | doc/client/specification/step-up-and-logout.adoc:253 and 309-311 promise a verification the BFF does not do (ClientEngine.java:174-175). |
| SB-8 | info | fixed | — | 3ce1238f (#1107), PLAN-05 #26. Was: StepUpChallengeParser.java:80-87 parses in lenient mode. Moved from PLAN-01 #20 on 2026-12-29. |
| SC-1 | major | fixed | — | 3d3ae043 (#1096), PLAN-02 #19. Was: BearerTokenProducer.java:309-330 takes the first cookie and reads no Origin or Sec-Fetch-Site. |
| SC-2 | minor | not staged | the operator | No plan here; the operator decides. |
| SC-3 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #2. Was: TokenSheriffProcessor.java:554-557 counts a class as a bean candidate without asking ArC for the registered beans. |
| SC-4 | minor | open | PLAN-10 #36 | BearerTokenProducer.java:401-407 builds JsonWebToken from the request token only, never from the session. |
| SC-5 | minor | fixed | — | 2a1c4868 (#1087): `@Typed(JsonWebToken.class)` at BearerTokenProducer.java:409; BffInjectedTokenScopeBootTest and BffInjectedTokenAcceptedBootTest inject both types and start. Was PLAN-02 #20; read at a0e00357. |
| SD-1 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #14. Was: IssuerConfigCache.java:60 and :221-247 wait 5 seconds with no limit on waiters. |
| SD-2 | minor | open | PLAN-06 #6 | DpopProofValidator.java:325 verifies the signature before the thumbprint comparison at line 339. |
| SD-3 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #14. Was: DiscoveryResolver.java:207-237 bounds size only and catches no StackOverflowError. |
| SD-4 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #6. Was: CustomAccessLogFilter.java:216-241 builds a backtracking regex and matches an uncut path. |
| SD-5 | minor | open | PLAN-06 #5 | DpopProofValidator.java:465-471 logs and throws the raw htu and request URI, sanitised only. |
| SD-6 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #16. Was: EgressPolicy.java:154-159 says an unresolvable host reaches nothing internal; no commons document mentions a proxy. |
| SD-7 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #11. Was: BackChannelHttp.java:368-376 and CallbackHandler.java:78-81 log at DEBUG; IdTokenValidationBridge.java:138-139,184 log nothing. |
| SD-8 | info | open | PLAN-08 #2 | DpopProofValidator.java:435-437 counts and throws without a log record. |
| SX-2 | major | open | PLAN-03 #26 | No profile skips npm for release; validation-quarkus-deployment/pom.xml:138-186 runs npm during the build. |
| SX-3 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #11; a defect of the new check fixed by ca321818 (#1098), PLAN-11 #4. Was: No unknown-key check exists, and quarkus-integration.adoc:81 lists a misspelt name as not covered. |
| SX-5 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #19. Was: WARN records 174 and 176 now cover a shared audience and a kind of token that is not checked (read at a0e00357); left: audienceValidationDisabled alone, loopback egress and an allowed host log nothing. |
| SX-6 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #11. Was: IssuerConfig.java:719-723 refuses negative skew only. |
| SX-7 | minor | open | PLAN-03 #30 | release.yml:4-18 has no branch filter and no ref condition. |
| SX-8 | minor | open | PLAN-03 #25 | VALIDATION-9.4 (requirements.adoc:518-525) asks for fuzzing; no fuzz test or tool exists. |
| SX-9 | minor | open | PLAN-03 #28 | cui-parent-pom 2.2.0 sets -DskipTests=true (line 434) and autoPublish true (line 444); no attestation or SBOM here. |
| SX-10 | minor | fixed | — | 3d3ae043 (#1096), PLAN-02 #22. Was: JsonWebTokenAdapter.java:50-57 still falls back to preferred_username and threat-model row E9 has no caveat. |
| SX-11 | info | open | PLAN-03 #31 | bom/pom.xml:73-77 manages benchmarking-common with HttpClientFactory.getInsecureClient. |
| SX-12 | info | fixed | — | 8696934d (#1115), PLAN-04 #26. Was: TokenBuilder.java:89-104 lays custom mappers over the standard ones with no warning. |
| SX-13 | info | open | PLAN-03 #30 | maven.yml:23-28 passes secrets for every trigger; dependabot-auto-merge.yml:13 grants contents write. |
| SX-14 | info | open | PLAN-03 #32 | No SECURITY.md in the repository. |
| SX-15 | info | fixed | — | 052a659e (#1106), PLAN-07 #34. Was: docker-compose.yml:6,210,235,259 name tags only; dependabot.yml:46-64 allows Keycloak only. |

## test-review-client.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| TF-1 | major | fixed | — | b3afb108 (#1095), PLAN-01 #14. Was: DiscoveryAdversarialTest is unchanged since the review and has no missing-issuer, suffix or missing-token-endpoint case. |
| TF-2 | minor | fixed | — | #1055: ResourceIndicatorWireFormatTest.java:398-417 compares the whole token form, code_verifier and redirect_uri included. |
| TF-3 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #2. Was: No unit test reads the iss flag from a document or exchanges with a matching iss under it. |
| TF-4 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #5. Was: PkceChallengeTest.java:57-82 and CodeInjectionTest.java:58-69 assert no length. |
| TF-5 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #16. Was: ParClientTest.java:184-215 (#1045) now catches the status mutant; left: a refused status with a valid request_uri and the size message assert (230-241). |
| TF-6 | minor | open | PLAN-09 #6 | test-strategy.adoc:195-260 still states what the named tests do not do. |
| TF-7 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #17. Was: ClientConfigurationTest.java:408-409 uses a urn value that the scheme check already refuses. |
| TF-8 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #6. Was: CallbackParametersTest.java:72-100 sends plain names only. |
| TF-9 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #2. Was: No test refuses a hostile iss and asserts the escaped log line. |
| TF-10 | minor | open | PLAN-09 #10 | ResourceIndicatorWireFormatTest.java:529-541 compares parameter names only. |
| TF-11 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #26. Was: ParsedChallengeParserMethodsTest.java:64-80 asserts only that two methods agree. Moved from PLAN-01 #20 on 2026-12-29. |
| TF-12 | minor | fixed | — | b3afb108 (#1095), PLAN-01 #16. Was: ParClientTest.java:117-155 compares the mock constant with pushed values. |
| TF-13 | minor | open | PLAN-09 #11 | The sweep test files are unchanged since ea244474. |
| TF-14 | info | open | PLAN-09 #12 | Cases such as DiscoveryAdversarialTest.java:87-103 and ClientCredentialsFlowTest.java:179 assert the type only. |
| TF-15 | info | fixed | — | b3afb108 (#1095), PLAN-01 #7. Was: WiredFlowHttpsTest.java:64-65 keeps the comment about a missing SSLContext seam. |
| TF-16 | info | fixed | — | b3afb108 (#1095), PLAN-01 #7. Was: WiredFlowTestSupport.java:170-197 keeps three uncalled methods and CachingDiscoveryResolverSupport.java:91-99 keeps awaitParked. |
| TL-1 | major | fixed | — | ce47fb3f (#1100), PLAN-05 #16. Was: StoredTokenTest has no case with a bound or newly named subject. |
| TL-2 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #22. Was: UserInfoClientTest has no DPoP case and BackChannelOriginRoutingTest.java:235 checks htu only. |
| TL-3 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #17. Was: TokenStoreTest.java:236 still relies on a barrier race against InMemoryTokenStore.java:58-64. |
| TL-4 | minor | open | PLAN-09 #1 | token-sheriff-client/pom.xml:354-389 lists fifteen classes without the manager, StoredToken, RevocationClient and WriteOutcome. |
| TL-5 | minor | fixed | — | 3ce1238f (#1107), PLAN-05 #24. Was: UserInfoClientTest.java:117-126 answers the 401 with no userinfo body. |
| TL-6 | minor | open | PLAN-09 #2 | RefreshTestSupport.java:136-213 and TokenLifecycleManagerApplyRefreshTest.java:312 doubles record the token only. |
| TL-7 | minor | open | PLAN-09 #2 | RefreshFamilyReseedTest.java:174 uses a recording client; the throwing double is used only in RefreshAdversarialTest. |
| TL-8 | minor | open | PLAN-09 #2 | RefreshTestSupport.java:107 metadata always carries a revocation endpoint. |
| TL-9 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #9. Was: PrivateKeyJwtAuthTest.java:130-138 and DpopProofGeneratorTest.java:116-124 assert presence only. |
| TL-10 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #10. Was: ClientSecretAuthTest.java:91-108 uses letter strings and RefreshFlowScopeOverrideTest.java:365 expects the unencoded form. |
| TL-11 | minor | open | PLAN-09 #3 | The test files the finding names are unchanged since ea244474. |
| TL-12 | minor | fixed | — | Fixed by b3d51a25 (#1053): RefreshSaveFailureManagerTest.java:75-127 fails the leader with an Error while a caller has joined. |
| TL-13 | minor | fixed | — | ce47fb3f (#1100), PLAN-05 #14. Was: IdTokenValidationBridgeTest is unchanged since ea244474 and still derives at_hash with the production rule. |
| TL-14 | minor | open | PLAN-09 #5 | BackChannelHostnameVerificationTest.java:207 and WiredFlowHttpsTest.java:169-189 do not check the cause. |
| TL-15 | info | fixed | — | ce47fb3f (#1100), PLAN-05 #10. Was: PemKeyPairLoaderContentTest.java:179-180 covers only invalid characters; PemKeyPairLoader.java:484-486 and 521-523 have no case. |
| TL-16 | info | open | PLAN-09 #5 | PostLogoutRedirectAttackDatabaseTest.java:73-81 still expects any RuntimeException from an exact set lookup. |
| TL-17 | info | open | PLAN-09 #3 | RefreshAdversarialTest.java:216-262 still uses a start latch instead of the join hook. |
| TL-18 | minor | open | PLAN-09 #4 | Comparisons are exact (e.g. SubBindingValidator.java:65) and no client test has a case-only or trailing-space near miss. |

## test-review-session-quarkus.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| TQ-1 | major | fixed | — | 052a659e (#1106), PLAN-07 #7. Was: TokenValidatorProducerUnitTest passes null registries and no test under the runtime module changed since ea244474. |
| TQ-2 | major | fixed | — | 052a659e (#1106), PLAN-07 #8. Was: IssuerConfigResolver.java:328,343,791,800 forward settings that no test reads back. |
| TQ-3 | minor | fixed | — | 052a659e (#1106), PLAN-07 #19. Was: TokenValidationSpecIT.java:125-146 is a void TestFactory. |
| TQ-4 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #13. Was: DpopProofHelper.java:103-122 writes https://localhost/jwt/validate without port. |
| TQ-5 | minor | fixed | — | 052a659e (#1106), PLAN-07 #4. Was: 01-verify-status-config.spec.js still swallows waits and asserts inside visibility conditions. |
| TQ-6 | minor | fixed | — | 052a659e (#1106), PLAN-07 #3. Was: TokenSheriffDevUIRuntimeServiceTest.java:108-134 and 212-245 branch on valid. |
| TQ-7 | minor | fixed | — | 052a659e (#1106), PLAN-07 #9. Was: TestConfig.java:67-71 returns empty on IllegalArgumentException; ParserConfigResolverTest.java:74-86 asserts the fallback. |
| TQ-8 | minor | fixed | — | faa2117f (#1113), PLAN-12 #5. Was: NativeTokenValidatorProducerIT exists, Failsafe is under pluginManagement only, test-impl-mapping.adoc:989-991 says it runs. |
| TQ-9 | minor | fixed | — | 052a659e (#1106), PLAN-07 #21. Was: IT application.properties:42,70,86,101 disable audience validation and the specs are unchanged. |
| TQ-10 | minor | fixed | — | 052a659e (#1106), PLAN-07 #22. Was: BearerTokenResponseFactoryTest has no INVALID_REQUEST case and no IT reads WWW-Authenticate. |
| TQ-11 | minor | fixed | — | 052a659e (#1106), PLAN-07 #10. Was: BearerTokenProducerTest.java:261,280,339 expect anyObject(AccessTokenRequest.class). |
| TQ-12 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #7. Was: CustomAccessLogFilterTest.java:141-169 asserts only that nothing is thrown. |
| TQ-13 | minor | fixed | — | 052a659e (#1106), PLAN-07 #10. Was: JweDecryptionConfigResolverTest.java:99 asserts only that a default key is present. |
| TQ-14 | minor | fixed | — | 052a659e (#1106), PLAN-07 #12. Was: HealthCheckResponsivenessIT never asserts success or status. |
| TQ-15 | minor | fixed | — | 052a659e (#1106), PLAN-07 #13. Was: JwksEndpointHealthCheckTest.java:303 calls await().atLeast without until. |
| TQ-16 | minor | fixed | — | 052a659e (#1106), PLAN-07 #18. Was: UnknownKidRefreshSpecIT.java:64-82 asserts 401 only; TokenValidationSpecIT.java:218 looks for the wrong name. |
| TQ-17 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #14. Was: assumeTrue at PushedAuthorizationFlowSpecIT:117, PushedStepUpSpecIT:160 and ParSpecIT:69. |
| TQ-18 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #14. Was: RefreshConcurrentRedemptionSpecIT.java:186-193 accepts any engine-frame failure; RefreshProductionPathSpecIT.java:123 checks the ID token only if present. |
| TQ-19 | minor | fixed | — | e0f5e886 (#1094), PLAN-02 #15. Was: BaseIntegrationTest.java:38-55 relaxes HTTPS under a validation comment; recorded trade-off TC-9. |
| TQ-20 | minor | fixed | — | 052a659e (#1106), PLAN-07 #20. Was: ff89a36d added the two-caller boot test (BearerTokenResultInjectionBootTest.java:104-120); no IT sends a valid token lacking roles, groups or scopes to the bearer-token endpoints. |
| TQ-21 | minor | fixed | — | 052a659e (#1106), PLAN-07 #6. Was: TokenSheriffDevUIIntegrationTest.java:33-54 runs in test mode; build steps at TokenSheriffProcessor.java:641,665 are dev only. |
| TQ-22 | minor | fixed | — | 052a659e (#1106), PLAN-07 #10. Was: VertxServletObjectsResolverScopingTest.java:215 compares answers holding the thread name (line 266). |
| TQ-23 | minor | fixed | — | 052a659e (#1106), PLAN-07 #5. Was: accessibility-wcag-compliance.spec.js:41,54,73 filter on critical only. |
| TQ-24 | info | fixed | — | faa2117f (#1113), PLAN-12 #5. Was: MockInjectionPoint and conflictingIssuerConfig (TestConfigurations.java:83) have no caller. |
| TS-1 | major | open | PLAN-10 #31 | Only SessionRefreshInterleavingTest.java:327-331 and SessionLifecycleConcurrencyTest use two threads, not for the two orders named. |
| TS-2 | major | open | PLAN-10 #1 | BffFixture.java:131-147 builds its own bindings and step-up instead of taking the producer's. |
| TS-3 | major | fixed | — | ProducedBff.java:124 uses the client extension's engine and BffPrivateKeyJwtRefreshBootTest covers private_key_jwt (#1045). |
| TS-4 | minor | open | PLAN-10 #14 | ClientExceptionMapperTest.java:39 and 55 call problemJson() only. |
| TS-5 | minor | open | PLAN-10 #19 | No test of the client deployment module starts with an orphaned discovery-cache key or a refused resource. |
| TS-6 | minor | open | PLAN-10 #20 | TokenSheriffClientProducerTest.java:429-444 covers private_key_jwt without a secret and not tls_client_auth. |
| TS-7 | minor | open | PLAN-10 #35 | BffRoutesCsrfTest.java:193-206 sends a GET to the exempted callback. |
| TS-8 | minor | partly | PLAN-10 #4 | Left are BffArchitectureTest.java:50-53 and the unlabelled internal patterns; the session comment is in session-unit-test-gaps#2. |
| TS-9 | minor | open | PLAN-10 #2 | BFF boundaries untested, for example BffRoutesTest.java:269; the session items are in session-unit-test-gaps#2. |
| TS-10 | minor | open | PLAN-10 #31 | SessionRefreshInterleavingTest.java:134-153 scripts an ID token without acr, amr and auth_time. |
| TS-11 | info | open | PLAN-10 #3 | integration-tests application.properties:132-137 holds one configuration without the non-default protections. |
| TS-12 | info | open | PLAN-10 #2 | Weak BFF assertions, for example BffRoutesCsrfTest.java:220; session item in session-unit-test-gaps#2, client item in client-settings-fail-closed#4. |
| TS-13 | info | open | PLAN-10 #33 | Session helpers copied, for example ServerSessionBindingTest.java:130; the BFF copies are in bff-extension-test-gaps#1. |

## test-review-validation.adoc

| Finding | Severity | Verdict | Owner | Evidence |
|---------|----------|---------|-------|----------|
| TA-1 | major | open | PLAN-06 #4 | DpopProofValidatorTest.java:408 shouldRejectInvalidSignature builds a request without URI and method. |
| TA-2 | major | open | PLAN-08 #4 | TokenSignatureValidatorAlgorithmTest.java:119 runs without the three ECDSA algorithms. |
| TA-3 | major | open | PLAN-06 #14 | WiredNegativePathAttackTest.java:130 uses a validator without compression enabled. |
| TA-4 | major | open | PLAN-08 #5 | AuthorizedPartyValidatorTest has no case with the client_id fallback on and a foreign client_id. |
| TA-5 | minor | open | PLAN-06 #5 | A search of the tests found no assertion of the missing htu claim alone. |
| TA-6 | minor | open | PLAN-06 #6 | DpopProofValidatorTest.java:355 tests staleness at 600 seconds and the validator reads the system time. |
| TA-7 | minor | open | PLAN-06 #3 | JWKSKeyLoaderExtendedTest.java:105 still uses a key without n and e. |
| TA-8 | minor | open | PLAN-06 #2 | JwkKeyHandlerTest.java:281 still accepts invented off-curve coordinates. |
| TA-9 | minor | open | PLAN-08 #3 | DecodedJwtTest.java:141 still asserts that the signature is printed. |
| TA-10 | minor | open | PLAN-08 #15 | TokenBuilderTest.java:439 still asserts inside executor.submit without reading the Future. |
| TA-11 | minor | open | PLAN-06 #21 | AccessTokenCacheTest.java:744 still only asserts that shutdown does not throw. |
| TA-12 | minor | open | PLAN-08 #6 | Report search not repeated per item; no production or test change to these branches since ea244474. |
| TA-13 | minor | open | PLAN-08 #7 | OffsetDateTimeMapper.java:55 still uses longValue and AccessTokenRequest.java:71 replaces header values by case-insensitive put. |
| TA-14 | minor | open | PLAN-08 #16 | NonValidatingJwtParserTest.java:224, :254 and :895 still assert only a non-null event type. |
| TA-15 | minor | open | PLAN-08 #27 | ScopeGenerator.java:77 still shuffles without a random source and the listed classes lack the annotation. |
| TA-16 | minor | open | PLAN-08 #28 | TestTokenHolder.java:526 still fixes the subject and the other fixed forms read unchanged. |
| TA-17 | info | open | PLAN-08 #29 | JweTestTokenFactory.java:72 still defaults an unknown algorithm to RS256. |
| TA-18 | info | open | PLAN-08 #30 | ClaimNameTest.java:59 still holds one of the copied JSON helpers. |
| TA-19 | info | open | PLAN-08 #31 | AccessTokenValidationPipeline.java:101 has a fixed clock and the seven listed test classes close no validator. |
| TB-1 | major | fixed | — | 656295c9 (#1114), PLAN-04 #10. Was: WiredNegativePathAttackTest.java:145-166 signs with an attacker key; MultiIssuerJwksDispatcher has no user. |
| TB-2 | major | fixed | — | 656295c9 (#1114), PLAN-04 #15. Was: EgressPolicyTest.java:56-69 has no multicast or :: case and :151-178 no unique-local case. |
| TB-3 | major | fixed | — | 656295c9 (#1114), PLAN-04 #11. Was: A missing audience and a missing identifier are tested (BffConfigRefusalBootTest.java:87, IssuerConfigTest.java:247); left: no test of IssuerConfig for a negative skew or a negative token age. |
| TB-4 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #3. Was: LogRecordSanitizationGuardTest.java:62-70 keeps the name list and an empty EXEMPT. |
| TB-5 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #18. Was: HttpJwksLoaderIssuerTest.java is unchanged since the review; its mismatch cases use another host. |
| TB-6 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #18. Was: HttpJwksLoaderConfigTest.java:183 sets tlsVersions and asserts only not null. |
| TB-7 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #18. Was: HttpJwksLoaderConfigTest.java:421-449 passes default parser values; WellKnownResultConverterTest.java:197 tests no size. |
| TB-8 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #9. Was: A search of the validation tests for redirect answers matches no discovery or JWKS test; only EndSessionDispatcher redirects. |
| TB-9 | minor | fixed | — | 656295c9 (#1114), PLAN-04 #12. Was: The four concurrency and performance classes are unchanged since the review. |
| TB-10 | minor | open | PLAN-08 #9 | JwksLoaderFactoryTest.java:68 and :88 still start loaders for example.com. |
| TB-11 | minor | open | PLAN-08 #10 | MeasurementTypeTest.java:65 and HttpJwksLoaderSchedulerTest.java:284 still contradict their names. |
| TB-12 | minor | open | PLAN-08 #11 | OAuth2JWTBestPracticesComplianceTest.java:91-270 and RFC7519JWTComplianceTest.java:87 keep the wrong citations. |
| TB-13 | minor | open | PLAN-08 #12 | TokenValidatorMetricsTest.java:194 and TokenValidatorMetricsVerificationTest.java:102 still assert >= 0. |
| TB-14 | minor | open | PLAN-08 #9 | SimpleHttpJwksLoaderTest and HttpJwksLoaderIssuerTest have no AfterEach and no close. |
| TB-15 | info | fixed | — | 656295c9 (#1114), PLAN-04 #8. Was: HttpJwksLoaderConfigTest.java:140 and :157 set the refresh interval themselves. |
| TB-16 | info | open | PLAN-08 #12 | InMemoryKeyMaterialHandler.java:159 still creates the key on first request. |
| TB-17 | info | open | PLAN-08 #17 | The architecture guards are unchanged; TokenSignatureValidator.java:191 shows the missing level check. |
| TB-18 | info | open | PLAN-08 #19 | SessionDependencyDirectionTest.java:34 still holds the rules; session/architecture.adoc:807 cites it. |
| TB-19 | info | open | PLAN-08 #13 | token-sheriff-validation/src/test/resources/token/ still holds the key store and the left-over file. |
| TB-20 | info | fixed | — | 8696934d (#1115), PLAN-04 #29. Was: HttpJwksLoader.java:397, JwkKey.java:32 and Jwks.java:49 are unchanged. |
