package "main"

import "std"

func sort_once(k) {
    a = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]
    size = 32
    i = 0
    while i < size {
        a[i] = size - i + k
        i = i + 1
    }
    i = 0
    while i < size {
        j = 0
        while j < size - 1 - i {
            if a[j] > a[j + 1] {
                t = a[j]
                a[j] = a[j + 1]
                a[j + 1] = t
            }
            j = j + 1
        }
        i = i + 1
    }
    return a[0] * 100 + a[31]
}

func main() {
    n = std::number(std::input())
    check = 0
    k = 0
    while k < n {
        check = check + sort_once(k)
        k = k + 1
    }
    std::print(std::string(check) + "\n")
}
