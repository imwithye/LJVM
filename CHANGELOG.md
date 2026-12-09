## Version 0.1.0 - Pre-Release of Lucy Lang

## Version 0.1.1 - Pre-Release of Lucy Lang
* Add - operator. i.e. -1, -sin(x).
* Fix call statement bug
* Add NotExpr node
* Add system library and import keyword
* Add Lucy Example Code

## Version 0.2.0 - Pre-Release of Lucy Lang
* Separate the linker and compiler
* Add package keyword. Modules are formed by packages.
* main function should be put under main package.
* import from user defined module is possible now.

## Version 0.2.1 - Pre-Release of Lucy Lang
* Fix linker error
* Add array type (experimental)
* Add example code, minesweeper game
## Unreleased
* Modernize toolchain: build on JDK 17+ (tested on 17, 21, 25) with Maven Wrapper
* Upgrade log4j 2.5 -> 2.26.1 (fixes Log4Shell, CVE-2021-44228), commons-cli 1.11.0, JUnit 4.13.2
* Pin all Maven plugin versions; replace Travis CI with GitHub Actions
* Fix `java.lang.Module` name clash in the generated parser on Java 9+
* Fix piped stdin for `std::input()` and example program bugs
