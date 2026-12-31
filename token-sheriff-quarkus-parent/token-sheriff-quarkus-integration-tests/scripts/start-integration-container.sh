#!/bin/bash
# Start JWT Integration Tests using Docker Compose

set -e

# The directory the caller started the script in: a relative LOG_TARGET_DIR is read against it
CALLER_DIR="$(pwd)"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd -P)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
ROOT_DIR="$(dirname "$(dirname "$PROJECT_DIR")")"

# shellcheck source=lib-docker-compose.sh
source "${SCRIPT_DIR}/lib-docker-compose.sh"

echo "Starting JWT Integration Tests with Docker Compose"
echo "Project directory: ${PROJECT_DIR}"
echo "Root directory: ${ROOT_DIR}"

# Resolve the compose command (docker compose plugin vs standalone docker-compose)
COMPOSE_BASE="$(resolve_compose_cmd || true)"
if [[ -z "$COMPOSE_BASE" ]]; then
    echo "Error: Docker Compose not available (neither 'docker compose' nor 'docker-compose')"
    exit 1
fi
if ! docker_daemon_up; then
    echo "Error: Docker daemon not running — start Docker/Rancher Desktop first"
    exit 1
fi

# One integration stack per machine: starting this one would replace the containers of the other
if ! FOREIGN_OWNERS="$(foreign_stack_owners "$PROJECT_DIR")"; then
    echo "Error: cannot tell whose integration stack is running, because 'docker ps' failed"
    exit 1
fi
if [[ -n "$FOREIGN_OWNERS" ]]; then
    echo "Error: the integration stack of another worktree is running, and there is one per machine"
    print_foreign_stack "$FOREIGN_OWNERS" "$PROJECT_DIR"
    exit 1
fi

cd "${PROJECT_DIR}"

# Tells whether a container of a compose service of this module is running.
service_running() {
    [[ -n "$(docker ps -q \
        --filter "label=com.docker.compose.project.working_dir=${PROJECT_DIR}" \
        --filter "label=com.docker.compose.service=$1" 2>/dev/null)" ]]
}

# Creates the file a container writes through a bind mount of its directory, and gives every user write
# access to that one file. The application containers run as a non-root user (`USER nonroot` and
# `USER 1001` in the Dockerfiles) that is not the user of this script and cannot create a file in a
# directory of this user. The directory gets no write access for others: with the default log directory
# it is this module's `target/`, which holds the native executable too.
#
# Without a second argument the file is a new, empty one, and a file an earlier start left is removed,
# not emptied: a container of that start which still writes keeps the file it holds, and nothing of it
# reaches the new one. Empty the file has to be for a container that starts: Quarkus renames a non-empty
# log file at start, which needs write access to the directory.
#
# With `keep` as second argument a file that exists is left as it is and only a missing one is created.
# That is for an application that is running, whose container goes on writing to the file it has.
writable_file_for_containers() {
    local file="$1"
    local existing="${2:-replace}"
    local dir
    dir="$(dirname "$file")"
    mkdir -p "$dir"
    # To reach the file the container user needs search permission on the directory, which a build
    # under a umask of 077 does not give. It lets a user open a file it can name, and nothing else
    if ! chmod a+x "$dir" 2>/dev/null && [[ -z "$(find "$dir" -maxdepth 0 -perm -001 2>/dev/null)" ]]; then
        echo "Error: cannot give the container user access to ${dir}"
        echo "The directory belongs to another user, as one Docker created for a bind mount does. Remove it and start again."
        exit 1
    fi
    if [[ "$existing" != "keep" || ! -e "$file" ]]; then
        # A file that cannot be removed is not emptied in its place: an earlier writer would add to it
        if ! { rm -f "$file" && true >"$file"; } 2>/dev/null; then
            echo "Error: cannot replace ${file}"
            echo "The file or its directory belongs to another user, as a directory Docker created for a bind mount does. Remove it and start again."
            exit 1
        fi
    fi
    # A file of another user cannot be changed here, and needs no change when every user can write to it
    if ! chmod a+rw "$file" 2>/dev/null && [[ -z "$(find "$file" -maxdepth 0 -perm -006 2>/dev/null)" ]]; then
        echo "Error: cannot give the container user write access to ${file}"
        echo "The file belongs to another user. Remove it and start again."
        exit 1
    fi
}

# Check build approach - Native executable + Docker copy vs Docker build
RUNNER_FILE=$(find target/ -name "*-runner" -type f 2>/dev/null | head -n 1)

# Image variant. The caller decides it: a DOCKER_IMAGE_TAG it passes is kept as it is, and without one
# the JFR compose overlay selects `jfr`. Everything else runs `distroless`. Which images exist decides
# nothing: a `:jfr` image left over from a profiling run must not replace the image under test.
JFR_OVERLAY="docker-compose.jfr.yml"
JFR_OVERLAY_ACTIVE="false"
if [[ -n "${COMPOSE_OVERRIDE:-}" && "$(basename "$COMPOSE_OVERRIDE")" == "$JFR_OVERLAY" ]]; then
    JFR_OVERLAY_ACTIVE="true"
fi
if [[ -z "${DOCKER_IMAGE_TAG:-}" ]]; then
    if [[ "$JFR_OVERLAY_ACTIVE" == "true" ]]; then
        DOCKER_IMAGE_TAG="jfr"
    else
        DOCKER_IMAGE_TAG="distroless"
    fi
fi
export DOCKER_IMAGE_TAG
export DOCKERFILE="${DOCKERFILE:-Dockerfile.native.${DOCKER_IMAGE_TAG}}"

# The `jfr` image records to /tmp/jfr-output and exits at start when it cannot write there. Under
# docker-compose.yml alone the directory is missing, since /tmp is a tmpfs on a read-only root file
# system, and the restart policy would start the application again and again. The JFR overlay mounts
# the directory, so a caller that asks for the `jfr` tag alone gets the overlay as well.
if [[ "$DOCKER_IMAGE_TAG" == "jfr" && -z "${COMPOSE_OVERRIDE:-}" ]]; then
    export COMPOSE_OVERRIDE="$JFR_OVERLAY"
    JFR_OVERLAY_ACTIVE="true"
fi

# The JFR overlay names the `:jfr` image for the application itself, whatever the tag says, while the
# retry probe runs the image of the tag. A caller that passes the overlay and another tag would start two
# different images, so that is refused, and the tag is left as the caller passed it.
if [[ "$JFR_OVERLAY_ACTIVE" == "true" && "$DOCKER_IMAGE_TAG" != "jfr" ]]; then
    echo "Error: COMPOSE_OVERRIDE=${COMPOSE_OVERRIDE} runs the jfr image, but DOCKER_IMAGE_TAG is '${DOCKER_IMAGE_TAG}'"
    echo "Pass DOCKER_IMAGE_TAG=jfr with the JFR overlay, or neither."
    exit 1
fi
IMAGE_TYPE="$DOCKER_IMAGE_TAG"
AVAILABLE_IMAGE=$(docker images --format "{{.Repository}}:{{.Tag}}" | grep -Fx "token-sheriff-integration-tests:${IMAGE_TYPE}" || true)

IMAGE_EXISTS=$([ ! -z "$AVAILABLE_IMAGE" ] && echo "true" || echo "false")

if [[ -n "$RUNNER_FILE" ]] && [[ "$IMAGE_EXISTS" == "true" ]]; then
    echo "Using Maven-built native executable: $(basename "$RUNNER_FILE")"
    echo "Docker image: $AVAILABLE_IMAGE ($IMAGE_TYPE mode)"
    COMPOSE_FILE="docker-compose.yml"
    MODE="native (Maven-built + Docker copy) - $IMAGE_TYPE"
elif [[ "$IMAGE_EXISTS" == "true" ]]; then
    echo "Using Docker-built native image: $AVAILABLE_IMAGE ($IMAGE_TYPE mode)"
    COMPOSE_FILE="docker-compose.yml"
    MODE="native (Docker-built) - $IMAGE_TYPE"
else
    echo "Error: Docker image token-sheriff-integration-tests:${IMAGE_TYPE} not found"
    echo "Expected: target/*-runner file and the token-sheriff-integration-tests:${IMAGE_TYPE} image"
    echo "Available images:"
    docker images | grep token-sheriff || echo "  No token-sheriff images found"
    # The profile that builds the image asked for: `jfr` is built by the profile of that name only, and
    # the `integration-tests` profile builds `distroless`.
    if [[ "$IMAGE_TYPE" == "jfr" ]]; then
        BUILD_PROFILE="jfr"
    else
        BUILD_PROFILE="integration-tests"
    fi
    if [[ "$IMAGE_TYPE" == "jfr" || "$IMAGE_TYPE" == "distroless" ]]; then
        echo "Run: mvnw verify -P${BUILD_PROFILE} -pl token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests"
    else
        echo "No Maven profile of this module builds an image with the tag '${IMAGE_TYPE}': the tags are 'distroless' (-Pintegration-tests) and 'jfr' (-Pjfr)"
    fi
    exit 1
fi


# How often the script asks for Keycloak. Checked before anything starts: with a limit below 1 the wait
# would be skipped, and a Keycloak that never answered would count as ready.
KEYCLOAK_WAIT_SECONDS="${KEYCLOAK_WAIT_SECONDS:-120}"
require_positive_number KEYCLOAK_WAIT_SECONDS "$KEYCLOAK_WAIT_SECONDS" || exit 1

# The directory Quarkus writes quarkus.log to, mounted as /logs. A LOG_TARGET_DIR the caller passes is
# kept; the project's target directory is the default. A relative one names a directory below the
# caller's working directory, not below this module. It is created here and passed on as an absolute
# path: Compose would read a relative one without a leading "./" as the name of a volume. The log file
# in it is prepared further down, once it is known whether the application is started anew.
LOG_TARGET_DIR="${LOG_TARGET_DIR:-${PROJECT_DIR}/target}"
if [[ "$LOG_TARGET_DIR" != /* ]]; then
    LOG_TARGET_DIR="${CALLER_DIR}/${LOG_TARGET_DIR}"
fi
mkdir -p "$LOG_TARGET_DIR"
LOG_TARGET_DIR="$(cd "$LOG_TARGET_DIR" && pwd)"
export LOG_TARGET_DIR

# Start with Docker Compose (includes Keycloak)
# Support multi-IDP profiles via COMPOSE_PROFILES environment variable
PROFILE_INFO=""
if [[ -n "$COMPOSE_PROFILES" ]]; then
    export COMPOSE_PROFILES
    PROFILE_INFO=" [profiles: $COMPOSE_PROFILES]"
    # Ensure Quarkus profile matches — enables %multi-idp. properties for Dex/Zitadel issuers
    if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]] && [[ -z "$QUARKUS_PROFILE" || "$QUARKUS_PROFILE" == "prod" ]]; then
        export QUARKUS_PROFILE="multi-idp"
        echo "Set QUARKUS_PROFILE=multi-idp (required for Dex/Zitadel issuer configuration)"
    fi
fi

# Compose service of the application under test
APP_SERVICE="token-sheriff-integration-tests"
# The line Quarkus logs once it listens. The application images have no health check (distroless holds
# no shell), so this line is what tells a started application from one that did not start.
STARTED_PATTERN='started in [0-9.]+s'

# Runs `up -d` over the compose file and, when COMPOSE_OVERRIDE is set, its overlay.
# Arguments are passed on to `up`.
compose_up() {
    if [[ -n "$COMPOSE_OVERRIDE" ]]; then
        (cd "${PROJECT_DIR}" && $COMPOSE_BASE -f "$COMPOSE_FILE" -f "$COMPOSE_OVERRIDE" up -d "$@")
    else
        (cd "${PROJECT_DIR}" && $COMPOSE_BASE -f "$COMPOSE_FILE" up -d "$@")
    fi
}

# With the multi-IDP profile the application must not start before the Zitadel setup has run:
# Zitadel publishes its signing key only after the first token issuance, and an application that
# starts earlier loads an empty key set and waits for its next background refresh. The identity
# providers are therefore started first and the application follows after the Zitadel key-set check.
DEFER_APP_START="false"
if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]]; then
    DEFER_APP_START="true"
fi

# The retry probe is a second container of the application image behind its own compose profile
# (see docker-compose.yml). It is held back until Keycloak answers its readiness endpoint: the probe
# counts failed HTTP attempts in its log, so its one working issuer must load at the first attempt.
PROBE_SERVICE="token-sheriff-retry-probe"
PROBE_ENABLED="false"
PROBE_PORT="${RETRY_PROBE_HTTPS_PORT:-10444}"
if [[ "$COMPOSE_PROFILES" == *"retry-probe"* ]]; then
    PROBE_ENABLED="true"
    # The probe writes its own log file, into a directory of its own. Every start gives it a new file:
    # it is appended to, and the test counts lines. A probe of an interrupted earlier start, which is
    # removed only when the probe is held back below, writes to the file it holds and not to this one.
    export RETRY_PROBE_LOG_DIR="${RETRY_PROBE_LOG_DIR:-${PROJECT_DIR}/target/retry-probe}"
    writable_file_for_containers "${RETRY_PROBE_LOG_DIR}/quarkus.log"
fi

# The log file of the application under test, and for the `jfr` image its recording, which the JFR
# overlay mounts from target/jfr-output. A start that finds the application running keeps the files that
# are there: Compose keeps a container whose configuration is unchanged, and that container goes on
# writing. It replaces the container when the image or the log directory has changed, and the
# replacement needs its files too, so a missing one is created. With the multi-IDP profile the
# application is held back and started anew.
APP_FILES="replace"
if [[ "$DEFER_APP_START" != "true" ]] && service_running "$APP_SERVICE"; then
    APP_FILES="keep"
fi
writable_file_for_containers "${LOG_TARGET_DIR}/quarkus.log" "$APP_FILES"
if [[ "$DOCKER_IMAGE_TAG" == "jfr" ]]; then
    writable_file_for_containers "${PROJECT_DIR}/target/jfr-output/jwt-profile.jfr" "$APP_FILES"
fi

# Services that the first `up` call must not start yet, as `--scale <service>=0` arguments.
HELD_BACK=()
if [[ "$DEFER_APP_START" == "true" ]]; then
    HELD_BACK+=(--scale "${APP_SERVICE}=0")
fi
if [[ "$PROBE_ENABLED" == "true" ]]; then
    HELD_BACK+=(--scale "${PROBE_SERVICE}=0")
fi

# Prints "<id> <own|other> <service>" for every container of the Compose project, one per line: the running
# ones, with `-a` as `$1` the stopped ones too. "own" are those of this module, "other" those of another
# checkout. Fails when docker does not answer, so that a caller does not take "no answer" for "no
# container". The owner is compared as foreign_stack_owners compares it, by its physical directory: the
# label holds the directory `docker compose up` was called from.
project_containers() {
    local listing id service directory own_dir owner
    own_dir="$(physical_dir "$PROJECT_DIR")"
    # shellcheck disable=SC2086 # $1 is empty or the one flag -a
    listing="$(docker ps ${1:-} --no-trunc \
        --filter "label=com.docker.compose.project=${COMPOSE_PROJECT_NAME:-$(basename "$PROJECT_DIR")}" \
        --format '{{.ID}} {{.Label "com.docker.compose.service"}} {{.Label "com.docker.compose.project.working_dir"}}' \
        2>/dev/null)" || return 1
    while read -r id service directory; do
        [[ -z "$id" ]] && continue
        owner="other"
        if [[ "$(physical_dir "$directory")" == "$own_dir" ]]; then
            owner="own"
        fi
        echo "$id $owner $service"
    done <<< "$listing"
}

# Prints the id of the container of a compose service, or nothing: that of this module, running or not,
# else one of another checkout that this start has started again (see below).
service_container() {
    local id owner service other=""
    while read -r id owner service; do
        [[ "$service" == "$1" ]] || continue
        if [[ "$owner" == "own" ]]; then
            echo "$id"
            return 0
        elif started_again "$id"; then
            other="$id"
        fi
    done <<< "$(project_containers -a 2>/dev/null)"
    echo "$other"
}

# Tells whether the list `$1` of project_containers holds the container `$2`.
lists_container() {
    grep -q -- "^$2 " <<< "$1"
}

# Prints "<id> <time>" with the time the container `$1` was last started.
start_of() {
    docker inspect --format '{{.Id}} {{.State.StartedAt}}' "$1" 2>/dev/null
}

# The containers before this start: those that ran, and all of them. A start that fails stops what it
# started and nothing else. A container that ran before the call belongs to its caller and goes on
# running; one that was there but stopped is stopped again. That holds for a stopped container of another
# checkout too: Compose knows the project only, and starts such a container again when its configuration is
# the same, as that of the identity providers is. When docker does not answer here, the cleanup stops
# nothing.
BEFORE_KNOWN="true"
RUNNING_BEFORE="$(project_containers)" || BEFORE_KNOWN="false"
EXISTING_BEFORE="$(project_containers -a)" || BEFORE_KNOWN="false"
# When the containers of other checkouts were last started, as "<id> <time>" lines: a changed time tells
# that this start has started one, also when it has ended since.
OTHER_STARTS_BEFORE="$(awk '$2 == "other" { print $1 }' <<< "$EXISTING_BEFORE" | while read -r id; do
    start_of "$id" || true
done)"
STACK_TOUCHED="false"

# Tells whether this start has started the container `$1` of another checkout, one that was there and did
# not run before.
started_again() {
    local before now
    lists_container "$RUNNING_BEFORE" "$1" && return 1
    before="$(grep -- "^$1 " <<< "$OTHER_STARTS_BEFORE")" || return 1
    now="$(start_of "$1")" || return 1
    [[ -n "$now" && "$now" != "$before" ]]
}

# Runs when the script ends. After a failure that follows the first `up`, it writes the log of every
# service to a file and then stops the containers this start started: it removes those it created and
# stops those that were there, stopped, before. Nothing else stops them: the stop execution of the
# pom.xml is bound to post-integration-test, which Maven does not reach after a failed start, and the
# containers would hold the ports of every later run of every checkout. It works on container ids and
# never on the Compose project, which this checkout shares with every other one.
# KEEP_STACK_ON_FAILURE=true leaves the containers as they are, for a look at them.
cleanup_failed_start() {
    local status=$?
    if [[ $status -eq 0 || "$STACK_TOUCHED" != "true" ]]; then
        return
    fi
    trap - EXIT
    # Neither a second signal nor an output that nobody reads any more must end the cleanup half way
    trap '' INT TERM HUP PIPE
    set +e
    local stamp now id owner service log_file
    local created=() restarted=() started_services=() replaced=()
    stamp="$(date +"%Y-%m-%d_%H-%M-%S")"
    echo ""
    echo "The start failed (exit code ${status})."
    if ! now="$(project_containers -a)"; then
        echo "docker does not say which containers there are: no log is written and nothing is stopped."
        echo "Look at them with 'docker ps -a' and stop the stack of this checkout with: ${SCRIPT_DIR}/stop-integration-container.sh"
        return
    fi
    echo "Logs of the services:"
    while read -r id owner service; do
        [[ -z "$id" ]] && continue
        # Of another checkout only a container that this start brought back to life counts
        if [[ "$owner" == "other" ]] && ! started_again "$id"; then
            continue
        fi
        # Starts with "app-logs-", so the CI upload glob target/app-logs-*.txt picks it up
        log_file="${LOG_TARGET_DIR}/app-logs-start-failure-${service}-${stamp}.txt"
        docker logs "$id" >"$log_file" 2>&1
        echo "  ${log_file}"
        if lists_container "$RUNNING_BEFORE" "$id"; then
            continue
        fi
        started_services+=("$service")
        if lists_container "$EXISTING_BEFORE" "$id"; then
            restarted+=("$id")
        else
            created+=("$id")
        fi
    done <<< "$now"
    if [[ "$BEFORE_KNOWN" != "true" ]]; then
        echo "docker did not say which containers ran before this start: nothing is stopped."
        echo "Look at them with 'docker ps -a' and stop the stack of this checkout with: ${SCRIPT_DIR}/stop-integration-container.sh"
        return
    fi
    while read -r id owner service; do
        if [[ -n "$id" ]] && ! lists_container "$now" "$id"; then
            replaced+=("$service")
        fi
    done <<< "$RUNNING_BEFORE"
    if [[ ${#replaced[@]} -gt 0 ]]; then
        echo "The start itself removed or replaced containers that ran before (${replaced[*]}): they do not run any more."
    fi
    if [[ "${KEEP_STACK_ON_FAILURE:-false}" == "true" ]]; then
        echo "KEEP_STACK_ON_FAILURE=true: the containers are left as they are."
        echo "Stop them before the next run with: ${SCRIPT_DIR}/stop-integration-container.sh"
        return
    fi
    if [[ ${#started_services[@]} -eq 0 ]]; then
        echo "This start started no container that is still there: nothing is stopped."
        return
    fi
    echo "Stopping the containers this start started (${started_services[*]}); those that ran before are kept..."
    local stopped="true"
    if [[ ${#restarted[@]} -gt 0 ]]; then
        docker stop "${restarted[@]}" >/dev/null || stopped="false"
    fi
    if [[ ${#created[@]} -gt 0 ]]; then
        docker rm --force --volumes "${created[@]}" >/dev/null || stopped="false"
    fi
    if [[ "$stopped" != "true" ]]; then
        echo "docker could not stop all of them. Stop the stack of this checkout with: ${SCRIPT_DIR}/stop-integration-container.sh"
    fi
    echo "Set KEEP_STACK_ON_FAILURE=true to keep the containers of a failed start."
}
trap cleanup_failed_start EXIT
# A signal ends the script through `exit`, so that the cleanup above runs for an interrupted start too,
# as one Maven ends at its timeout. So does the write to an output whose reader is gone.
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
trap 'exit 141' PIPE

# Where the log of a service that did not start is found: the cleanup above removes the container
LOGS_HINT="the files app-logs-start-failure-<service>-<time>.txt in ${LOG_TARGET_DIR}, written below"

echo "Starting Docker containers (Quarkus $MODE + Keycloak${PROFILE_INFO})..."
echo "Quarkus logs will be written to: ${LOG_TARGET_DIR}/quarkus.log"
if [[ -n "$COMPOSE_OVERRIDE" ]]; then
    echo "Using compose overlay: $COMPOSE_OVERRIDE"
fi
if [[ "$DEFER_APP_START" == "true" ]]; then
    echo "Starting the identity providers first; ${APP_SERVICE} follows after the Zitadel setup"
fi
STACK_TOUCHED="true"
compose_up "${HELD_BACK[@]}"

# Every readiness wait below calls curl with --fail, so only an HTTP success status ends the wait:
# without it curl exits 0 on a 503, and an endpoint that answers DOWN would count as ready. curl is
# the condition of an `if`, so its non-zero exit does not trip `set -e`; the loop polls on until its
# own timeout.
# Each call is bounded with --max-time: a host port that is published but not forwarded neither answers
# nor refuses, and an unbounded curl would turn a wait of 120 attempts into one of ten minutes.

# Wait for Keycloak to be ready first. When the application start is deferred, nothing in the
# `up` call above waits for Keycloak's health check, so this loop covers the whole Keycloak start.
echo "Waiting for Keycloak to be ready..."
for ((i = 1; i <= KEYCLOAK_WAIT_SECONDS; i++)); do
    if curl --max-time 2 -k -s --fail https://localhost:1090/health/ready > /dev/null 2>&1; then
        echo "Keycloak is ready!"
        break
    fi
    if [ $i -eq $KEYCLOAK_WAIT_SECONDS ]; then
        explain_unanswered_wait "Keycloak" "$(service_container keycloak)" 1090 \
            "https://localhost:1090/health/ready" "$KEYCLOAK_WAIT_SECONDS" "$LOGS_HINT" ""
        exit 1
    fi
    echo "Waiting for Keycloak... (attempt $i/${KEYCLOAK_WAIT_SECONDS})"
    sleep 1
done

# Wait for Dex to be ready (only when multi-idp profile is active)
if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]]; then
    echo "Waiting for Dex to be ready..."
    for i in {1..30}; do
        if curl --max-time 2 -k -s --fail https://localhost:2556/dex/.well-known/openid-configuration > /dev/null 2>&1; then
            echo "Dex is ready!"
            break
        fi
        if [ $i -eq 30 ]; then
            explain_unanswered_wait "Dex" "$(service_container dex)" 2556 \
                "https://localhost:2556/dex/.well-known/openid-configuration" 30 "$LOGS_HINT" ""
            exit 1
        fi
        echo "Waiting for Dex... (attempt $i/30)"
        sleep 1
    done
fi

# Wait for Zitadel to be ready and run setup (only when multi-idp profile is active)
if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]]; then
    echo "Waiting for Zitadel to be ready..."
    for i in {1..60}; do
        if curl --max-time 2 -s --fail -H "Host: zitadel:8080" http://localhost:3080/debug/ready > /dev/null 2>&1; then
            echo "Zitadel is ready!"
            break
        fi
        if [ $i -eq 60 ]; then
            explain_unanswered_wait "Zitadel" "$(service_container zitadel)" 3080 \
                "http://localhost:3080/debug/ready" 60 "$LOGS_HINT" "" -H "Host: zitadel:8080"
            exit 1
        fi
        echo "Waiting for Zitadel... (attempt $i/60)"
        sleep 1
    done

    # Run Zitadel setup script to configure users, roles, and OIDC app
    echo "Running Zitadel setup script..."
    # Copy PAT from Docker container to host-accessible location
    # Retry because Zitadel may still be writing the PAT file after health check passes
    PAT_CONTAINER=$($COMPOSE_BASE ps -q zitadel)
    mkdir -p /tmp/zitadel-admin-pat
    for i in {1..10}; do
        if docker cp "${PAT_CONTAINER}:/machinekey/zitadel-admin-sa.pat" /tmp/zitadel-admin-pat/ 2>/dev/null; then
            if [ -s /tmp/zitadel-admin-pat/zitadel-admin-sa.pat ]; then
                echo "Admin PAT copied from container"
                break
            fi
        fi
        if [ $i -eq 10 ]; then
            echo "Error: Failed to copy Zitadel admin PAT after 10 attempts"
            exit 1
        fi
        echo "Waiting for Zitadel PAT file... (attempt $i/10)"
        sleep 2
    done

    PAT_FILE=/tmp/zitadel-admin-pat/zitadel-admin-sa.pat \
    OUTPUT_DIR="${PROJECT_DIR}" \
    bash "${PROJECT_DIR}/src/main/docker/zitadel/setup.sh"
    if [ $? -eq 0 ]; then
        echo "Zitadel setup complete!"
    else
        echo "Error: Zitadel setup failed"
        echo "Check Zitadel logs with: docker compose logs zitadel"
        exit 1
    fi

    # Trigger a token issuance to force Zitadel to publish signing keys to JWKS.
    # This must happen BEFORE the Quarkus app loads JWKS, otherwise the app gets
    # an empty key set and won't validate Zitadel tokens until the next refresh.
    SVC_ID=$(grep 'service.client-id' "${PROJECT_DIR}/target/zitadel-credentials.properties" | cut -d= -f2)
    SVC_SECRET=$(grep 'service.client-secret' "${PROJECT_DIR}/target/zitadel-credentials.properties" | cut -d= -f2)
    PROJECT_ID=$(grep 'project.id' "${PROJECT_DIR}/target/zitadel-credentials.properties" | cut -d= -f2)
    curl -s -H "Host: zitadel:8080" -u "${SVC_ID}:${SVC_SECRET}" -X POST http://localhost:3080/oauth/v2/token \
        -d "grant_type=client_credentials&scope=openid" > /dev/null 2>&1
    # Wait for JWKS to contain the key
    for i in {1..15}; do
        KEY_COUNT=$(curl -s -H "Host: zitadel:8080" http://localhost:3080/oauth/v2/keys 2>/dev/null \
            | python3 -c "import sys,json; print(len(json.load(sys.stdin).get('keys',[])))" 2>/dev/null)
        if [ "$KEY_COUNT" -gt 0 ] 2>/dev/null; then
            echo "  Zitadel JWKS: ${KEY_COUNT} key(s) published"
            break
        fi
        sleep 1
    done
fi

# Start what was held back: the application now that the Zitadel key set has been checked, and the
# retry probe now that Keycloak is ready. The call is the plain `up -d` of a run that holds nothing
# back, so the resulting set of containers is the same on every path.
if [[ ${#HELD_BACK[@]} -gt 0 ]]; then
    echo "Starting the held-back services..."
    compose_up
fi

# Wait for Quarkus service to be ready and measure startup time
echo "Waiting for Quarkus service to be ready..."
START_TIME=$(date +%s)
for i in {1..30}; do
    if curl --max-time 2 -k -s --fail https://localhost:10443/q/health/live > /dev/null 2>&1; then
        END_TIME=$(date +%s)
        TOTAL_TIME=$((END_TIME - START_TIME))
        echo "Quarkus service is ready!"
        echo "Actual startup time: ${TOTAL_TIME}s (container + application)"
        break
    fi
    if [ $i -eq 30 ]; then
        explain_unanswered_wait "The Quarkus service" "$(service_container "$APP_SERVICE")" 10443 \
            "https://localhost:10443/q/health/live" 30 "$LOGS_HINT" "$STARTED_PATTERN"
        exit 1
    fi
    echo "Waiting for Quarkus... (attempt $i/30)"
    sleep 1
done

# Wait for the retry probe (only when its compose profile is active). Its readiness check is DOWN by
# design — one of its issuers can never be discovered — so the liveness endpoint is the one to wait for.
if [[ "$PROBE_ENABLED" == "true" ]]; then
    echo "Waiting for the retry probe to be ready..."
    for i in {1..30}; do
        if curl --max-time 2 -k -s --fail "https://localhost:${PROBE_PORT}/q/health/live" > /dev/null 2>&1; then
            echo "Retry probe is ready! Its log is written to: ${RETRY_PROBE_LOG_DIR}/quarkus.log"
            break
        fi
        if [ $i -eq 30 ]; then
            explain_unanswered_wait "The retry probe" "$(service_container "$PROBE_SERVICE")" "$PROBE_PORT" \
                "https://localhost:${PROBE_PORT}/q/health/live" 30 "$LOGS_HINT" "$STARTED_PATTERN"
            exit 1
        fi
        echo "Waiting for the retry probe... (attempt $i/30)"
        sleep 1
    done
fi

# Verify end to end that the application validates a Zitadel token. With the application started
# after the key-set check this normally succeeds on the first attempt; the loop stays as the
# safety net for a key set that was not yet published when the application loaded it.
if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]]; then
    echo "Verifying Zitadel token validation works end-to-end..."
    TOKEN_RESPONSE=$(curl -s -H "Host: zitadel:8080" -u "${SVC_ID}:${SVC_SECRET}" -X POST http://localhost:3080/oauth/v2/token \
        -d "grant_type=client_credentials&scope=openid+urn:zitadel:iam:org:project:id:${PROJECT_ID}:aud" 2>/dev/null)
    TOKEN=$(echo "$TOKEN_RESPONSE" | python3 -c "import sys,json; print(json.load(sys.stdin).get('access_token',''))" 2>/dev/null)
    if [ -n "$TOKEN" ]; then
        for i in {1..30}; do
            STATUS=$(curl -k -s -o /dev/null -w "%{http_code}" -X POST https://localhost:10443/jwt/validate \
                -H "Authorization: Bearer ${TOKEN}" 2>/dev/null)
            if [ "$STATUS" = "200" ]; then
                echo "  Zitadel token validates successfully (attempt $i)"
                break
            fi
            if [ $i -eq 30 ]; then
                echo "  Warning: Zitadel token validation not working after 30s — tests may fail"
            fi
            sleep 1
        done
    else
        echo "  Warning: Could not acquire Zitadel token for validation check"
    fi
fi

# Extract native startup time from logs
NATIVE_STARTUP=$($COMPOSE_BASE logs token-sheriff-integration-tests 2>/dev/null | grep "started in" | sed -n 's/.*started in \([0-9.]*\)s.*/\1/p' | tail -1)
if [ ! -z "$NATIVE_STARTUP" ]; then
    echo "Native app startup: ${NATIVE_STARTUP}s (application only)"
fi

# Show actual image size
IMAGE_SIZE=$(docker images --format "table {{.Repository}}:{{.Tag}}\t{{.Size}}" | grep token-sheriff-integration-tests | awk '{print $2}' | head -1)
if [ ! -z "$IMAGE_SIZE" ]; then
    echo "Image size: ${IMAGE_SIZE} (native image)"
fi

echo ""
echo "JWT Integration Benchmark Environment is running!"
echo ""
echo "Application URLs:"
echo "  Health Check:   https://localhost:10443/q/health"
echo "  Metrics:        https://localhost:10443/q/metrics"
echo "  Keycloak:       https://localhost:1443/auth"
if [[ "$COMPOSE_PROFILES" == *"multi-idp"* ]]; then
echo "  Dex:            https://localhost:2556/dex/.well-known/openid-configuration"
echo "  Zitadel:        http://localhost:3080/.well-known/openid-configuration"
fi
echo ""
echo "Quick test commands:"
echo "  curl -k https://localhost:10443/q/health/live"
echo "  curl -k https://localhost:1090/health/ready"
echo ""
echo "To stop: ./scripts/stop-integration-container.sh"
echo "To view logs: docker compose logs -f"
