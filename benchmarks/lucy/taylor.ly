package "main"

import "std"
import "math"

func power(x, e) {
    result = 1
    while e > 0 {
        result = result * x
        e = e - 1
    }
    return result
}

func factorial(n) {
    result = 1
    while n > 1 {
        result = result * n
        n = n - 1
    }
    return result
}

func sin(x) {
    sum = 0
    i = 0
    sign = true
    while i < 10 {
        term = power(x, 1 + 2 * i) / factorial(1 + 2 * i)
        if sign {
            sum = sum + term
        } else {
            sum = sum - term
        }
        sign = !sign
        i = i + 1
    }
    return sum
}

func main() {
    n = std::number(std::input())
    total = 0
    k = 0
    while k < n {
        total = total + sin(k / n)
        k = k + 1
    }
    std::print(std::string(math::floor(total * 1000)) + "\n")
}
