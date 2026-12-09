#!/usr/bin/env bash
# Run benchmarks/run.sh inside an eclipse-temurin container with gcc and
# python3, so results do not depend on the host's JDK, Python and compiler.
#
# Usage: benchmarks/docker.sh [-j JDK] [run.sh options...]
#
#   -j JDK    eclipse-temurin image tag (default 21), e.g. 17, 25
#
# Examples:
#   benchmarks/docker.sh -s                 # all benchmarks, save a result file
#   benchmarks/docker.sh -j 25 -s -r 3 fib  # JDK 25, fib only, 3 runs
#
# Uses `docker`; set DOCKER="sudo docker" if your user cannot reach the daemon.
# Maven downloads are cached in the docker volume "ljvm-m2".
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DOCKER="${DOCKER:-docker}"
JDK=21

if [[ "${1:-}" == "-j" ]]; then
    JDK="$2"
    shift 2
fi

# shellcheck disable=SC2086
exec $DOCKER run --rm -i \
    -v "$ROOT":/src -v ljvm-m2:/root/.m2 -w /src \
    -e BENCH_NOTE="${BENCH_NOTE:-Docker eclipse-temurin:$JDK}" \
    -e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)" \
    "eclipse-temurin:$JDK" bash -c '
        set -e
        apt-get update -qq >/dev/null
        apt-get install -y -qq gcc libc6-dev git python3 >/dev/null 2>&1
        git config --global --add safe.directory /src
        status=0
        benchmarks/run.sh "$@" || status=$?
        # Files created in the container belong to root; hand them back.
        chown -R "$HOST_UID:$HOST_GID" target benchmarks/results 2>/dev/null || true
        exit $status' _ "$@"
