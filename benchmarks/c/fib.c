#include <stdio.h>

static double fib(double n) {
    if (n < 2) {
        return n;
    } else {
        return fib(n - 1) + fib(n - 2);
    }
}

static double run(double n) {
    return fib(n);
}

/* Input: "n reps". The workload runs reps times so the C time is well above
 * timer and process-start noise; run.sh divides by reps. n is read through a
 * volatile and every result is accumulated, so the compiler can neither hoist
 * the work out of the repeat loop nor drop earlier repetitions. */
int main(void) {
    double n, reps;
    if (scanf("%lf %lf", &n, &reps) != 2) return 1;
    volatile double vn = n;
    double result = 0;
    for (double r = 0; r < reps; r++) {
        result += run(vn);
    }
    printf("%.0f\n", result / reps);
    return 0;
}
