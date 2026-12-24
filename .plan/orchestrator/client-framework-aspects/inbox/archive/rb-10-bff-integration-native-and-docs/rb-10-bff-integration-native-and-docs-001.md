envelope_version=1
sender_type=plan
sender_id=rb-10-bff-integration-native-and-docs
epic=client-framework-aspects
kind=landing
created=2026-12-24T02:21:34Z

```landing-facts
schema=landing-facts/1
plan_id=rb-10-bff-integration-native-and-docs
epic=client-framework-aspects
pr=#1042
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=high
plugin_version=0.1.2315
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
```

# Landing: PLAN-10 BFF integration tests, native proof and integrator's guide

Pull request #1042, merged through the merge queue as `d4856a4e`. Worktree removed, branch pruned
locally and on the remote, main checkout on `main` at the merge commit.

## Deliverables

1. **Integration-test wiring** — done. The integration-test module depends on `token-sheriff-bff-quarkus`
   (compile) and its deployment artifact (test). The `integration` realm has the client `bff-client`, the
   user `bff-user` and the groups `bff-readers` and `bff-auditors`, with an `acr.loa.map`. The test
   application has a protected resource, the four hook beans and a test-only probe.
2. **IT suite** — done. Eight `Bff*SpecIT` classes, 41 tests: login with return address, callback, cookie
   flags, identity; logout; back-channel logout from Keycloak; anti-CSRF refusals; the bounds of the
   pending-login store; session-info; one step-up into the same session; a token refresh.
3. **Native proof** — done. Local run at the merged head `f6cac132`: 209 integration tests, 0 failures,
   against the native distroless container; CI check `integration-tests / test` green on the pull request
   and in the merge queue.
4. **Integrator's guide** — done. `doc/bff/integrator-guide.adoc`, five SVG diagrams, the
   `sheriff.bff.*` reference `quarkus-config-doc.adoc` in the extension module, links from
   `doc/README.adoc`, the session README and its doc hub, `README.md`, `AGENTS.md`, the Quarkus parent
   README and doc hub and the integration-test README.
5. **ADR-0033 follow-up** — done. Dated 2026-12-24: the whole BFF suite joins the integration-test
   module, the modules stay out of the end-to-end list. Integration Tests workflow 5.8 to 7.4 minutes
   before (five runs of #1040), 8.4 minutes after (first run of #1042); Maven Build 8.4 to 9.6 before, 7.9
   after; End-to-End 4.4 to 5.0 before, 5.5 after. The longest workflow stays under ten minutes against
   the trigger of about 20.
6. **PLAN-20 defects** — done, with one limit of evidence named under Residue. (a) step-up sequence
   stores the start instant and shows the five-argument `verify`; (b) the threat model names the two
   clocks and both drift directions; (c) both `start-integration-app` executions pin
   `DOCKER_IMAGE_TAG=distroless` and `DOCKERFILE=Dockerfile.native.distroless`; (d) the start script names
   `-Pjfr` for a missing `jfr` image (seen in a run of the script).

## Hypotheses

- **"A full pending-login store answering 503" — false as written for the per-source bound.** A source at
  its own bound loses its oldest started login (`InMemoryPendingAuthorizationStore.evictOwnOldest`); only
  the total bound answers `503`. The total bound has a floor of 100 (`PendingAuthorizationLimits:68`).
  The test application runs with 100 in total, 2 per source and a lifetime of one minute and honours
  `X-Forwarded-For`; the IT fills the store from 49 sources and waits one lifetime.
- **"The configuration reference is generated with quarkus-config-doc, as the client extension has one" —
  false.** The repository has no generator; the client and validation references are hand-written, and
  the BFF keys are constants, not a `@ConfigMapping`. The reference is hand-written; `BffConfigReferenceTest`
  holds it to `BffRuntimeConfig.KNOWN_KEYS` (30 keys).
- **Runtime-client pattern of `BackChannelLogoutSpecIT`** — applies only in part: the application's client
  id is configuration, so `bff-client` is static in the realm file. `createBackChannelLogoutClient` is
  reused for the logout token of a foreign client, which the application must refuse.

## Findings

- With PAR, Keycloak answers the authorization address with a redirect of its own before the login form.
  A test browser has to follow the provider's internal redirects.
- The session-info `401` and `403` carry `about:blank` as problem type, not a type of the BFF.
- With the step-up switched on, a callback that belongs to no started login of the browser answers
  `401 no-session` and not `400`: it is taken as the return of a step-up. The guide says so; whether that
  answer is wanted is a question for the epic.
- A DPoP-bound session is not ended by its access token: it lives until its deadlines with the groups of
  its login. The guide and the reference say so.
- Quarkus names the list of trusted proxy addresses `quarkus.http.proxy.trusted-proxies`; `trusted-proxy`
  is the indexed mTLS form.
- The logout answers `204` also with a post-logout redirect URI configured, when no end-session address
  could be built. The revocation at logout is an attempt that the answer does not report.
- An allowance for clock skew at `max_age=0` makes the extension let a session younger than the allowance
  through without a prompt; an application check that asks for an authentication newer than the request
  then refuses it again. The guide warns of it.
- Executor 0.1.2315, lane 0.1.2316 at the start of the run (difference in the last number only).

## Decisions taken without asking

- Static `bff-client`, dedicated user and groups in the realm file.
- Keycloak trusts the test certificate and does not verify the host name for its back-channel logout call
  (`KC_TRUSTSTORE_PATHS`, `KC_TLS_HOSTNAME_VERIFIER=ANY`), test stack only.
- Protection of the test application by HTTP permissions; `quarkus.http.proxy.*` forwarding switched on in
  the test application, so that the capacity test has several source addresses.
- `KeycloakAdminSupport` and `BackChannelLogoutReceiver` made public and extended; no expectation of an
  existing IT changed.
- A test-only probe resource (`/bff-test/*`) that reads the session cookie from a header of its own.
- The guide's snippets are copied, with tag regions in the sources, because GitHub does not render
  `include::`.
- The test application's return-address policy refuses dot segments and their encoded forms (review
  finding).
- **Commits no reviewer saw:** `f6cac132` (review round 1 and the ADR-0033 follow-up). CodeRabbit reviewed
  `09c342d8` and acknowledged the replies; it posted no review of `f6cac132`. Sonar analysed it: 0 open,
  quality gate OK.

## Questions asked

None.

## Residue

- **Evidence for 6c is partial.** The exported `DOCKER_IMAGE_TAG=jfr` did not reach the Maven process,
  because the build server does not pass the caller's environment on. Seen: a run with a `jfr`-tagged image
  present started the distroless image. Not seen in a run: the pom's value winning over an exported one;
  that rests on exec-maven-plugin applying `environmentVariables` over the inherited environment.
- Nothing guards the guide's snippets against later drift: the comparison with the tagged regions was a
  script of this run, not a test of the build.
- No IT asks for `acr_values`; the suite asserts `acr=silver` after a password login and a step-up with
  `max_age=0` only.
- The skills `pm-dev-oci:oci-standards`, `plan-marshall:persona-implementer` and
  `pm-documents:ref-documentation` named by the spec were not loaded before the work.
- `review-gate` counted 0 review-body findings; the review body held 2 (logout revocation wording; the
  proxy key as architecture context of an inline finding). Both answered in a comment.
- The capacity IT costs about 65 s of every integration-test run.
- The first `verify -Ppre-commit` ended as `timeout` at 715 s in its last Javadoc step with no failed
  test; the retry with `--timeout 1500` took 606 s.
