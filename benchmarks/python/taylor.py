import math


def power(x, e):
    result = 1.0
    while e > 0:
        result = result * x
        e = e - 1
    return result


def factorial(n):
    result = 1.0
    while n > 1:
        result = result * n
        n = n - 1
    return result


def sin(x):
    total = 0.0
    i = 0.0
    sign = True
    while i < 10:
        term = power(x, 1 + 2 * i) / factorial(1 + 2 * i)
        if sign:
            total = total + term
        else:
            total = total - term
        sign = not sign
        i = i + 1
    return total


n = float(input())
total = 0.0
k = 0.0
while k < n:
    total = total + sin(k / n)
    k = k + 1
print(f"{math.floor(total * 1000):.0f}")
