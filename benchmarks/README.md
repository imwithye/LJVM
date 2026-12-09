# Benchmarks

Measures the Lucy VM against equivalent Python and C programs. Each benchmark
exists three times (`lucy/`, `python/`, `c/`), written line for line alike and
using floating-point (`double`) arithmetic throughout:

| Benchmark | What it stresses |
|---|---|
| `empty` | Startup only: process start, JVM startup and loading the program |
| `fib` | Recursive function calls: naive `fib(n)` |
| `loop` | Instruction dispatch: a `while` loop with arithmetic |
| `taylor` | Mixed loops and calls: `sin` by Taylor series, like `example/sin_and_cos.ly` |
| `sort` | Array reads and writes: bubble sort of a 32-element array, `n` times |

The workload size `n` is read from stdin, so the C compiler cannot compute the
result ahead of time. `run.sh` checks that the Lucy, Python and C outputs match
before timing anything.

## Running

In Docker (recommended; needs only Docker):

```sh
benchmarks/docker.sh -s                 # all benchmarks on JDK 21, save a result file
benchmarks/docker.sh -j 25 -s           # same on JDK 25
benchmarks/docker.sh -r 3 fib loop      # a subset, 3 runs each, print only
```

Set `DOCKER="sudo docker"` if your user cannot reach the Docker daemon.

Directly on the host (needs JDK 17+, Python 3 (`PYTHON`, default `python3`) and
a C compiler (`CC`, default `cc`)):

```sh
benchmarks/run.sh -s
```

Options of `run.sh` (also accepted by `docker.sh`):

| Option | Meaning |
|---|---|
| `-r RUNS` | Timed runs per program, median reported (default 5) |
| `-s` | Save the report as `results/<UTC date-time>-jdk<N>.md` |
| `-o FILE` | Save the report to `FILE` |
| `-n` | Skip rebuilding the jar (by default it is rebuilt, so VM changes are measured) |
| `BENCH...` | Only these benchmarks (`empty` always runs, for the startup time) |

Every saved report records the commit (`-dirty` when the tree has uncommitted
changes), CPU, OS, JDK and compiler, so runs can be compared over time. Two
back-to-back runs of `fib` differed by about 3%, so treat smaller differences
as noise.

## Method

- Each program runs `-r` times as a separate process; the median wall time is reported.
- **Lucy net** subtracts the `empty` program's time, removing JVM startup (~0.5 s).
  **Python net** does the same for interpreter startup (~20 ms). Both run each
  workload once per process.
- A single C run is too short to time reliably, so each C process repeats the
  workload `C reps` times (n is read through a `volatile` and results are
  accumulated, so the repeats cannot be optimized away). **C per run** is the
  time minus C `empty`, divided by `C reps`.
- Lucy runs each workload once, so JIT warm-up is part of its time, as it is
  for a real Lucy program.
- Sizes changed over time as the VM got faster: `fib` used n=23, then n=27;
  since then every workload is sized to run for roughly a second in Lucy
  (fib 30, loop 5,000,000, taylor 20,000, sort 6,000). With shorter runs, JIT
  warm-up varied more than the changes being measured: three runs of the same
  jar gave a fib(27) net time of 75, 144 and 177 ms. Compare results only for
  the same `n`; each report lists it.
- For comparing two versions of the VM, an interleaved A/B (alternating runs of
  both jars, median of each) is more reliable than two separate reports.

## Notes on the language

Two VM limitations shaped the workloads:

- Numbers of 2^31 or more print in scientific notation (e.g. `9.99998E11`),
  because `NumberValue.stringValue()` checks for integers via `intValue()`.
- `math::floor` and `std::int` convert through a Java `int`, so results above
  2^31 - 1 are clamped.

All benchmark outputs are kept below 2^31 for that reason.

## Results

See [`results/`](results/). Observations from the first run, before any
optimization ([2026-12-09-jdk21](results/2026-12-09-jdk21.md)):

- A Lucy function call costs about 37 µs (`fib(23)` makes ~93k calls in 3.4 s),
  while a plain loop instruction costs about 100 ns. A likely cause, not yet
  confirmed with a profiler: every call starts with an empty register scope, and
  `Machine.getRegister()` creates each register by throwing and catching
  `UndefinedException`, whose stack trace grows with recursion depth.
- Code that stays inside one function (`loop`, `sort`) is roughly 200-400x
  slower than C `-O2`; call-heavy code (`fib`, `taylor`) is thousands of times slower.
