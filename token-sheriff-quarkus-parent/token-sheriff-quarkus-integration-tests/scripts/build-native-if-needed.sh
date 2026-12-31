#!/bin/bash
set -e

# Builds the native executable when it is missing or older than what it is built from.
#
#   build-native-if-needed.sh          build if needed, then return
#   build-native-if-needed.sh --check  only say whether a build is needed (exit 0: up to date,
#                                      exit 3: missing or stale); builds nothing
#
# A run without "clean" keeps the executable of the run before. It is reused only while
#   - this script built it (another build, as the one of the "jfr" profile, writes an executable of
#     the same name with other settings), and
#   - no main source, resource, source directory or pom.xml of a module of the reactor is newer than
#     the start of that build; a directory is newer when a file or directory was added to it or
#     removed from it.
# The inputs are compared with a stamp written before the build and not with the executable, which is
# written at its end: a source changed while the build ran is older than the executable, and may or may
# not be in it.
# Otherwise the tests would run against code that is no longer the checked-out one. When the inputs
# cannot be listed, the executable counts as stale.
#
# Not seen: a file put back with its old time (cp -p, rsync -a), a clock that was set back, build
# settings given on the command line or in .mvn/, and the removal of the whole src directory of a
# module (the module directory is no input, because the build itself writes into it). Run with
# "clean" after any of these.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
ROOT_DIR=$(cd "${PROJECT_DIR}/../.." && pwd)

# Written after each build of this script; the executable must not be newer than it.
BUILD_MARKER="${PROJECT_DIR}/target/native-built-by-build-native-if-needed"
# Written before each build of this script; no input may be newer than it.
BUILD_STAMP="${PROJECT_DIR}/target/native-build-started-by-build-native-if-needed"

find_runner() {
    find "${PROJECT_DIR}/target" -name "*-runner" -type f 2>/dev/null | head -n 1
}

# Prints the directories of the modules the root pom.xml declares, one per line. They are read
# from the pom.xml, so a module added to the reactor is an input without a change here.
reactor_modules() {
    sed -n 's:.*<module>\([^<]*\)</module>.*:\1:p' "${ROOT_DIR}/pom.xml" | while read -r module; do
        echo "${ROOT_DIR}/${module}"
    done
}

# Prints the first input of the native build that is newer than the file `$1`, if any: the
# pom.xml files, the main sources and resources and the directories src and src/main of every
# module of the reactor, which is more than the "-am" build below packages: a module it does
# not need costs a build too many, never a stale executable. Tests, build output, the benchmarks
# and the browser tests are no input, and neither is src/main/docker of this module, which is
# copied into the image only.
# A listing that fails (a module that was moved, a directory that cannot be read) prints the
# reason instead, after a "!", so that the executable counts as stale and is not reused unchecked.
find_newer_input() {
    local inputs
    local -a modules
    mapfile -t modules < <(reactor_modules)
    if [[ ${#modules[@]} -eq 0 ]]; then
        echo "!the modules of the build could not be read from pom.xml"
        return
    fi
    if ! inputs=$(find "${ROOT_DIR}/pom.xml" "${modules[@]}" \
        \( -name target -o -name node_modules -o -name e-2-e-playwright -o -name benchmarking \
        -o -path '*/src/test' -o -path '*/src/main/docker' -o -name '.*' \) -prune \
        -o \( -type f -name pom.xml -o -type d -name src -o -path '*/src/main' \
        -o \( -type f -o -type d \) -path '*/src/main/*' \) \
        -newer "$1" -print 2>&1); then
        echo "!the inputs of the build could not be listed (${inputs})"
        return
    fi
    echo "${inputs}" | head -n 1
}

# Says in words what find_newer_input printed.
describe_newer_input() {
    if [[ "$1" == '!'* ]]; then
        echo "${1#!}"
    else
        echo "${1#"${ROOT_DIR}"/} is newer"
    fi
}

RUNNER_FILE=$(find_runner)
REASON=""
if [[ -z "$RUNNER_FILE" ]]; then
    REASON="Native executable not found"
elif [[ ! -f "$BUILD_MARKER" || "$RUNNER_FILE" -nt "$BUILD_MARKER" \
    || ! -f "$BUILD_STAMP" || "$BUILD_STAMP" -nt "$RUNNER_FILE" ]]; then
    REASON="Native executable $(basename "$RUNNER_FILE") was not built by this script, so its build settings are unknown"
else
    NEWER_INPUT=$(find_newer_input "$BUILD_STAMP")
    if [[ -n "$NEWER_INPUT" ]]; then
        REASON="Native executable $(basename "$RUNNER_FILE") is stale: $(describe_newer_input "$NEWER_INPUT")"
    fi
fi

if [[ "${1:-}" == "--check" ]]; then
    if [[ -n "$REASON" ]]; then
        echo "${REASON}; a build is needed"
        exit 3
    fi
    echo "Native executable is up to date: $(basename "$RUNNER_FILE")"
    exit 0
fi

if [[ -n "$REASON" ]]; then
    echo "${REASON}, building it now..."
    echo "This takes several minutes..."

    cd "${ROOT_DIR}"

    # An executable of an earlier version has another name and would stay beside the new one:
    # the check below and the image build would then read whichever comes first.
    find "${PROJECT_DIR}/target" -name "*-runner" -type f -delete 2>/dev/null || true

    # The stamp of this build, written before Maven reads the first input
    mkdir -p "${PROJECT_DIR}/target"
    rm -f "$BUILD_MARKER"
    touch "$BUILD_STAMP"

    # WHY -am: this script runs in a separate Maven process, which cannot see the artifacts
    # the calling build produced in its reactor. Built with "-pl <this module>" alone, the
    # upstream modules (token-sheriff-validation-quarkus, token-sheriff-client-quarkus, their
    # deployment modules, token-sheriff-validation, token-sheriff-client) are resolved from
    # the local Maven repository instead, that is, from whatever snapshot was installed or
    # downloaded last, and the native image silently tests that code rather than the
    # checked-out sources. -am packages the upstream modules from this checkout in the same
    # reactor, so the native image always contains the code under test. Do not drop it.
    #
    # The native build itself is bound to "package" in this module only, through
    # integration-tests.native-build.phase (see the integration-tests profile in pom.xml).
    # It is deliberately NOT a "quarkus:build" goal on the command line: with -am that goal
    # would also run against every upstream library and extension module. Tests, JaCoCo,
    # the npm lint/test executions and javadoc are skipped here; the outer lifecycle runs them.
    ./mvnw --no-transfer-progress -Pintegration-tests package \
        -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests -am \
        -Dintegration-tests.native-build.phase=package \
        -DskipTests \
        -Djacoco.skip=true \
        -Dskip.npm \
        -Dskip.installnodenpm \
        -Dmaven.javadoc.skip=true

    # Verify that the build produced an executable
    RUNNER_FILE=$(find_runner)
    if [[ -z "$RUNNER_FILE" ]]; then
        echo "Error: Failed to build native executable"
        exit 1
    fi
    touch "$BUILD_MARKER"
    echo "Native executable built: $(basename "$RUNNER_FILE")"
    # An input changed while the build ran. Whether the executable holds the change is not known, so
    # the next run builds again; this run tests what was built.
    NEWER_INPUT=$(find_newer_input "$BUILD_STAMP")
    if [[ -n "$NEWER_INPUT" ]]; then
        echo "Warning: an input changed during the build ($(describe_newer_input "$NEWER_INPUT")): the next run builds the executable again"
    fi
else
    echo "Native executable is up to date and reused: $(basename "$RUNNER_FILE")"
fi
