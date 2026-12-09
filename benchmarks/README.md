# Benchmarks

Measures the Lucy VM against equivalent C programs. Each benchmark exists twice,
written line for line alike and using `double` arithmetic on both sides:

| Benchmark | What it stresses |
|---|---|
| `empty` | Startup only: process start, JVM startup and loading the program |
| `fib` | Recursive function calls: naive `fib(n)` |
| `loop` | Instruction dispatch: a `while` loop with arithmetic |
| `taylor` | Mixed loops and calls: `sin` by Taylor series, like `example/sin_and_cos.ly` |
| `sort` | Array reads and writes: bubble sort of a 32-element array, `n` times |

The workload size `n` is read from stdin, so the C compiler cannot compute the
result ahead of time. `run.sh` checks that the Lucy and C outputs match before
timing anything.

## Running

```sh
benchmarks/run.sh                     # all benchmarks, 5 runs each, print a report
benchmarks/run.sh -r 3 fib loop       # a subset, 3 runs each
benchmarks/run.sh -o benchmarks/results/$(date +%F)-jdk21.md
```

Requires JDK 17+ and a C compiler (`CC`, default `cc`). The jar is built with
`./mvnw` if `target/lucy-0.2.1.jar` is missing; rebuild it yourself after
changing the VM.

The recorded results were produced in a container:

```sh
docker run --rm -v "$PWD":/src -w /src -e BENCH_NOTE="Docker eclipse-temurin:21" \
  eclipse-temurin:21 bash -c 'apt-get update -qq && apt-get install -y -qq gcc libc6-dev git >/dev/null \
  && git config --global --add safe.directory /src && benchmarks/run.sh -o benchmarks/results/<file>.md'
```

## Method

- Each program runs `-r` times as a separate process; the median wall time is reported.
- **Lucy net** subtracts the `empty` program's time, removing JVM startup (~0.5 s).
- A single C run is too short to time reliably, so each C process repeats the
  workload `C reps` times (n is read through a `volatile` and results are
  accumulated, so the repeats cannot be optimized away). **C per run** is the
  time minus C `empty`, divided by `C reps`.
- Lucy runs each workload once, so JIT warm-up is part of its time, as it is
  for a real Lucy program.

## Notes on the language

Two VM limitations shaped the workloads:

- Numbers of 2^31 or more print in scientific notation (e.g. `9.99998E11`),
  because `NumberValue.stringValue()` checks for integers via `intValue()`.
- `math::floor` and `std::int` convert through a Java `int`, so results above
  2^31 - 1 are clamped.

All benchmark outputs are kept below 2^31 for that reason.

## Results

See [`results/`](results/). Observations from the first run
([2026-12-09-jdk21](results/2026-12-09-jdk21.md)):

- A Lucy function call costs about 37 µs (`fib(23)` makes ~93k calls in 3.4 s),
  while a plain loop instruction costs about 100 ns. A likely cause, not yet
  confirmed with a profiler: every call starts with an empty register scope, and
  `Machine.getRegister()` creates each register by throwing and catching
  `UndefinedException`, whose stack trace grows with recursion depth.
- Code that stays inside one function (`loop`, `sort`) is roughly 200-400x
  slower than C `-O2`; call-heavy code (`fib`, `taylor`) is thousands of times slower.
