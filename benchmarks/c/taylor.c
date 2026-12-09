#include <math.h>
#include <stdio.h>

static double power(double x, double e) {
    double result = 1;
    while (e > 0) {
        result = result * x;
        e = e - 1;
    }
    return result;
}

static double factorial(double n) {
    double result = 1;
    while (n > 1) {
        result = result * n;
        n = n - 1;
    }
    return result;
}

static double lsin(double x) {
    double sum = 0;
    double i = 0;
    int sign = 1;
    while (i < 10) {
        double term = power(x, 1 + 2 * i) / factorial(1 + 2 * i);
        if (sign) {
            sum = sum + term;
        } else {
            sum = sum - term;
        }
        sign = !sign;
        i = i + 1;
    }
    return sum;
}

static double run(double n) {
    double total = 0;
    double k = 0;
    while (k < n) {
        total = total + lsin(k / n);
        k = k + 1;
    }
    return floor(total * 1000);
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
