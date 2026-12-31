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
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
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
    private static final String PROBE = "token-sheriff-retry-probe";
    private static final String STARTING = "starting";
    private static final String HEALTHY = "healthy";
    private static final String SERVICES_AFTER = "services-after";
    private static final String ANSWERING = "answering";
    private static final String RUNNING_BEFORE = "running-before";
    private static final String EXISTING_BEFORE = "existing-before";
    /** The id the recording docker gives the container of a service. */
    private static final String ID = "id-";
    /** The file the recording docker reads the state of a container from, without the service. */
    private static final String STATE = "state-id-";
    /** The file the recording docker reads the log of a container from, without the service. */
    private static final String LOG = "log-id-";
    private static final String REMOVE = "\nrm --force --volumes ";
    private static final String STOP = "\nstop ";
    private static final String COMPOSE_DOWN = " down";
    private static final String PORT_FORWARDING = "The likely cause is the port forwarding of this machine";

    /**
     * Lists the image of the application. Answers the question of the script for the containers of this
     * module from the files {@code running-before} and {@code existing-before} (with {@code -a}) and, once
     * {@code up} was called, {@code services-after}, each a list of services; the lines of
     * {@code foreign-containers} are added as they are, those of {@code revived-containers} as containers that
     * were stopped and that {@code up} has started, and that have ended since while the file
     * {@code revived-exited} is there. The question fails while the file {@code listing-fails} is there,
     * and before {@code up} while {@code listing-before-fails} is. The question for the owners of the running stack is answered from
     * {@code owners}, {@code inspect} from {@code state-<id>} and {@code logs} from {@code log-<id>}. The id
     * of the container of a service is {@code id-<service>}.
     */
    private static final String DOCKER = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            cp "$here/calls" "$here/calls-before"
            echo "$*" >> "$here/calls"
            case "$1" in
                images)
                    echo "token-sheriff-integration-tests:distroless"
                    ;;
                ps)
                    if [[ "$*" == *"{{.ID}}"* ]]; then
                        [[ -e "$here/listing-fails" ]] && exit 1
                        [[ -e "$here/listing-before-fails" ]] && ! grep -q " up " "$here/calls-before" && exit 1
                        containers="$here/running-before"
                        [[ "$*" == *" -a "* ]] && containers="$here/existing-before"
                        grep -q " up " "$here/calls-before" && containers="$here/services-after"
                        while IFS= read -r service; do
                            [[ -n "$service" ]] && echo "id-$service $service $(cat "$here/own-dir")"
                        done < "$containers"
                        cat "$here/foreign-containers"
                        if [[ "$*" == *" -a "* ]] || { grep -q " up " "$here/calls-before" && [[ ! -e "$here/revived-exited" ]]; }; then
                            cat "$here/revived-containers"
                        fi
                    elif [[ "$*" == *"com.docker.compose.project="* ]]; then
                        cat "$here/owners"
                    fi
                    ;;
                inspect)
                    if [[ "$*" == *"StartedAt"* ]]; then
                        for id in "${@:4}"; do
                            started="before"
                            grep -q "^$id " "$here/revived-containers" && grep -q " up " "$here/calls-before" && started="since"
                            echo "$id $started"
                        done
                        exit 0
                    fi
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

    /**
     * The waits of the script poll once a second: the tests do not wait for them. Sends the signal in the file
     * {@code signal} to the script, and holds the script while the file {@code hold} is there.
     */
    private static final String SLEEP = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            [[ -e "$here/signal" ]] && kill -s "$(cat "$here/signal")" "$PPID"
            while [[ -e "$here/hold" ]]; do /bin/sleep 0.05; done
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
        write(ANSWERING, "");
        write("http-code", NO_ANSWER);
        write("running-before", "");
        write("existing-before", "");
        write("foreign-containers", "");
        write("revived-containers", "");
        write("own-dir", MODULE.toString());
        write(SERVICES_AFTER, KEYCLOAK + "\n" + APPLICATION);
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
        write(STATE + KEYCLOAK, containerState);
        write("http-code", httpCode);

        Run run = start(Map.of());

        assertAll("the wait for Keycloak",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertEquals(portNamed, run.output().contains(
                                "Error: host port 1090 did not answer in 2 attempts, while the container of Keycloak is healthy"),
                        run.output()),
                () -> assertEquals(portNamed, run.output().contains(PORT_FORWARDING), run.output()),
                () -> assertEquals(portNamed, run.output().contains("curl -k -m 6 " + KEYCLOAK_URL), run.output()),
                () -> assertEquals(portNamed, run.output().contains("AGENTS.md"), run.output()),
                () -> assertEquals(!portNamed, run.output().contains(
                                "Error: Keycloak was not ready after 2 attempts (container: %s, HTTP status of %s: %s)"
                                        .formatted(containerState, KEYCLOAK_URL, httpCode)),
                        run.output()));
    }

    @Test
    @DisplayName("Should give what curl says about a port that gives no HTTP answer, and name the log")
    void shouldGiveWhatCurlSays() throws Exception {
        write(STATE + KEYCLOAK, HEALTHY);
        write("http-code", "curl: (35) error:0A000126:SSL routines::unexpected eof while reading\n" + NO_ANSWER);

        Run run = start(Map.of());

        assertAll("a port that ends the TLS handshake",
                () -> assertTrue(run.output().contains(
                                "curl says: curl: (35) error:0A000126:SSL routines::unexpected eof while reading"),
                        run.output()),
                () -> assertTrue(run.output().contains(PORT_FORWARDING), run.output()),
                () -> assertTrue(run.output().contains(
                                "A Keycloak that takes the connection and sends no HTTP answer reads the same. Its log: "
                                        + "the files app-logs-start-failure-<service>-<time>.txt"),
                        run.output()));
    }

    @Test
    @DisplayName("Should name Keycloak when it has no container")
    void shouldNameKeycloakWithoutContainer() throws Exception {
        write(SERVICES_AFTER, APPLICATION);

        Run run = start(Map.of());

        assertAll("a Keycloak that was never created",
                () -> assertTrue(run.output().contains("Error: Keycloak was not ready after 2 attempts (container: missing,"),
                        run.output()),
                () -> assertFalse(run.output().contains(PORT_FORWARDING), run.output()));
    }

    @ParameterizedTest(name = "log of the application: \"{0}\": port named {1}")
    @CsvSource({
            "'token-sheriff 1.0 native started in 0.042s. Listening on: https://0.0.0.0:8443', true",
            "'Failed to start application', false"})
    @DisplayName("Should take the start line of the application, which has no health check, for its health")
    void shouldTellTheHostPortFromTheApplication(String logLine, boolean portNamed) throws Exception {
        write(ANSWERING, KEYCLOAK_URL);
        write(STATE + APPLICATION, "running");
        write(LOG + APPLICATION, logLine);

        Run run = start(Map.of());

        assertAll("the wait for the application",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("Keycloak is ready!"), run.output()),
                () -> assertEquals(portNamed, run.output().contains(
                                "Error: host port 10443 did not answer in 30 attempts, while the container of The Quarkus service is started"),
                        run.output()),
                () -> assertEquals(!portNamed, run.output().contains(
                                "Error: The Quarkus service was not ready after 30 attempts (container: running,"),
                        run.output()));
    }

    @ParameterizedTest(name = "{0} at port {1}")
    @CsvSource({
            "Dex, 2556, dex, ''",
            "Zitadel, 3080, zitadel, " + DEX_URL})
    @DisplayName("Should name the host port of a healthy provider of the multi-IDP profile")
    void shouldTellTheHostPortFromAProvider(String name, String port, String service, String answeringToo)
            throws Exception {
        write(ANSWERING, KEYCLOAK_URL + "\n" + answeringToo);
        write(SERVICES_AFTER, KEYCLOAK + "\n" + service);
        write(STATE + service, HEALTHY);

        Run run = start(Map.of("COMPOSE_PROFILES", "multi-idp"));

        assertAll("the wait for " + name,
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains(
                        "Error: host port %s did not answer in".formatted(port)), run.output()),
                () -> assertTrue(run.output().contains("while the container of %s is healthy".formatted(name)),
                        run.output()),
                () -> assertFalse(run.output().contains(name + " was not ready"), run.output()));
    }

    @Test
    @DisplayName("Should remove every container and keep a log per service when nothing ran before")
    void shouldRemoveWhatItStarted() throws Exception {
        write(STATE + KEYCLOAK, STARTING);
        write(LOG + KEYCLOAK, "Keycloak log line");
        write(LOG + APPLICATION, "application log line");

        Run run = start(Map.of());

        assertAll("a failed start on a machine without a stack",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(REMOVE + ID + KEYCLOAK + " " + ID + APPLICATION + "\n"), calls()),
                () -> assertFalse(calls().contains(COMPOSE_DOWN), calls()),
                () -> assertEquals("Keycloak log line", logOf(KEYCLOAK)),
                () -> assertEquals("application log line", logOf(APPLICATION)));
    }

    @Test
    @DisplayName("Should remove only the containers it created beside one that ran before")
    void shouldKeepWhatRanBefore() throws Exception {
        write(RUNNING_BEFORE, KEYCLOAK);
        write(EXISTING_BEFORE, KEYCLOAK);
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertAll("a failed start beside a running Keycloak",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(REMOVE + ID + APPLICATION + "\n"), calls()),
                () -> assertFalse(calls().contains(STOP), calls()),
                () -> assertFalse(calls().contains(COMPOSE_DOWN), calls()),
                () -> assertFalse(logFiles().isEmpty(), "the logs are kept"));
    }

    @Test
    @DisplayName("Should stop again a container that was there, stopped, before the start")
    void shouldStopAgainWhatWasStopped() throws Exception {
        write(EXISTING_BEFORE, KEYCLOAK);
        write(STATE + KEYCLOAK, HEALTHY);

        Run run = start(Map.of());

        assertAll("a failed start that found a stopped Keycloak",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(STOP + ID + KEYCLOAK + "\n"), calls()),
                () -> assertTrue(calls().contains(REMOVE + ID + APPLICATION + "\n"), calls()));
    }

    @Test
    @DisplayName("Should stop nothing when every container ran before")
    void shouldStopNothingOfARunningStack() throws Exception {
        write(RUNNING_BEFORE, KEYCLOAK + "\n" + APPLICATION);
        write(EXISTING_BEFORE, KEYCLOAK + "\n" + APPLICATION);
        write(STATE + KEYCLOAK, HEALTHY);

        Run run = start(Map.of());

        assertAll("a failed start on a stack that was up",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains(
                        "This start started no container that is still there: nothing is stopped."), run.output()),
                () -> assertNothingStopped());
    }

    @Test
    @DisplayName("Should name a container that ran before and that the start itself removed")
    void shouldNameWhatTheStartReplaced() throws Exception {
        write(RUNNING_BEFORE, KEYCLOAK + "\n" + PROBE);
        write(EXISTING_BEFORE, KEYCLOAK + "\n" + PROBE);
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertTrue(run.output().contains(
                "The start itself removed or replaced containers that ran before (" + PROBE + ")"), run.output());
    }

    @Test
    @DisplayName("Should leave the containers of another checkout alone, stopped ones too")
    void shouldLeaveAnotherCheckoutAlone() throws Exception {
        write("foreign-containers", "id-foreign " + KEYCLOAK + " /work/other-worktree/token-sheriff-quarkus-integration-tests");
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertAll("a failed start beside the stopped stack of another checkout",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(REMOVE + ID + KEYCLOAK + " " + ID + APPLICATION + "\n"), calls()),
                () -> assertTrue(calls().lines().filter(call -> call.contains("id-foreign"))
                        .allMatch(call -> call.startsWith("inspect ")), calls()),
                () -> assertFalse(calls().contains(COMPOSE_DOWN), calls()));
    }

    @ParameterizedTest(name = "ended since: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Should log and stop again a container of another checkout that the start brought back to life")
    void shouldStopARevivedContainerOfAnotherCheckout(boolean ended) throws Exception {
        if (ended) {
            write("revived-exited", "yes");
        }
        write("log-id-revived", "Zitadel log line");
        write("revived-containers", "id-revived zitadel /work/other-worktree/token-sheriff-quarkus-integration-tests");
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertAll("a failed start that started a stopped container of another checkout",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(STOP + "id-revived\n"), calls()),
                () -> assertEquals("Zitadel log line", logOf("zitadel")),
                () -> assertTrue(calls().contains(REMOVE + ID + KEYCLOAK + " " + ID + APPLICATION + "\n"), calls()));
    }

    @ParameterizedTest(name = "SIG{0}: exit code {1}")
    @CsvSource({"TERM, 143", "HUP, 129"})
    @DisplayName("Should remove what it started when a signal ends it")
    void shouldCleanUpAfterASignal(String signal, int exitCode) throws Exception {
        write("signal", signal);
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertAll("a start that a signal ends",
                () -> assertEquals(exitCode, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(REMOVE + ID + KEYCLOAK + " " + ID + APPLICATION + "\n"), calls()));
    }

    @Test
    @DisplayName("Should remove what it started when nobody reads its output any more")
    void shouldCleanUpWithAClosedOutput() throws Exception {
        write("hold", "yes");
        write(STATE + KEYCLOAK, STARTING);

        Process process = builder(Map.of()).start();
        try {
            BufferedReader output = process.inputReader();
            String line = output.readLine();
            while (line != null && !line.startsWith("Waiting for Keycloak to be ready")) {
                line = output.readLine();
            }
            output.close();
            Files.delete(bin.resolve("hold"));
            assertTrue(process.waitFor(Duration.ofSeconds(30)), () -> START + " must end");
        } finally {
            process.destroyForcibly();
        }

        assertAll("a start whose reader is gone",
                () -> assertNotEquals(0, process.exitValue()),
                () -> assertTrue(calls().contains(REMOVE + ID + KEYCLOAK + " " + ID + APPLICATION + "\n"), calls()));
    }

    @Test
    @DisplayName("Should write the logs, and stop nothing, when docker only answers after the start")
    void shouldWriteTheLogsWithoutTheListBefore() throws Exception {
        write("listing-before-fails", "yes");
        write(STATE + KEYCLOAK, STARTING);
        write(LOG + KEYCLOAK, "Keycloak log line");

        Run run = start(Map.of());

        assertAll("a failed start that does not know what ran before",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertEquals("Keycloak log line", logOf(KEYCLOAK)),
                () -> assertTrue(run.output().contains("nothing is stopped."), run.output()),
                () -> assertNothingStopped());
    }

    @Test
    @DisplayName("Should stop nothing when docker does not say which containers ran before")
    void shouldStopNothingWithoutTheListBefore() throws Exception {
        write("listing-fails", "yes");
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of());

        assertAll("a failed start without an answer of docker ps",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("nothing is stopped."), run.output()),
                () -> assertNothingStopped());
    }

    @Test
    @DisplayName("Should keep the containers of a failed start with KEEP_STACK_ON_FAILURE=true")
    void shouldKeepTheContainersOnRequest() throws Exception {
        write(STATE + KEYCLOAK, STARTING);

        Run run = start(Map.of("KEEP_STACK_ON_FAILURE", "true"));

        assertAll("a failed start with the switch",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("KEEP_STACK_ON_FAILURE=true: the containers are left as they are."),
                        run.output()),
                () -> assertNothingStopped(),
                () -> assertFalse(logFiles().isEmpty(), "the logs are written with the switch too"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "oops"})
    @DisplayName("Should refuse a wait limit that is no positive number before it starts a container")
    void shouldRefuseAnInvalidWaitLimit(String limit) throws Exception {
        Run run = start(Map.of("KEYCLOAK_WAIT_SECONDS", limit));

        assertAll("a start with an invalid wait limit",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("KEYCLOAK_WAIT_SECONDS=" + limit + " is not a positive number"),
                        run.output()),
                () -> assertFalse(calls().contains(" up "), calls()));
    }

    @Test
    @DisplayName("Should stop nothing when the start fails before the containers are created")
    void shouldStopNothingBeforeTheFirstUp() throws Exception {
        write("owners", "/work/other-worktree/token-sheriff-quarkus-integration-tests");

        Run run = start(Map.of());

        assertAll("a start that is refused",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertFalse(run.output().contains("The start failed"), run.output()),
                () -> assertNothingStopped(),
                () -> assertTrue(logFiles().isEmpty(), "no container, no log"));
    }

    private void assertNothingStopped() throws IOException {
        String calls = calls();
        assertAll("no container is stopped or removed",
                () -> assertFalse(calls.contains(REMOVE), calls),
                () -> assertFalse(calls.contains(STOP), calls),
                () -> assertFalse(calls.contains(COMPOSE_DOWN), calls));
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

    private ProcessBuilder builder(Map<String, String> environment) {
        ProcessBuilder builder = new ProcessBuilder(MODULE.resolve("scripts").resolve(START).toString());
        builder.environment().merge("PATH", bin.toString(), (path, first) -> first + File.pathSeparator + path);
        builder.environment().keySet().removeAll(List.of("COMPOSE_PROJECT_NAME", "COMPOSE_OVERRIDE",
                "COMPOSE_PROFILES", "DOCKER_IMAGE_TAG", "KEEP_STACK_ON_FAILURE", "QUARKUS_PROFILE"));
        builder.environment().put("LOG_TARGET_DIR", logs.toString());
        builder.environment().put("KEYCLOAK_WAIT_SECONDS", "2");
        builder.environment().putAll(environment);
        return builder.redirectErrorStream(true);
    }

    private Run start(Map<String, String> environment) throws IOException, InterruptedException {
        Path output = bin.resolve("output");
        Process process = builder(environment).redirectOutput(output.toFile()).start();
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
