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
     * {@code owners}, or with a failure when there is no such file; {@code docker compose} with a failure when the
     * file {@code no-plugin} exists; and every other call with success and no output.
     */
    private static final String DOCKER = """
            #!/bin/bash
            here="$(cd "$(dirname "$0")" && pwd)"
            echo "$*" >> "$here/calls"
            if [[ "$1" == "ps" && "$*" == *"com.docker.compose.project="* ]]; then
                cat "$here/owners"
            elif [[ "$1" == "compose" && -e "$here/no-plugin" ]]; then
                exit 1
            fi
            """;

    @TempDir
    private Path bin;

    @BeforeEach
    void createRecordingDocker() throws IOException {
        for (String command : List.of("docker", "docker-compose")) {
            Path script = Files.writeString(bin.resolve(command), DOCKER);
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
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

    @Test
    @DisplayName("Should stop its own stack when it is called through a symbolic link to the checkout")
    void shouldKnowItsOwnStackThroughALink() throws Exception {
        runningContainersOf(MODULE.toString());
        Path link = Files.createSymbolicLink(bin.resolve(MODULE.getFileName()), MODULE);

        Run run = runAt(link, STOP);

        assertAll("one directory under two names",
                () -> assertEquals(0, run.exitCode(), run.output()),
                () -> assertFalse(run.output().contains("belongs to"), run.output()),
                () -> assertTrue(calls().contains(" down"), calls()));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({START + ", '', 1", STOP + ", '', 0", STOP + ", --clean, 0"})
    @DisplayName("Should touch no container when docker does not tell whose stack is running")
    void shouldTouchNothingWhenTheOwnerIsUnknown(String script, String argument, int exitCode) throws Exception {
        Files.delete(bin.resolve("owners"));

        Run run = argument.isEmpty() ? run(script) : run(script, argument);

        assertAll("a failed look at the running containers",
                () -> assertEquals(exitCode, run.exitCode(), run.output()),
                () -> assertTrue(run.output().contains("cannot tell whose integration stack is running"),
                        run.output()),
                () -> assertFalse(calls().contains(" up "), calls()),
                () -> assertFalse(calls().contains(" down"), calls()));
    }

    @Test
    @DisplayName("Should name the Compose command of this machine for a stack whose directory is gone")
    void shouldNameTheComposeCommandOfThisMachine() throws Exception {
        Files.createFile(bin.resolve("no-plugin"));
        runningContainersOf(OTHER_WORKTREE);

        Run run = run(STOP);

        assertTrue(run.output().contains("  docker-compose -p " + MODULE.getFileName()), run.output());
    }

    @Test
    @DisplayName("Should print a command that a shell takes as one word when the path holds spaces")
    void shouldQuoteThePathOfTheOwner() throws Exception {
        runningContainersOf("/work/other work tree/module");

        Run run = run(STOP);

        assertTrue(run.output().contains("ends it with: /work/other\\ work\\ tree/module/scripts/" + STOP), run.output());
    }

    private void runningContainersOf(String... directories) throws IOException {
        Files.writeString(bin.resolve("owners"), String.join("\n", directories) + "\n");
    }

    private String calls() throws IOException {
        return Files.readString(bin.resolve("calls"));
    }

    private Run run(String script, String... arguments) throws IOException, InterruptedException {
        return runAt(MODULE, script, arguments);
    }

    private Run runAt(Path module, String script, String... arguments) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(module.resolve("scripts").resolve(script).toString());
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
