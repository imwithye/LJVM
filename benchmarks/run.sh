#!/usr/bin/env bash
# Benchmark the Lucy VM against equivalent Python and C programs.
#
# Usage: benchmarks/run.sh [-r RUNS] [-s | -o RESULT.md] [-n] [BENCH...]
#
#   -r RUNS   timed runs per program; the median is reported (default 5)
#   -s        save the report to benchmarks/results/<UTC time>-jdk<N>.md
#   -o FILE   save the report to FILE
#   -n        do not rebuild the Lucy jar first (default: rebuild with ./mvnw)
#   BENCH     subset of benchmarks to run (default: all; empty always runs)
#
# Requires: JDK 17+, Python 3 (PYTHON, default python3) and a C compiler
# (CC, default cc). Set BENCH_NOTE to add a note to the report
# (e.g. "Docker eclipse-temurin:21").
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BENCH_DIR="$ROOT/benchmarks"
JAR="$ROOT/target/lucy-0.2.1.jar"
CC="${CC:-cc}"
PYTHON="${PYTHON:-python3}"
RUNS=5
OUT=""
SAVE=0
REBUILD=1

# name:n:reps
#   n     workload size, read from stdin by the Lucy, Python and C programs
#   reps  how many times the C program repeats the workload in one process,
#         so its time is well above timer and process-start noise
BENCHMARKS=(
    "empty:1:1"
    "fib:27:1000"
    "loop:1000000:100"
    "taylor:5000:500"
    "sort:2000:100"
)

while getopts "r:o:snh" opt; do
    case "$opt" in
        r) RUNS="$OPTARG" ;;
        o) OUT="$OPTARG" ;;
        s) SAVE=1 ;;
        n) REBUILD=0 ;;
        *) sed -n '2,14p' "$0"; exit 1 ;;
    esac
done
shift $((OPTIND - 1))
SELECTED=("$@")

BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT

log() { echo "$@" >&2; }

if [[ "$REBUILD" == 1 || ! -f "$JAR" ]]; then
    log "Building $JAR ..."
    (cd "$ROOT" && ./mvnw -B -q -ntp package -DskipTests) >&2
fi

if [[ "$SAVE" == 1 && -z "$OUT" ]]; then
    jdk=$(java -version 2>&1 | head -1 | sed -E 's/.*version "([0-9]+).*/\1/')
    OUT="$BENCH_DIR/results/$(date -u +%Y-%m-%d-%H%M%S)-jdk$jdk.md"
fi

# time_us INPUT CMD... -> elapsed microseconds of one run
time_us() {
    local input="$1"; shift
    local start end
    start=$(date +%s%N)
    echo "$input" | "$@" >/dev/null
    end=$(date +%s%N)
    echo $(( (end - start) / 1000 ))
}

# median_us INPUT CMD... -> median elapsed microseconds over RUNS runs
median_us() {
    local input="$1"; shift
    local samples=()
    for ((r = 0; r < RUNS; r++)); do
        samples+=("$(time_us "$input" "$@")")
    done
    printf '%s\n' "${samples[@]}" | sort -n |
        awk '{a[NR] = $1} END {print (NR % 2) ? a[(NR + 1) / 2] : int((a[NR / 2] + a[NR / 2 + 1]) / 2)}'
}

# fmt_ms MICROSECONDS [DIVISOR] [DECIMALS]
fmt_ms() { awk -v us="$1" -v d="${2:-1}" -v p="${3:-1}" 'BEGIN { printf "%.*f", p, us / d / 1000 }'; }
# slowdown LUCY_US OTHER_US [REPS] -> "123x" (two decimals below 10x)
slowdown() {
    awk -v a="$1" -v b="$2" -v r="${3:-1}" 'BEGIN {
        if (a <= 0 || b <= 0) { print "n/a"; exit }
        x = a / (b / r)
        if (x < 10) printf "%.2fx", x; else printf "%.0fx", x
    }'
}

rows=()
lucy_start=""; py_start=""; o0_start=""; o2_start=""
for entry in "${BENCHMARKS[@]}"; do
    IFS=: read -r name n reps <<<"$entry"
    if [[ "$name" != "empty" && ${#SELECTED[@]} -gt 0 && ! " ${SELECTED[*]} " =~ " $name " ]]; then
        continue
    fi
    log "== $name (n=$n, C reps=$reps)"

    java -jar "$JAR" -c "$BENCH_DIR/lucy/$name.ly" -o "$BUILD/$name.lyo" >&2
    "$CC" -O0 -o "$BUILD/$name.O0" "$BENCH_DIR/c/$name.c" -lm
    "$CC" -O2 -o "$BUILD/$name.O2" "$BENCH_DIR/c/$name.c" -lm

    lucy_out=$(echo "$n" | java -jar "$JAR" "$BUILD/$name.lyo")
    py_out=$(echo "$n" | "$PYTHON" "$BENCH_DIR/python/$name.py")
    c_out=$(echo "$n 1" | "$BUILD/$name.O2")
    if [[ "$lucy_out" != "$c_out" || "$py_out" != "$c_out" ]]; then
        log "Output mismatch for $name: lucy=$lucy_out python=$py_out c=$c_out"
        exit 1
    fi

    lucy_us=$(median_us "$n" java -jar "$JAR" "$BUILD/$name.lyo")
    py_us=$(median_us "$n" "$PYTHON" "$BENCH_DIR/python/$name.py")
    o0_us=$(median_us "$n $reps" "$BUILD/$name.O0")
    o2_us=$(median_us "$n $reps" "$BUILD/$name.O2")

    if [[ "$name" == "empty" ]]; then
        lucy_start="$lucy_us"; py_start="$py_us"; o0_start="$o0_us"; o2_start="$o2_us"
        log "   startup: lucy=$(fmt_ms "$lucy_us")ms python=$(fmt_ms "$py_us")ms c-O0=$(fmt_ms "$o0_us")ms c-O2=$(fmt_ms "$o2_us")ms"
        rows+=("| $name | $n | $lucy_out | $(fmt_ms "$lucy_us") | - | $(fmt_ms "$py_us") | - | - | - | - | - | - | - |")
        continue
    fi
    if [[ -z "$lucy_start" ]]; then
        log "The empty benchmark must run first to measure startup time"
        exit 1
    fi

    # Workload time: subtract the same implementation's startup; for C also
    # divide by reps to get the time of one workload run.
    lucy_net=$(( lucy_us - lucy_start ))
    py_net=$(( py_us - py_start ))
    o0_net=$(( o0_us - o0_start ))
    o2_net=$(( o2_us - o2_start ))
    o0_each=$(fmt_ms "$o0_net" "$reps" 3)
    o2_each=$(fmt_ms "$o2_net" "$reps" 3)
    log "   lucy=$(fmt_ms "$lucy_net")ms python=$(fmt_ms "$py_net")ms c-O0=${o0_each}ms c-O2=${o2_each}ms per run, output=$lucy_out"
    rows+=("| $name | $n | $lucy_out | $(fmt_ms "$lucy_us") | $(fmt_ms "$lucy_net") | $(fmt_ms "$py_us") | $(fmt_ms "$py_net") | $reps | $o0_each | $o2_each | $(slowdown "$lucy_net" "$py_net") | $(slowdown "$lucy_net" "$o0_net" "$reps") | $(slowdown "$lucy_net" "$o2_net" "$reps") |")
done

cpu=$(grep -m1 "model name" /proc/cpuinfo 2>/dev/null | cut -d: -f2- | sed 's/^ *//' || true)
[[ -z "$cpu" ]] && cpu=$(sysctl -n machdep.cpu.brand_string 2>/dev/null || echo unknown)

report=$(cat <<EOF
# Lucy VM benchmark

- Date: $(date -u +"%Y-%m-%d %H:%M UTC")
- Commit: $(git -C "$ROOT" describe --always --dirty 2>/dev/null || echo unknown)
- CPU: $cpu ($(getconf _NPROCESSORS_ONLN 2>/dev/null || echo "?") cores)
- OS: $(uname -sr)
- Java: $(java -version 2>&1 | head -1)
- Python: $("$PYTHON" --version 2>&1)
- C compiler: $("$CC" --version | head -1)
- Runs per program: $RUNS (median reported)${BENCH_NOTE:+
- Note: $BENCH_NOTE}

All times are wall-clock milliseconds.

- **Lucy total**: one \`java -jar\` process, including JVM startup.
- **Lucy net**: Lucy total minus the \`empty\` program's time (JVM startup and
  program loading), i.e. the time spent running the workload once.
- **Python total / net**: one \`python3\` process, and the same minus the Python
  \`empty\` time (interpreter startup).
- **C per run**: each C process repeats the workload \`C reps\` times; its time
  minus the C \`empty\` time, divided by \`C reps\`.
- **Lucy / X**: Lucy net divided by X's time for one workload run; below 1x
  means Lucy is faster.

| Benchmark | n | Output | Lucy total | Lucy net | Python total | Python net | C reps | C -O0 per run | C -O2 per run | Lucy / Python | Lucy / C -O0 | Lucy / C -O2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
$(printf '%s\n' "${rows[@]}")
EOF
)

echo "$report"
if [[ -n "$OUT" ]]; then
    mkdir -p "$(dirname "$OUT")"
    echo "$report" > "$OUT"
    log "Wrote $OUT"
fi
