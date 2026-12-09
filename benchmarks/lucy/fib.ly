package "main"

import "std"

func fib(n) {
    if n < 2 {
        return n
    } else {
        return fib(n - 1) + fib(n - 2)
    }
}

func main() {
    n = std::number(std::input())
    std::print(std::string(fib(n)) + "\n")
}
