package "main"

import "std"

func main() {
    n = std::number(std::input())
    sum = 0
    i = 0
    while i < n {
        sum = sum + i * 3 - i * 2 - i + 1
        i = i + 1
    }
    std::print(std::string(sum) + "\n")
}
