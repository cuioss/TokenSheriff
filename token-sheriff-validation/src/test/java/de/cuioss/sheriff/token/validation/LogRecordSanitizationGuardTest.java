/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.validation.LogRecordSanitizationGuardSupport.ScannedCall;
import de.cuioss.sheriff.token.validation.domain.token.SignatureVerifiedToken;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Keeps untrusted text out of this module's log lines unless it passed the commons-layer sanitiser
 * (ADR-0022: untrusted text is neutralised by the one {@code ErrorTextSanitizer} utility).
 * <p>
 * Key ids, algorithm names, issuers, audiences and client ids arrive in tokens and JWKS documents,
 * error texts arrive from a key server, and a parser's exception message quotes the input it rejected.
 * Written raw into a log line, any of them can carry CR/LF and forge further lines (CWE-117).
 * <p>
 * <strong>What is scanned.</strong> Every {@code LOGGER.trace/debug/info/warn/error(...)} call in the
 * module's {@code src/main/java}, as source text, and every call of a method listed in
 * {@link #FORWARDERS}, which hands its arguments on to such a call.
 * <p>
 * <strong>The rule.</strong> The guard does not decide by name what remote text is. Every argument
 * must be safe by its shape (a literal, a number, a constant, a length, a class name, one whole
 * {@code sanitize...(...)} call or a local variable assigned only from such calls), or its site
 * stands in {@link #EXEMPT} with the reason why the value is not remote text. So a new call site
 * with a raw value fails until somebody sanitises the value or states the reason.
 * <p>
 * Four further forms are findings: {@code sanitize(a) + b}, where the call does not span the
 * argument; a first argument that is no template, which is an exception (the appender prints its
 * message raw beside the stack trace) or a record handed on by a caller; arguments handed on as an
 * array, which show as one raw identifier; and a call the scanner cannot parse.
 * <p>
 * An exemption is keyed by {@code file#method:argument}. One that no longer matches a site fails the
 * stale leg.
 */
@DisplayName("Untrusted text reaches a log line only through the sanitiser")
class LogRecordSanitizationGuardTest {

    private static final String CONFIGURED = "configured by the application, not read from a token or a server";
    private static final String NUMBER_OR_ENUM = "a number, a duration, a boolean or an enum value";
    private static final String FORWARDED = "handed on by a method listed in FORWARDERS, whose callers are scanned";
    private static final String MATCHED = "logged only after it was found equal to a configured value";
    private static final String LIBRARY_TEXT = "a name or label the library defines itself";

    /**
     * Sites whose argument is not safe by its shape and not remote text, each with its reason. Keyed
     * by {@code file-name#method:normalised-argument}.
     */
    private static final Map<String, String> EXEMPT = Map.ofEntries(
            Map.entry("AccessTokenCache.java#AccessTokenCache:config.getEvictionIntervalSeconds()",
                    NUMBER_OR_ENUM),
            Map.entry("AccessTokenCache.java#AccessTokenCache:this.maxSize",
                    NUMBER_OR_ENUM),
            Map.entry("AccessTokenCache.java#enforceSize:evicted",
                    NUMBER_OR_ENUM),
            Map.entry("AccessTokenRequiredClaimsValidator.java#validateRequiredClaims:missingClaims",
                    "a subset of the configured required claim names"),
            Map.entry("AudienceValidator.java#handleMissingAudience:expectedAudience",
                    CONFIGURED),
            Map.entry("AudienceValidator.java#isAzpClaimMatchingExpectedAudience:azp",
                    MATCHED),
            Map.entry("AudienceValidator.java#validateAudienceClaim:expectedAudience",
                    CONFIGURED),
            Map.entry("AudienceValidator.java#validateStringAudience:expectedAudience",
                    CONFIGURED),
            Map.entry("AudienceValidator.java#validateStringAudience:singleAudience",
                    MATCHED),
            Map.entry("AudienceValidator.java#validateStringListAudience:audience",
                    MATCHED),
            Map.entry("AudienceValidator.java#validateStringListAudience:expectedAudience",
                    CONFIGURED),
            Map.entry("AuthorizedPartyValidator.java#validateAuthorizedParty:azp",
                    MATCHED),
            Map.entry("AuthorizedPartyValidator.java#validateAuthorizedParty:clientId",
                    MATCHED),
            Map.entry("AuthorizedPartyValidator.java#validateAuthorizedParty:expectedClientId",
                    CONFIGURED),
            Map.entry("CollectionClaimHandler.java#providesValues:expectedValues",
                    "the values the calling application asks for, not those of the token"),
            Map.entry("CollectionClaimHandler.java#providesValues:result",
                    NUMBER_OR_ENUM),
            Map.entry("DpopProofValidator.java#rejectWith:logRecord (first argument is no template: an exception or a record handed on)",
                    "a record handed on by the callers of rejectWith; the message is sanitised in that method"),
            Map.entry("DpopProofValidator.java#validateDpopProofHeaderAndSignature:computedThumbprint",
                    "the Base64URL thumbprint the library computes itself"),
            Map.entry("DpopReplayProtection.java#evictExpired:removed",
                    NUMBER_OR_ENUM),
            Map.entry("DpopReplayProtection.java#evictOldest:evicted",
                    NUMBER_OR_ENUM),
            Map.entry("DpopReplayProtection.java#evictOldest:overflow",
                    NUMBER_OR_ENUM),
            Map.entry("DpopSchemeRule.java#refuse:reason",
                    FORWARDED),
            Map.entry("ExpirationValidator.java#rejectBlankClaim:claimName.getName()",
                    LIBRARY_TEXT),
            Map.entry("ExpirationValidator.java#validateIssuedAtNotInFuture:context.getClockSkewSeconds()",
                    NUMBER_OR_ENUM),
            Map.entry("ExpirationValidator.java#validateNotBefore:context.getClockSkewSeconds()",
                    NUMBER_OR_ENUM),
            Map.entry("ExpirationValidator.java#validateNotExpired:token.getTokenType()",
                    NUMBER_OR_ENUM),
            Map.entry("HttpJwksLoader.java#commitKeySet:installedKeyIds",
                    "a list whose entries are mapped through ErrorTextSanitizer::sanitize where it is built"),
            Map.entry("HttpJwksLoader.java#degradeIfStale:lastLoad",
                    NUMBER_OR_ENUM),
            Map.entry("HttpJwksLoader.java#degradeIfStale:maxStaleness.get()",
                    NUMBER_OR_ENUM),
            Map.entry("HttpJwksLoader.java#discardUnknownKidFetch:reason",
                    "one of the fixed reason constants of the loader"),
            Map.entry("HttpJwksLoader.java#handleAdapterResolutionFailure:errorDetail",
                    "one of two string literals"),
            Map.entry("HttpJwksLoader.java#initJWKSLoader:status.get()",
                    NUMBER_OR_ENUM),
            Map.entry("HttpJwksLoader.java#resolveIssuer:configuredIssuer",
                    CONFIGURED),
            Map.entry("HttpJwksLoader.java#startBackgroundRefresh:config.getRefreshIntervalSeconds()",
                    NUMBER_OR_ENUM),
            Map.entry("HttpJwksLoaderConfig.java#build:uri.toString()",
                    "the JWKS URI the application configured; an advertised URI is logged by getHttpHandler, host only"),
            Map.entry("IssuerConfig.java#build:issuerIdentifier != null ? issuerIdentifier : \" \"",
                    CONFIGURED),
            Map.entry("IssuerConfig.java#build:clockSkewSeconds",
                    NUMBER_OR_ENUM),
            Map.entry("IssuerConfig.java#validateAudienceConfiguration:configuredIssuer",
                    CONFIGURED),
            Map.entry("IssuerConfig.java#warnOfRelaxedChecks:allowedHosts",
                    CONFIGURED),
            Map.entry("IssuerConfig.java#validateAudienceConfiguration:shared",
                    CONFIGURED),
            Map.entry("IssuerConfig.java#warnOfKindWithoutAudience:configuredIssuer",
                    CONFIGURED),
            Map.entry("IssuerConfigCache.java#IssuerConfigCache:config",
                    CONFIGURED),
            Map.entry("IssuerConfigCache.java#IssuerConfigCache:issuer",
                    CONFIGURED),
            Map.entry("IssuerConfigCache.java#IssuerConfigCache:status",
                    NUMBER_OR_ENUM),
            Map.entry("IssuerConfigCache.java#IssuerConfigCache:totalCount",
                    NUMBER_OR_ENUM),
            Map.entry("IssuerConfigCache.java#awaitLoadingConfig:issuer",
                    MATCHED),
            Map.entry("IssuerConfigCache.java#getCachedConfig:issuer",
                    MATCHED),
            Map.entry("IssuerConfigCache.java#resolveConfig:issuer",
                    MATCHED),
            Map.entry("JWKSKeyLoader.java#loadJwksFromFile:filePath",
                    CONFIGURED),
            Map.entry("JweDecryptor.java#report:logArgs",
                    FORWARDED),
            Map.entry("JweDecryptor.java#report:logRecord (first argument is no template: an exception or a record handed on)",
                    FORWARDED),
            Map.entry("JweDecryptor.java#unwrapRsaCek:e (first argument is no template: an exception or a record handed on)",
                    "the exception of the JCA key unwrap at DEBUG; its message is the provider's and quotes no token text"),
            Map.entry("JwksHttpContentConverter.java#convertString:overLimitMessage",
                    "fixed text with the configured size limit"),
            Map.entry("JwksLoaderFactory.java#createFileLoader:filePath",
                    CONFIGURED),
            Map.entry("JwksParser.java#validateContentSize:actualSize",
                    NUMBER_OR_ENUM),
            Map.entry("JwksParser.java#validateContentSize:upperLimit",
                    NUMBER_OR_ENUM),
            Map.entry("KeyProcessor.java#processEcKey:\" \".formatted( sanitize(alg), sanitize(jwk.crv()), curveAlgorithm)",
                    "alg and crv are sanitised; curveAlgorithm is the library's algorithm name for the validated curve"),
            Map.entry("KeycloakDefaultGroupsMapper.java#map:claimName",
                    "the claim name the mapper is registered for by the application"),
            Map.entry("KeycloakDefaultRolesMapper.java#map:claimName",
                    "the claim name the mapper is registered for by the application"),
            Map.entry("LogoutEventValidator.java#validateNoLogoutEvent:expected",
                    LIBRARY_TEXT),
            Map.entry("MandatoryClaimsValidator.java#collectMissingClaims:claimName",
                    LIBRARY_TEXT),
            Map.entry("MandatoryClaimsValidator.java#handleMissingClaims:missingClaims",
                    LIBRARY_TEXT),
            Map.entry("MandatoryClaimsValidator.java#validateMandatoryClaims:mandatoryNames",
                    LIBRARY_TEXT),
            Map.entry("MandatoryClaimsValidator.java#validateMandatoryClaims:tokenContent.getTokenType()",
                    NUMBER_OR_ENUM),
            Map.entry("NonValidatingJwtParser.java#decodeBase64UrlPart:config.getMaxPayloadSize()",
                    NUMBER_OR_ENUM),
            Map.entry("NonValidatingJwtParser.java#decodeInternal:e (first argument is no template: an exception or a record handed on)",
                    "the IllegalArgumentException of the Base64 decoder, which names a character code or a length and never the text"),
            Map.entry("NonValidatingJwtParser.java#decodeInternal:sizeLimit",
                    NUMBER_OR_ENUM),
            Map.entry("NonValidatingJwtParser.java#handleJweToken:config.getMaxTokenSize()",
                    NUMBER_OR_ENUM),
            Map.entry("NonValidatingJwtParser.java#rejectAccounted:warning (first argument is no template: an exception or a record handed on)",
                    FORWARDED),
            Map.entry("NonValidatingJwtParser.java#rejectAccounted:warningArgs",
                    FORWARDED),
            Map.entry("NonValidatingJwtParser.java#rejectInvalidFormat:detail",
                    FORWARDED),
            Map.entry("NonValidatingJwtParser.java#rejectStructuralBounds:reason",
                    "built by the parser from a bound and a count; no text of the token"),
            Map.entry("SignatureTemplateManager.java#SignatureTemplateManager:jdkAlgorithm",
                    LIBRARY_TEXT),
            Map.entry("SignatureTemplateManager.java#SignatureTemplateManager:provider.getName()",
                    "the name of a JCA provider installed in this JVM"),
            Map.entry("SignatureTemplateManager.java#createSignatureTemplate:jdkAlgorithm",
                    LIBRARY_TEXT),
            Map.entry("TokenClaimValidator.java#validate:token.getTokenType()",
                    NUMBER_OR_ENUM),
            Map.entry("TokenHeaderValidator.java#tokenTypeMismatch:expected",
                    "the configured token type or the label of the requested kind of token"),
            Map.entry("TokenHeaderValidator.java#validateTokenType:kind.label",
                    LIBRARY_TEXT),
            Map.entry("TokenStringValidator.java#validate:limit",
                    NUMBER_OR_ENUM),
            Map.entry("TokenValidator.java#TokenValidator:\" \".formatted(enabledIssuerConfigs.size(), enabledIssuerConfigs.stream().map(IssuerConfig::getIssuerIdentifier).toList())",
                    CONFIGURED),
            Map.entry("TokenValidator.java#TokenValidator:cacheConfig.getEvictionIntervalSeconds()",
                    NUMBER_OR_ENUM),
            Map.entry("TokenValidator.java#TokenValidator:cacheConfig.getMaxSize()",
                    NUMBER_OR_ENUM),
            Map.entry("TokenValidator.java#TokenValidator:issuerIdentifier",
                    CONFIGURED),
            Map.entry("TokenValidator.java#TokenValidator:jweDecryptionConfig.getKeyCount()",
                    NUMBER_OR_ENUM),
            Map.entry("TokenValidator.java#TokenValidator:parserConfig",
                    CONFIGURED),
            Map.entry("TokenValidator.java#closeJwksLoaders:e (first argument is no template: an exception or a record handed on)",
                    "the exception of closing a key loader at DEBUG; it reports a local resource, no remote text"),
            Map.entry("TokenValidator.java#createDpopValidators:issuerConfig.getIssuerIdentifier()",
                    CONFIGURED),
            Map.entry("WellKnownConfig.java#build:httpHandler.getUri().toString()",
                    "the discovery URL the application configured"),
            Map.entry("WellKnownConfigurationConverter.java#convert:invalidConfigurationDetail",
                    "fixed text followed by a message that is sanitised where the text is built"),
            Map.entry("WellKnownConfigurationConverter.java#convert:overLimitMessage",
                    "fixed text with the configured size limit"),
            Map.entry("WellKnownConfigurationConverter.java#convert:unexpectedTypeDetail",
                    "fixed text with a simple class name"));

    /**
     * Methods that hand their arguments on to a logger call: the calls of each are scanned like
     * logger calls, for the arguments that reach the log line.
     *
     * @param fileName         the file that declares and calls the method
     * @param call             the start of a call, ending with the opening parenthesis
     * @param firstLogArgument index of the first argument that reaches the log line
     * @param logArguments     how many arguments reach it; {@code -1} for all that follow
     */
    private record Forwarder(String fileName, Pattern call, int firstLogArgument, int logArguments) {
    }

    private static final List<Forwarder> FORWARDERS = List.of(
            new Forwarder("JweDecryptor.java", Pattern.compile("\\breporter\\s*\\.\\s*report\\s*\\("), 2, -1),
            new Forwarder("NonValidatingJwtParser.java", Pattern.compile("(?<!TokenValidationException )\\brejectAccounted\\s*\\("), 5, -1),
            new Forwarder("NonValidatingJwtParser.java", Pattern.compile("(?<!TokenValidationException )\\brejectInvalidFormat\\s*\\("), 0, 1),
            new Forwarder("DpopSchemeRule.java", Pattern.compile("(?<!void )\\brefuse\\s*\\("), 0, 1));

    private static final Pattern LOGGER_CALL =
            Pattern.compile("\\bLOGGER\\s*\\.\\s*(trace|debug|info|warn|error)\\s*\\(");

    private static final Path MAIN_SOURCES = Path.of("src", "main", "java");

    private static List<ScannedCall> loggerCalls;
    private static List<String> findings;
    private static Set<String> exemptionCandidates;

    @BeforeAll
    static void scanLoggerCalls() throws IOException {
        assertTrue(Files.isDirectory(MAIN_SOURCES), "main sources not found at " + MAIN_SOURCES.toAbsolutePath());
        loggerCalls = new ArrayList<>();
        findings = new ArrayList<>();
        exemptionCandidates = new HashSet<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                String fileName = file.getFileName().toString();
                String source = Files.readString(file);
                List<ScannedCall> scanned = LogRecordSanitizationGuardSupport.calls(fileName, source, LOGGER_CALL);
                loggerCalls.addAll(scanned);
                for (ScannedCall call : scanned) {
                    collect(call, loggerCallFindings(call));
                }
                for (Forwarder forwarder : FORWARDERS) {
                    if (forwarder.fileName().equals(fileName)) {
                        for (ScannedCall call : LogRecordSanitizationGuardSupport.calls(fileName, source,
                                forwarder.call())) {
                            collect(call, argumentFindings(call, forwarder.firstLogArgument(), forwarder.logArguments()));
                        }
                    }
                }
            }
        }
    }

    private static void collect(ScannedCall call, List<String> callFindings) {
        for (String finding : callFindings) {
            exemptionCandidates.add(call.key(finding));
            if (!EXEMPT.containsKey(call.key(finding))) {
                findings.add(call.location() + " [" + call.key(finding) + "]");
            }
        }
    }

    @Test
    @DisplayName("the scan finds logger calls, forwarder calls and sanitised arguments in them")
    void shouldScanANonEmptyUniverse() {
        assertTrue(loggerCalls.size() > 200, "only " + loggerCalls.size() + " logger calls found under "
                + MAIN_SOURCES.toAbsolutePath() + ": the detector stopped matching");
        assertTrue(loggerCalls.stream().anyMatch(call -> "KeyProcessor.java".equals(call.fileName())),
                "positive control: KeyProcessor logs remote key data and must be among the scanned calls");
        assertTrue(loggerCalls.stream().flatMap(call -> call.arguments().stream())
                        .anyMatch(argument -> argument.contains("sanitize")),
                "the scan found no sanitised argument at all, so its silence proves nothing");
        for (Forwarder forwarder : FORWARDERS) {
            assertTrue(Files.exists(sourceOf(forwarder.fileName())), "forwarder file is gone: " + forwarder);
        }
    }

    @Test
    @DisplayName("every argument of a logger call is safe by its shape, sanitised or exempt with a reason")
    void shouldRejectUnsanitisedArguments() {
        assertTrue(findings.isEmpty(), "Logger calls render a value nobody sanitised: " + findings
                + ". Wrap the value in ErrorTextSanitizer.sanitize(...) (ADR-0022) and pass no exception"
                + " object whose message is the rejected input. A value that is no remote text belongs in"
                + " EXEMPT, under the key in brackets, with its reason.");
    }

    @Test
    @DisplayName("no exemption has outlived the site it excuses, and each has a reason")
    void shouldRejectAStaleExemption() {
        List<String> stale = EXEMPT.keySet().stream().filter(key -> !exemptionCandidates.contains(key)).sorted()
                .toList();
        assertTrue(stale.isEmpty(), "EXEMPT entries that match no logger argument: " + stale);
        assertTrue(EXEMPT.values().stream().noneMatch(String::isBlank), "an EXEMPT entry has no reason");
    }

    @Test
    @DisplayName("every forwarder pattern matches a call, so a renamed method cannot leave the guard")
    void shouldFindACallOfEveryForwarder() throws Exception {
        for (Forwarder forwarder : FORWARDERS) {
            String source = Files.readString(sourceOf(forwarder.fileName()));
            assertFalse(LogRecordSanitizationGuardSupport.calls(forwarder.fileName(), source, forwarder.call())
                    .isEmpty(), "no call matches " + forwarder);
        }
    }

    @Test
    @DisplayName("a forwarder is found with and without a keyword before its call, and its declaration is no call")
    void shouldFindAForwarderCallWithoutThrow() {
        String source = """
                class Sample {
                    void m(String[] parts) {
                        rejectInvalidFormat(parts[0], true, true);
                        throw rejectInvalidFormat(parts[1], true, true);
                        rejectAccounted(TYPE, MESSAGE, true, true, RECORD, parts[0]);
                        throw rejectAccounted(TYPE, MESSAGE, true, true, RECORD, parts[1]);
                    }
                    private TokenValidationException rejectInvalidFormat(Object detail, boolean log, boolean track) {
                    }
                    private TokenValidationException rejectAccounted(EventType type, String message, boolean log,
                            boolean track, LogRecord logRecord, Object... logArgs) {
                    }
                }
                """;
        for (Forwarder forwarder : FORWARDERS.subList(1, 3)) {
            List<ScannedCall> found =
                    LogRecordSanitizationGuardSupport.calls("Sample.java", source, forwarder.call());

            assertEquals(List.of(List.of("parts[0]"), List.of("parts[1]")),
                    found.stream().map(call -> argumentFindings(call, forwarder.firstLogArgument(),
                            forwarder.logArguments())).toList(),
                    "both calls and not the declaration, for " + forwarder);
        }
    }

    private static final String SYNTHETIC_SOURCE = """
            class Sample {
                void m(JwkKey jwk, Exception e, String kid) {
                    LOGGER.warn(WARN.A, kid);
                    LOGGER.warn(WARN.B, ErrorTextSanitizer.sanitize(kid, '?', 64, "..."));
                    LOGGER.debug("Parsed %s with %s", jwk.alg(), keys.size());
                    LOGGER.warn(WARN.D, "kid in a literal is not an argument", keyIds.length, kid.length());
                    // LOGGER.warn(WARN.E, kid); in a comment is not a call
                    LOGGER.warn(WARN.F, EXPECTED, issuer, azp, clientId, audienceList);
                    LOGGER.error(ERROR.G, result.getErrorMessage().orElse("none"));
                    String sanitizedKid = ErrorTextSanitizer.sanitize(kid);
                    LOGGER.warn(JWTValidationLogMessages.WARN.H, sanitizedKid, 5, Kind.ACCESS, e.getClass().getName());
                    LOGGER.warn(WARN.I, kid == null ? ABSENT : ErrorTextSanitizer.sanitize(kid));
                    LOGGER.warn(WARN.J, kid == null ? ABSENT : kid);
                    LOGGER.warn(WARN.K, "%s of %s".formatted(sanitize(kid), keys.size()));
                    LOGGER.warn(WARN.M, loggableIssuer(), rawIssuer(), ClaimName.AUDIENCE.getName(),
                            ErrorTextSanitizer.renderCauseChain(e));
                }
                private String loggableIssuer() {
                    return ErrorTextSanitizer.sanitize(issuer);
                }
                private String rawIssuer() {
                    return issuer;
                }
                void other(String kid) {
                    String mixed = ErrorTextSanitizer.sanitize(kid);
                    mixed = kid;
                    LOGGER.warn(WARN.L, mixed);
                }
                void joined(String kid, Exception e) {
                    LOGGER.warn(WARN.N, kid + keyIds.length, kid + e.getClass().getName());
                    String grown = ErrorTextSanitizer.sanitize(kid);
                    grown += kid;
                    LOGGER.warn(WARN.O, grown);
                }
                void elsewhere(String sanitizedKid) {
                    LOGGER.warn(WARN.P, sanitizedKid);
                }
                void shadowed(String raw) {
                    {
                        String field = ErrorTextSanitizer.sanitize(raw);
                    }
                    LOGGER.warn(WARN.Q, field);
                    String late = raw;
                    if (raw != null) {
                        late = ErrorTextSanitizer.sanitize(raw);
                        LOGGER.warn(WARN.R, late);
                    }
                    String after;
                    LOGGER.warn(WARN.S, after);
                    after = ErrorTextSanitizer.sanitize(raw);
                }
                void qualified(String name) {
                    this.name = ErrorTextSanitizer.sanitize(name);
                    LOGGER.warn(WARN.T, name);
                }
                void conditional(String maybe, String braced, boolean flag) {
                    if (flag) maybe = ErrorTextSanitizer.sanitize(maybe);
                    if (flag) {
                        braced = ErrorTextSanitizer.sanitize(braced);
                    }
                    LOGGER.warn(WARN.U, maybe, braced, twice());
                }
                private String twice() {
                    return ErrorTextSanitizer.sanitize(issuer);
                }
                static class Inner {
                    private String twice() {
                        return issuer;
                    }
                }
                void loop(String first, List<String> rest) {
                    String current = ErrorTextSanitizer.sanitize(first);
                    for (String next : rest) {
                        LOGGER.warn(WARN.V, current);
                        current = next;
                    }
                }
                void shapes(String kid, String raw, boolean flag) {
                    if (flag) skip(); else kid = ErrorTextSanitizer.sanitize(kid);
                    List<String> ids = sanitizeAll(keys);
                    ids.add(raw);
                    for (String header = ErrorTextSanitizer.sanitize(raw); more(); ) { work(); }
                    String KID = raw;
                    LOGGER.warn(WARN.W, kid, ids, header, KID);
                }
                void mutable(List<String> keys, String raw) {
                    List<String> ids = sanitizeAll(keys);
                    for (String key : keys) {
                        LOGGER.warn(WARN.Z, ids);
                        ids.add(raw);
                    }
                    List<String> aliased = sanitizeAll(keys);
                    List<String> alias = aliased;
                    alias.add(raw);
                    var inferred = ErrorTextSanitizer.sanitize(raw);
                    LOGGER.warn(WARN.AA, aliased, inferred);
                }
                void annotated(@Named("a") String s) {
                    LOGGER.warn(WARN.X, s);
                    keys.forEach(key -> {
                        String inLambda = ErrorTextSanitizer.sanitize(key);
                        LOGGER.warn(WARN.Y, inLambda);
                    });
                }
            }
            """;

    private static List<ScannedCall> syntheticCalls() {
        return LogRecordSanitizationGuardSupport.calls("Sample.java", SYNTHETIC_SOURCE, LOGGER_CALL);
    }

    @Test
    @DisplayName("the classifier tells sanitised, raw and exempt-worthy arguments apart")
    void shouldClassifySyntheticCalls() {
        List<ScannedCall> synthetic = syntheticCalls();

        assertEquals(26, synthetic.size(), "the commented call must not be scanned: " + synthetic);
        assertEquals(List.of("kid"), loggerCallFindings(synthetic.getFirst()));
        assertEquals("Sample.java#m:kid", synthetic.getFirst().key("kid"));
        assertEquals(List.of(), loggerCallFindings(synthetic.get(1)));
        assertEquals(List.of("jwk.alg()"), loggerCallFindings(synthetic.get(2)));
        assertEquals(List.of(), loggerCallFindings(synthetic.get(3)));
        assertEquals(List.of("issuer", "azp", "clientId", "audienceList"), loggerCallFindings(synthetic.get(4)),
                "names the former list of remote names did not hold are findings too");
        assertEquals(List.of("result.getErrorMessage().orElse(\" \")"), loggerCallFindings(synthetic.get(5)),
                "the error text of a server is a finding (the literal is blanked by the scanner)");
        assertEquals(List.of(), loggerCallFindings(synthetic.get(6)),
                "a local assigned from the sanitiser, a number, a constant and a class name are safe");
        assertEquals(List.of(), loggerCallFindings(synthetic.get(7)), "a conditional of two safe branches is safe");
        assertEquals(List.of("kid == null ? ABSENT : kid"), loggerCallFindings(synthetic.get(8)));
        assertEquals(List.of(), loggerCallFindings(synthetic.get(9)), "a formatted literal of safe arguments is safe");
        assertEquals(List.of("rawIssuer()"), loggerCallFindings(synthetic.get(10)),
                "an accessor is safe only when it returns one sanitiser call; the name of a constant and"
                        + " a rendered cause chain are safe");
        assertEquals(List.of("kid + keyIds.length", "kid + e.getClass().getName()"),
                loggerCallFindings(synthetic.get(12)), "a raw value joined with a length or a class name");
        assertEquals(List.of("maybe", "braced", "twice()"), loggerCallFindings(synthetic.get(19)),
                "an assignment under a condition, with or without braces, and an accessor that is"
                        + " declared twice in the file");
    }

    @Test
    @DisplayName("a local is safe only as one declaration from the sanitiser that nothing else writes")
    void shouldAcceptALocalOnlyAsOneDeclaration() {
        List<ScannedCall> synthetic = syntheticCalls();

        assertEquals(List.of("mixed"), loggerCallFindings(synthetic.get(11)),
                "a local that is also assigned a raw value is not safe");
        assertEquals("Sample.java#other:mixed", synthetic.get(11).key("mixed"));
        assertEquals(List.of("grown"), loggerCallFindings(synthetic.get(13)),
                "a local that a compound assignment adds a raw value to");
        assertEquals(List.of("sanitizedKid"), loggerCallFindings(synthetic.get(14)),
                "a parameter is not safe because another method assigns a local of its name");
        assertEquals(List.of("field"), loggerCallFindings(synthetic.get(15)),
                "a local of a block that has ended says nothing about the name the call sees");
        assertEquals(List.of("late"), loggerCallFindings(synthetic.get(16)),
                "a local that was assigned a raw value before is not safe");
        assertEquals(List.of("after"), loggerCallFindings(synthetic.get(17)),
                "an assignment after the call does not count");
        assertEquals(List.of("name"), loggerCallFindings(synthetic.get(18)),
                "an assignment to a field of the same name says nothing about the parameter");
        assertEquals(List.of("current"), loggerCallFindings(synthetic.get(20)),
                "a write after the call reaches it in the next round of a loop");
        assertEquals(List.of("kid", "ids", "header", "KID"), loggerCallFindings(synthetic.get(21)),
                "an assignment after else, a result that is added to, a local of a for head and a"
                        + " local in capitals");
        assertEquals(List.of("ids"), loggerCallFindings(synthetic.get(22)),
                "a list from a sanitiser that is added to after the call, in a loop");
        assertEquals(List.of("aliased", "inferred"), loggerCallFindings(synthetic.get(23)),
                "a list that an alias adds to, and a local whose type is not written out as String");
        assertEquals(List.of("s"), loggerCallFindings(synthetic.get(24)), "a parameter is a finding");
        assertEquals("Sample.java#annotated:s", synthetic.get(24).key("s"),
                "a parameter annotation with an argument does not hide the head of its method");
        assertEquals(List.of(), loggerCallFindings(synthetic.get(25)),
                "a local declared in the body of a lambda is safe as in any other block");
    }

    @Test
    @DisplayName("the four blind spots of the former guard are findings")
    void shouldReportTheFormerBlindSpots() {
        String source = """
                class Sample {
                    void m(Exception e, String kid, LogRecord logRecord, Object... logArgs) {
                        LOGGER.warn(WARN.A, ErrorTextSanitizer.sanitize(kid) + kid);
                        LOGGER.warn(e, WARN.B, ErrorTextSanitizer.sanitize(kid));
                        LOGGER.warn(logRecord, logArgs);
                        LOGGER.warn(WARN.C, describe(kid);
                    }
                }
                """;
        List<ScannedCall> synthetic = LogRecordSanitizationGuardSupport.calls("Sample.java", source, LOGGER_CALL);

        assertEquals(4, synthetic.size());
        assertEquals(List.of("ErrorTextSanitizer.sanitize(kid) + kid"), loggerCallFindings(synthetic.getFirst()),
                "a sanitised value joined with a raw one");
        assertEquals(List.of("e (first argument is no template: an exception or a record handed on)"),
                loggerCallFindings(synthetic.get(1)), "an exception as first argument");
        assertEquals(List.of("logRecord (first argument is no template: an exception or a record handed on)",
                "logArgs"), loggerCallFindings(synthetic.get(2)), "arguments handed on as an array");
        assertEquals(List.of(LogRecordSanitizationGuardSupport.UNPARSABLE), loggerCallFindings(synthetic.get(3)),
                "a call without its closing parenthesis");
    }

    @Test
    @DisplayName("SignatureVerifiedToken.toString renders no typ header value")
    void shouldKeepTypHeaderOutOfSignatureVerifiedTokenToString() {
        String forgedTyp = "logout+jwt\r\nFORGED-LOG-LINE";
        var token = new SignatureVerifiedToken(Map.of(), Map.of(), Set.of(), forgedTyp, "raw.token.value");

        String rendered = token.toString();

        assertEquals(Optional.of(forgedTyp), token.getTypHeader(), "positive control: the header is carried");
        assertFalse(rendered.contains("FORGED-LOG-LINE"), () -> "toString rendered the typ header: " + rendered);
        assertFalse(rendered.contains("logout+jwt"), () -> "toString rendered the typ header: " + rendered);
    }

    private static Path sourceOf(String fileName) {
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            return files.filter(f -> f.getFileName().toString().equals(fileName)).findFirst()
                    .orElse(MAIN_SOURCES.resolve(fileName));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The findings of one logger call: its first argument when that is no template, and every
     * argument after the template that is not safe by its shape.
     */
    private static List<String> loggerCallFindings(ScannedCall call) {
        if (call.unparsable() || call.arguments().isEmpty()) {
            return call.arguments();
        }
        List<String> found = new ArrayList<>();
        int template = 0;
        if (!LogRecordSanitizationGuardSupport.isTemplate(call.arguments().getFirst())) {
            found.add(call.arguments().getFirst()
                    + " (first argument is no template: an exception or a record handed on)");
            template = call.arguments().size() > 1
                    && LogRecordSanitizationGuardSupport.isTemplate(call.arguments().get(1)) ? 1 : 0;
        }
        found.addAll(argumentFindings(call, template + 1, -1));
        return found;
    }

    private static List<String> argumentFindings(ScannedCall call, int from, int count) {
        if (call.unparsable()) {
            return call.arguments();
        }
        return call.arguments().stream().skip(from).limit(count < 0 ? Long.MAX_VALUE : count)
                .filter(argument -> !LogRecordSanitizationGuardSupport.isSafeByShape(argument, call.code(), call.scope()))
                .toList();
    }
}
