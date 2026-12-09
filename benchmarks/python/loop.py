n = float(input())
total = 0.0
i = 0.0
while i < n:
    total = total + i * 3 - i * 2 - i + 1
    i = i + 1
print(f"{total:.0f}")
