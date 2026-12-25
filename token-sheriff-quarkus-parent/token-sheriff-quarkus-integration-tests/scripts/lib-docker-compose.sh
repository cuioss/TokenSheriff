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
