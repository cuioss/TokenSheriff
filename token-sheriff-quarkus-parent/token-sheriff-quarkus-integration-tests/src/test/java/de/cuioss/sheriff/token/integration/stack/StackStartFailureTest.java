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
package de.cuioss.sheriff.token.integration.stack;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A start of the integration stack that fails after the containers are up, run against a {@code docker}
 * and a {@code curl} command that answer from files. Two things are checked: the last lines name the host
 * port when the container is healthy and the port gives no answer, and the provider in every other case;
 * and the start removes the containers it created, and no others.
 */
@DisplayName("A failed start of the integration stack")
@EnabledOnOs({OS.LINUX, OS.MAC})
class StackStartFailureTest {

    private static final Path MODULE = Path.of("").toAbsolutePath();
    private static final String START = "start-integration-container.sh";
    private static final String KEYCLOAK = "keycloak";
    private static final String APPLICATION = "token-sheriff-integration-tests";
    private static final String KEYCLOAK_URL = "https://localhost:1090/health/ready";
    private static final String DEX_URL = "https://localhost:2556/dex/.well-known/openid-configuration";
    private static final String NO_ANSWER = "000";
    private static final String PORT_FORWARDING = "The cause is the port forwarding of this machine";

    /**
     * Lists the image of the application; answers the three {@code docker ps} questions of the script from
     * the files {@code owners}, {@code services-before} and, once {@code up} was called,
     * {@code services-after}; {@code inspect} from {@code state-<id>} and {@code logs} from
     * {@code log-<id>}. The id of the container of a service is {@code id-<service>}.
     */
    private static final String DOCKER = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            services="$here/services-before"
            if grep -q " up " "$here/calls"; then
                services="$here/services-after"
            fi
            echo "$*" >> "$here/calls"
            case "$1" in
                images)
                    echo "token-sheriff-integration-tests:distroless"
                    ;;
                ps)
                    if [[ "$*" == *"com.docker.compose.project="* ]]; then
                        cat "$here/owners"
                    elif [[ "$*" == *"-aq"* ]]; then
                        all="$*"
                        service="${all##*com.docker.compose.service=}"
                        service="${service%% *}"
                        if grep -Fxq "$service" "$services"; then
                            echo "id-$service"
                        fi
                    elif [[ "$*" == *'.Label "com.docker.compose.service"'* ]]; then
                        cat "$services"
                    fi
                    ;;
                inspect)
                    cat "$here/state-${!#}" 2>/dev/null
                    ;;
                logs)
                    cat "$here/log-$2" 2>/dev/null
                    ;;
            esac
            exit 0
            """;

    /**
     * Answers the question for the HTTP status from the file {@code http-code}, and succeeds for the URLs in
     * the file {@code answering} only.
     */
    private static final String CURL = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            if [[ "$*" == *"%{http_code}"* ]]; then
                cat "$here/http-code"
                exit 0
            fi
            grep -Fxq "${!#}" "$here/answering"
            """;

    /** The waits of the script poll once a second: the tests do not wait for them. */
    private static final String SLEEP = """
            #!/bin/bash
            exit 0
            """;

    @TempDir
    private Path bin;

    @TempDir
    private Path logs;

    @BeforeEach
    void createCommands() throws IOException {
        for (Map.Entry<String, String> command : Map.of("docker", DOCKER, "curl", CURL, "sleep", SLEEP).entrySet()) {
            Path script = Files.writeString(bin.resolve(command.getKey()), command.getValue());
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        write("calls", "");
        write("owners", "");
        write("answering", "");
        write("http-code", NO_ANSWER);
        write("services-before", "");
        write("services-after", KEYCLOAK + "\n" + APPLICATION);
    }

    @ParameterizedTest(name = "container {0}, HTTP status {1}: port named {2}")
    @CsvSource({
            "healthy, 000, true",
            "healthy, 503, false",
            "starting, 000, false",
            "unhealthy, 000, false",
            "exited, 000, false"})
    @DisplayName("Should name the host port only for a healthy Keycloak whose port gives no answer")
    void shouldTellTheHostPortFromKeycloak(String containerState, String httpCode, boolean portNamed)
            throws Exception {
        write("state-id-" + KEYCLOAK, containerState);
        write("http-code", httpCode);

        Run run = start(Map.of());

        assertAll("the wait for Keycloak",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertEquals(portNamed, run.output().contains(
                        "Error: host port 1090 did not answer within 2 seconds, while the container of Keycloak is healthy"),
                        run.output()),
                () -> assertEquals(portNamed, run.output().contains(PORT_FORWARDING), run.output()),
                () -> assertEquals(portNamed, run.output().contains("curl -k -m 6 " + KEYCLOAK_URL), run.output()),
                () -> assertEquals(portNamed, run.output().contains("AGENTS.md"), run.output()),
                () -> assertEquals(!portNamed, run.output().contains(
                        "Error: Keycloak failed to start within 2 seconds (container: %s, HTTP status of %s: %s)"
                                .formatted(containerState, KEYCLOAK_URL, httpCode)),
                        run.output()));
    }

    @Test
    @DisplayName("Should name Keycloak when it has no container")
    void shouldNameKeycloakWithoutContainer() throws Exception {
        write("services-after", APPLICATION);

        Run run = start(Map.of());

        assertAll("a Keycloak that was never created",
                () -> assertTrue(run.output().contains("Error: Keycloak failed to start within 2 seconds (container: missing,"),
                        run.output()),
                () -> assertFalse(run.output().contains(PORT_FORWARDING), run.output()));
    }

    @ParameterizedTest(name = "log of the application: \"{0}\": port named {1}")
    @CsvSource({
            "'token-sheriff 1.0 native started in 0.042s. Listening on: https://0.0.0.0:8443', true",
            "'Failed to start application', false"})
    @DisplayName("Should take the start line of the application, which has no health check, for its health")
    void shouldTellTheHostPortFromTheApplication(String logLine, boolean portNamed) throws Exception {
        write("answering", KEYCLOAK_URL);
        write("state-id-" + APPLICATION, "running");
        write("log-id-" + APPLICATION, logLine);

        Run run = start(Map.of());

        assertAll("the wait for the application",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("Keycloak is ready!"), run.output()),
                () -> assertEquals(portNamed, run.output().contains(
                        "Error: host port 10443 did not answer within 30 seconds, while the container of The Quarkus service is started"),
                        run.output()),
                () -> assertEquals(!portNamed, run.output().contains(
                        "Error: The Quarkus service failed to start within 30 seconds (container: running,"),
                        run.output()));
    }

    @ParameterizedTest(name = "{0} at port {1}")
    @CsvSource({
            "Dex, 2556, dex, ''",
            "Zitadel, 3080, zitadel, " + DEX_URL})
    @DisplayName("Should name the host port of a healthy provider of the multi-IDP profile")
    void shouldTellTheHostPortFromAProvider(String name, String port, String service, String answeringToo)
            throws Exception {
        write("answering", KEYCLOAK_URL + "\n" + answeringToo);
        write("services-after", KEYCLOAK + "\n" + service);
        write("state-id-" + service, "healthy");

        Run run = start(Map.of("COMPOSE_PROFILES", "multi-idp"));

        assertAll("the wait for " + name,
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains(
                        "Error: host port %s did not answer within".formatted(port)), run.output()),
                () -> assertTrue(run.output().contains("while the container of %s is healthy".formatted(name)),
                        run.output()),
                () -> assertFalse(run.output().contains(name + " failed to start"), run.output()));
    }

    @Test
    @DisplayName("Should remove the whole stack and keep a log per service when nothing ran before")
    void shouldRemoveWhatItStarted() throws Exception {
        write("state-id-" + KEYCLOAK, "starting");
        write("log-id-" + KEYCLOAK, "Keycloak log line");
        write("log-id-" + APPLICATION, "application log line");

        Run run = start(Map.of());

        assertAll("a failed start on a machine without a stack",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains("compose -f docker-compose.yml --profile * down"), calls()),
                () -> assertEquals("Keycloak log line", logOf(KEYCLOAK)),
                () -> assertEquals("application log line", logOf(APPLICATION)));
    }

    @Test
    @DisplayName("Should remove only the services it created beside a stack that ran before")
    void shouldKeepWhatRanBefore() throws Exception {
        write("services-before", KEYCLOAK);
        write("state-id-" + KEYCLOAK, "starting");

        Run run = start(Map.of());

        assertAll("a failed start beside a running Keycloak",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(
                        "compose -f docker-compose.yml --profile * rm --stop --force " + APPLICATION + "\n"),
                        calls()),
                () -> assertFalse(calls().contains(" down"), calls()),
                () -> assertFalse(logFiles().isEmpty(), "the logs are kept"));
    }

    @Test
    @DisplayName("Should stop nothing when every container ran before")
    void shouldStopNothingOfARunningStack() throws Exception {
        write("services-before", KEYCLOAK + "\n" + APPLICATION);
        write("state-id-" + KEYCLOAK, "healthy");

        Run run = start(Map.of());

        assertAll("a failed start on a stack that was up",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("Every container ran before this start: nothing is stopped."),
                        run.output()),
                () -> assertFalse(calls().contains(" down"), calls()),
                () -> assertFalse(calls().contains(" rm "), calls()));
    }

    @Test
    @DisplayName("Should keep the containers of a failed start with KEEP_STACK_ON_FAILURE=true")
    void shouldKeepTheContainersOnRequest() throws Exception {
        write("state-id-" + KEYCLOAK, "starting");

        Run run = start(Map.of("KEEP_STACK_ON_FAILURE", "true"));

        assertAll("a failed start with the switch",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("KEEP_STACK_ON_FAILURE=true: the containers are left as they are."),
                        run.output()),
                () -> assertFalse(calls().contains(" down"), calls()),
                () -> assertFalse(calls().contains(" rm "), calls()),
                () -> assertFalse(logFiles().isEmpty(), "the logs are written with the switch too"));
    }

    @Test
    @DisplayName("Should stop nothing when the start fails before the containers are created")
    void shouldStopNothingBeforeTheFirstUp() throws Exception {
        write("owners", "/work/other-worktree/token-sheriff-quarkus-integration-tests");

        Run run = start(Map.of());

        assertAll("a start that is refused",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertFalse(run.output().contains("The start failed"), run.output()),
                () -> assertFalse(calls().contains(" down"), calls()),
                () -> assertTrue(logFiles().isEmpty(), "no container, no log"));
    }

    private void write(String file, String content) throws IOException {
        Files.writeString(bin.resolve(file), content.isEmpty() ? content : content + "\n");
    }

    private String calls() throws IOException {
        return Files.readString(bin.resolve("calls"));
    }

    private List<Path> logFiles() throws IOException {
        try (Stream<Path> files = Files.list(logs)) {
            return files.filter(file -> file.getFileName().toString().startsWith("app-logs-start-failure-")).toList();
        }
    }

    private String logOf(String service) throws IOException {
        List<Path> files = logFiles().stream()
                .filter(file -> file.getFileName().toString().matches("app-logs-start-failure-" + service + "-\\d.*\\.txt"))
                .toList();
        assertEquals(1, files.size(), () -> "one log file of " + service + " in " + logs);
        return Files.readString(files.getFirst()).strip();
    }

    private Run start(Map<String, String> environment) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(MODULE.resolve("scripts").resolve(START).toString());
        builder.environment().merge("PATH", bin.toString(), (path, first) -> first + File.pathSeparator + path);
        builder.environment().keySet().removeAll(List.of("COMPOSE_PROJECT_NAME", "COMPOSE_OVERRIDE",
                "COMPOSE_PROFILES", "DOCKER_IMAGE_TAG", "KEEP_STACK_ON_FAILURE", "QUARKUS_PROFILE"));
        builder.environment().put("LOG_TARGET_DIR", logs.toString());
        builder.environment().put("KEYCLOAK_WAIT_SECONDS", "2");
        builder.environment().putAll(environment);
        Path output = bin.resolve("output");
        Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(Duration.ofSeconds(30)), () -> START + " must end");
        } finally {
            process.destroyForcibly();
        }
        return new Run(process.exitValue(), Files.readString(output));
    }

    private record Run(int exitCode, String output) {
    }
}
