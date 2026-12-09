def sort_once(k):
    a = [0.0] * 32
    size = 32.0
    i = 0.0
    while i < size:
        a[int(i)] = size - i + k
        i = i + 1
    i = 0.0
    while i < size:
        j = 0.0
        while j < size - 1 - i:
            x = int(j)
            if a[x] > a[x + 1]:
                t = a[x]
                a[x] = a[x + 1]
                a[x + 1] = t
            j = j + 1
        i = i + 1
    return a[0] * 100 + a[31]


n = float(input())
check = 0.0
k = 0.0
while k < n:
    check = check + sort_once(k)
    k = k + 1
print(f"{check:.0f}")
