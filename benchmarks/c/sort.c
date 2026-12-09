#include <stdio.h>

static double sort_once(double k) {
    double a[32] = {0};
    double size = 32;
    double i = 0;
    while (i < size) {
        a[(int) i] = size - i + k;
        i = i + 1;
    }
    i = 0;
    while (i < size) {
        double j = 0;
        while (j < size - 1 - i) {
            int x = (int) j;
            if (a[x] > a[x + 1]) {
                double t = a[x];
                a[x] = a[x + 1];
                a[x + 1] = t;
            }
            j = j + 1;
        }
        i = i + 1;
    }
    return a[0] * 100 + a[31];
}

static double run(double n) {
    double check = 0;
    double k = 0;
    while (k < n) {
        check = check + sort_once(k);
        k = k + 1;
    }
    return check;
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
