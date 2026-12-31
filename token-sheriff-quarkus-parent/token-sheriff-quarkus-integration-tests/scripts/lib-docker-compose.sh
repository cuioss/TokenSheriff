#!/bin/bash
# Shared helpers for resolving the Docker Compose command and probing the daemon.
# Source this file: `source "$(dirname "$0")/lib-docker-compose.sh"`
#
# Rationale: not every host wires the Compose v2 plugin into the docker CLI
# (`docker compose`). Rancher Desktop, for example, ships the standalone
# `docker-compose` binary instead. Hardcoding `docker compose` makes it fail
# with "unknown shorthand flag: 'f'" because docker parses `-f` as a top-level
# option. Resolve whichever form is actually available.

# Prints the working compose invocation (either "docker compose" or
# "docker-compose"), or nothing if neither is available. Returns non-zero when
# no compose command exists.
resolve_compose_cmd() {
    if docker compose version >/dev/null 2>&1; then
        echo "docker compose"
        return 0
    fi
    if command -v docker-compose >/dev/null 2>&1; then
        echo "docker-compose"
        return 0
    fi
    return 1
}

# Returns 0 when the Docker daemon is reachable, non-zero otherwise.
docker_daemon_up() {
    docker info >/dev/null 2>&1
}

# Prints the directory `$1` without symbolic links, or `$1` as it is when it does not exist (any more).
physical_dir() {
    (cd "$1" 2>/dev/null && pwd -P) || echo "$1"
}

# Prints the module directories, one per line, of the worktrees other than `$1` whose containers of this
# Compose project are running, or nothing when there are none.
# Returns non-zero when docker does not tell: then nobody knows whose stack is running, and the caller must
# neither start nor stop one.
#
# Rationale: Compose names the project after the module directory, which is the same in every checkout and
# git worktree. The containers, the image tags and the host ports are therefore shared, and an `up` or
# `down` of one worktree replaces or removes the containers of another. Compose labels each container with
# the directory it was started from, and that names its owner.
foreign_stack_owners() {
    local own_dir running owner
    own_dir="$(physical_dir "$1")"
    running="$(docker ps \
        --filter "label=com.docker.compose.project=${COMPOSE_PROJECT_NAME:-$(basename "$1")}" \
        --format '{{.Label "com.docker.compose.project.working_dir"}}' 2>/dev/null)" || return 1
    while IFS= read -r owner; do
        if [[ -n "$owner" && "$(physical_dir "$owner")" != "$own_dir" ]]; then
            echo "$owner"
        fi
    done <<< "$running" | sort -u
}

# Fails, with a message, unless the value `$2` of the variable `$1` is a positive decimal number.
require_positive_number() {
    if [[ ! "$2" =~ ^[1-9][0-9]*$ ]]; then
        echo "Error: $1=$2 is not a positive number"
        return 1
    fi
}

# Says whose stack is running and how to end it. `$1` is the output of foreign_stack_owners, `$2` the
# directory of the caller. The caller has set COMPOSE_BASE to the Compose command of this machine.
print_foreign_stack() {
    local owner
    while IFS= read -r owner; do
        echo "The running integration stack belongs to ${owner}"
        printf '  Its owner ends it with: %q\n' "${owner}/scripts/stop-integration-container.sh"
        if [[ ! -d "$owner" ]]; then
            echo "  That directory no longer exists. Once nobody uses the stack, remove it with:"
            printf '  %s -p %q --profile "*" down\n' "${COMPOSE_BASE}" "${COMPOSE_PROJECT_NAME:-$(basename "$2")}"
        fi
    done <<< "$1"
}

# Prints what Docker knows of the container `$1`: the status of its health check (`healthy`, `unhealthy`,
# `starting`), or for a container without one the state of the container (`running`, `exited`, …), or
# `missing` for an empty id or a container that is gone.
#
# A container without a health check that is running tells nothing about the service in it. For such a
# container `$2` is a pattern for the line its log holds once the service has started: a running container
# with that line is reported as `started`.
container_state() {
    local id="$1" started_pattern="${2:-}" state
    if [[ -z "$id" ]]; then
        echo "missing"
        return 0
    fi
    state="$(docker inspect \
        --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$id" 2>/dev/null)"
    if [[ -z "$state" ]]; then
        echo "missing"
        return 0
    fi
    if [[ "$state" == "running" && -n "$started_pattern" ]] \
        && docker logs "$id" 2>&1 | grep -Eq -- "$started_pattern"; then
        state="started"
    fi
    echo "$state"
}

# Says why a wait for a service on a host port ended without an answer, as the last lines of a failed start.
# The wait alone cannot tell a service that did not start from a host port that is not forwarded: both give
# no answer. Docker can, so it is asked for the container, and the port is asked once more for any answer.
#
#   $1  name of the service for the reader ("Keycloak")
#   $2  id of its container, empty when there is none
#   $3  host port the wait polled
#   $4  URL the wait polled
#   $5  how often the wait asked
#   $6  where the log of the service is found
#   $7  pattern of the log line of a started service, for a container without a health check, or empty
#   $8… further arguments for curl, as a Host header
#
# The host port is named as the likely cause only when the container is healthy (or started) and the port
# gave no HTTP answer at all. A port that answers, with whatever status, is forwarded, and the service is the
# cause. The two cannot always be told apart from outside: a port that is not forwarded can take the
# connection and end it in the TLS handshake, as a service does that fails there, and the health check of
# Keycloak opens a socket only. So the lines give what curl says and name the log of the service.
explain_unanswered_wait() {
    local name="$1" container="$2" port="$3" url="$4" attempts="$5" logs_hint="$6" started_pattern="$7"
    shift 7
    local state answer http_code curl_error=""
    state="$(container_state "$container" "$started_pattern")"
    # The status is the last line of the answer; what curl says about a failure stands before it.
    answer="$(curl -k -sS -o /dev/null -m 6 -w '\n%{http_code}' "$@" "$url" 2>&1 || true)"
    http_code="${answer##*$'\n'}"
    if [[ "$answer" == *$'\n'* ]]; then
        curl_error="${answer%$'\n'*}"
        curl_error="${curl_error//$'\n'/ }"
        curl_error="${curl_error%"${curl_error##*[![:space:]]}"}"
    fi
    [[ "$http_code" =~ ^[0-9]{3}$ ]] || http_code="000"
    if [[ "$http_code" == "000" && ( "$state" == "healthy" || "$state" == "started" ) ]]; then
        echo "Error: host port ${port} did not answer in ${attempts} attempts, while the container of ${name} is ${state}"
        if [[ -n "${curl_error// /}" ]]; then
            echo "curl says: ${curl_error}"
        fi
        echo "The likely cause is the port forwarding of this machine, not ${name}: another run then does not help."
        echo "A ${name} that takes the connection and sends no HTTP answer reads the same. Its log: ${logs_hint}"
        echo "Check the port with: curl -k -m 6 ${url}"
        echo "See AGENTS.md, 'One Integration Stack per Machine'."
    else
        echo "Error: ${name} was not ready after ${attempts} attempts (container: ${state}, HTTP status of ${url}: ${http_code})"
        echo "Its log: ${logs_hint}"
    fi
}
