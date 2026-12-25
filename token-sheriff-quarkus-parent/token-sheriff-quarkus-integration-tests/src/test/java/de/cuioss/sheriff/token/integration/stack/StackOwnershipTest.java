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
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The scripts that start and stop the integration stack, run against a {@code docker} command that only
 * records its calls. All worktrees share one Compose project, so a script has to ask whose containers are
 * running before it touches them.
 */
@DisplayName("Ownership of the running integration stack")
@EnabledOnOs({OS.LINUX, OS.MAC})
class StackOwnershipTest {

    private static final Path MODULE = Path.of("").toAbsolutePath();
    private static final String OTHER_WORKTREE = "/work/other-worktree/token-sheriff-quarkus-integration-tests";
    private static final String START = "start-integration-container.sh";
    private static final String STOP = "stop-integration-container.sh";

    /**
     * Answers {@code docker ps} for the containers of the project with the directories in the file
     * {@code owners}, and every other call with success and no output.
     */
    private static final String DOCKER = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            echo "$*" >> "$here/calls"
            if [[ "$1" == "ps" && "$*" == *"com.docker.compose.project="* ]]; then
                cat "$here/owners"
            fi
            """;

    @TempDir
    private Path bin;

    @BeforeEach
    void createRecordingDocker() throws IOException {
        Path docker = Files.writeString(bin.resolve("docker"), DOCKER);
        Files.setPosixFilePermissions(docker, PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.createFile(bin.resolve("calls"));
        runningContainersOf();
    }

    @Test
    @DisplayName("Should refuse to start and name the owner while another worktree's stack is running")
    void shouldRefuseToStartBesideAForeignStack() throws Exception {
        runningContainersOf(OTHER_WORKTREE, OTHER_WORKTREE);

        Run run = run(START);

        assertAll("a start beside another worktree's stack",
                () -> assertEquals(1, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("belongs to " + OTHER_WORKTREE), run.output()),
                () -> assertFalse(calls().contains(" up "), calls()));
    }

    @ParameterizedTest(name = "stop {0}")
    @ValueSource(strings = {"", "--clean"})
    @DisplayName("Should leave another worktree's containers, images and volumes alone")
    void shouldNotStopAForeignStack(String argument) throws Exception {
        runningContainersOf(OTHER_WORKTREE);

        Run run = argument.isEmpty() ? run(STOP) : run(STOP, argument);

        assertAll("a stop beside another worktree's stack",
                () -> assertEquals(0, run.exitCode(), "a clean build must go on: " + run.output()),
                () -> assertTrue(run.output().contains("belongs to " + OTHER_WORKTREE), run.output()),
                () -> assertFalse(calls().contains(" down"), calls()));
    }

    @Test
    @DisplayName("Should stop the stack of its own worktree")
    void shouldStopItsOwnStack() throws Exception {
        runningContainersOf(MODULE.toString());

        Run run = run(STOP, "--clean");

        assertAll("a stop of the own stack",
                () -> assertEquals(0, run.exitCode(), run.output()),
                () -> assertTrue(calls().contains(" down --volumes --rmi all"), calls()));
    }

    @Test
    @DisplayName("Should not refuse a start beside the stack of its own worktree")
    void shouldStartBesideItsOwnStack() throws Exception {
        runningContainersOf(MODULE.toString());

        Run run = run(START);

        // The recording docker lists no image, which is what the script asks for after the owner.
        assertAll("a start beside the own stack",
                () -> assertFalse(run.output().contains("belongs to"), run.output()),
                () -> assertTrue(run.output().contains("not found"), run.output()));
    }

    private void runningContainersOf(String... directories) throws IOException {
        Files.writeString(bin.resolve("owners"), String.join("\n", directories) + "\n");
    }

    private String calls() throws IOException {
        return Files.readString(bin.resolve("calls"));
    }

    private Run run(String script, String... arguments) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(MODULE.resolve("scripts").resolve(script).toString());
        builder.command().addAll(List.of(arguments));
        builder.environment().merge("PATH", bin.toString(), (path, first) -> first + File.pathSeparator + path);
        builder.environment().keySet().removeAll(List.of("COMPOSE_PROJECT_NAME", "COMPOSE_OVERRIDE",
                "COMPOSE_PROFILES", "DOCKER_IMAGE_TAG"));
        Path output = bin.resolve("output");
        Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(Duration.ofSeconds(30)), () -> script + " must end");
        } finally {
            process.destroyForcibly();
        }
        return new Run(process.exitValue(), Files.readString(output));
    }

    private record Run(int exitCode, String output) {
    }
}
