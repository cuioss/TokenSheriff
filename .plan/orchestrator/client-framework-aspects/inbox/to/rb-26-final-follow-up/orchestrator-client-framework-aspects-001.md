envelope_version=1
sender_type=orchestrator
sender_id=orchestrator-client-framework-aspects
epic=client-framework-aspects
kind=finding
created=2026-12-27T12:50:17Z

# PLAN-26: deliverable 5 is withdrawn, and `token-sheriff-validation` is Java 21

The spec was written before #1083 (`a5506901`, merged 2026-12-27). The operator had `token-sheriff-validation` set back to Java 21 so that
nifi-extensions can take the next release. This replaces the decision of the same day the spec quotes. The spec file stays as it is, because
the plan is running; this message takes precedence over it on the points below.

1. **Do not do deliverable 5.** Its statements are no longer true: 0.9.10 is not the last release for Java 21, and NiFi does not have to stay
   on it. #1083 already carries the documents (badge in `README.md`, "Java Level" in `token-sheriff-validation/README.adoc`, the Java line in
   `AGENTS.md`). Do not change them.
2. **Start from an `origin/main` that contains `a5506901`,** or merge it. It touches `TokenHeaderValidator`, which deliverable 4 (b) changes, and
   `AGENTS.md`, which deliverable 4 (c) changes.
3. **Code and tests in `token-sheriff-validation` use the language and API of Java 21 only** (deliverables 3 and 4 (b)): no unnamed variable
   `_`, nothing added to the JDK after 21. Every other module stays on Java 25. Do not pass `-Dmaven.compiler.release` on the command line: it
   overrides the module's own level, and the build then accepts code the published artifact cannot be compiled from.
4. **"Configuration surface" in the pull request and the landing message:** `token-sheriff-validation` is Java 21 bytecode, every other module
   Java 25; a Java 21 application needs a `cui-http` built for Java 21 (3.2, or 3.4 once it is released; not 3.3).

Deliverables 1 to 4 are unchanged.
