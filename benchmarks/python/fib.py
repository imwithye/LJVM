def fib(n):
    if n < 2:
        return n
    else:
        return fib(n - 1) + fib(n - 2)


n = float(input())
print(f"{fib(n):.0f}")
